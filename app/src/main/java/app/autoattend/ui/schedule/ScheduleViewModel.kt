package app.autoattend.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.phone.RingDurations
import app.autoattend.domain.usecase.SaveResult
import app.autoattend.domain.usecase.ScheduleUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScheduleUiState(
    val loaded: Boolean = false,
    val phone: String = "",
    val hour: Int = 9,
    val minute: Int = 0,
    val durationSec: Int = 20,
    val saving: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false,
    val blockers: List<AccessBlocker> = emptyList(),
    val savedPulse: Int = 0,
)

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val schedules: ScheduleRepository,
    private val scheduleUseCase: ScheduleUseCase,
    private val permissions: PermissionGateway,
) : ViewModel() {
    private val _state = MutableStateFlow(ScheduleUiState())
    val state: StateFlow<ScheduleUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val config = schedules.getConfig()
            _state.update {
                it.copy(
                    loaded = true,
                    phone = config.phoneNumber,
                    hour = config.hour,
                    minute = config.minute,
                    durationSec = config.durationSec.takeIf(RingDurations::isAllowed) ?: 20,
                    blockers = permissions.snapshot().armBlockers(),
                )
            }
        }
    }

    fun onPhoneChange(value: String) {
        _state.update { it.copy(phone = value, message = null) }
    }

    fun onTimeChange(hour: Int, minute: Int) {
        _state.update { it.copy(hour = hour, minute = minute) }
    }

    fun onDurationChange(seconds: Int) {
        if (RingDurations.isAllowed(seconds)) {
            _state.update { it.copy(durationSec = seconds) }
        }
    }

    fun refreshAccess() {
        _state.update { it.copy(blockers = permissions.snapshot().armBlockers()) }
    }

    fun save() {
        val current = _state.value
        if (current.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, message = null) }
            when (val result = scheduleUseCase.save(current.phone, current.hour, current.minute, current.durationSec)) {
                is SaveResult.Armed -> _state.update {
                    it.copy(
                        saving = false,
                        message = "Schedule saved. The next attendance call is armed.",
                        messageIsError = false,
                        blockers = emptyList(),
                        savedPulse = it.savedPulse + 1,
                    )
                }
                is SaveResult.NeedsAccess -> _state.update {
                    it.copy(
                        saving = false,
                        message = "Schedule saved, but automation stays off until the items below are allowed.",
                        messageIsError = true,
                        blockers = result.blockers,
                    )
                }
                is SaveResult.Invalid -> _state.update {
                    it.copy(saving = false, message = result.message, messageIsError = true)
                }
                SaveResult.Disabled -> _state.update { it.copy(saving = false) }
            }
        }
    }
}
