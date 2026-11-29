package app.autoattend.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.AccessWarning
import app.autoattend.domain.usecase.SaveResult
import app.autoattend.domain.usecase.ScheduleUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val loading: Boolean = true,
    val enabled: Boolean = false,
    val hasSchedule: Boolean = false,
    val phoneNumber: String = "",
    val hour: Int = 9,
    val minute: Int = 0,
    val durationSec: Int = 20,
    val nextAlarmAtMillis: Long? = null,
    val nowMillis: Long = 0L,
    val blockers: List<AccessBlocker> = emptyList(),
    val warnings: List<AccessWarning> = emptyList(),
    val banner: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val schedules: ScheduleRepository,
    private val permissions: PermissionGateway,
    private val scheduleUseCase: ScheduleUseCase,
    private val clock: AppClock,
) : ViewModel() {
    private val access = MutableStateFlow(permissions.snapshot())
    private val banner = MutableStateFlow<String?>(null)
    private val now = flow {
        while (true) {
            emit(clock.now())
            delay(1_000)
        }
    }

    val state = combine(schedules.observeConfig(), access, now, banner) { config, snapshot, time, message ->
        DashboardUiState(
            loading = false,
            enabled = config.enabled,
            hasSchedule = config.phoneNumber.isNotBlank(),
            phoneNumber = config.phoneNumber,
            hour = config.hour,
            minute = config.minute,
            durationSec = config.durationSec,
            nextAlarmAtMillis = if (config.enabled) config.nextAlarmAtMillis else null,
            nowMillis = time,
            blockers = snapshot.armBlockers(),
            warnings = snapshot.warnings(),
            banner = message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    fun refreshAccess() {
        access.value = permissions.snapshot()
    }

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            when (val result = scheduleUseCase.setEnabled(enabled)) {
                is SaveResult.Armed -> banner.value = null
                SaveResult.Disabled -> banner.value = null
                is SaveResult.Invalid -> banner.value = result.message
                is SaveResult.NeedsAccess -> banner.update { "Schedule saved, but automation stays off until access is allowed." }
            }
            refreshAccess()
        }
    }

    fun clearBanner() {
        banner.value = null
    }
}
