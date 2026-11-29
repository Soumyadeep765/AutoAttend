package app.autoattend.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.model.PermissionSnapshot
import app.autoattend.domain.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val access: PermissionSnapshot = PermissionSnapshot(
        callPhone = false,
        readPhoneState = false,
        notifications = false,
        defaultDialer = false,
        exactAlarm = false,
        batteryUnrestricted = false,
        fullScreenIntent = false,
    ),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val schedules: ScheduleRepository,
    private val permissions: PermissionGateway,
) : ViewModel() {
    private val access = MutableStateFlow(permissions.snapshot())

    val state = combine(schedules.observeConfig(), access) { config, snapshot ->
        SettingsUiState(themeMode = config.themeMode, access = snapshot)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun refreshAccess() {
        access.value = permissions.snapshot()
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch {
            schedules.updateConfig { it.copy(themeMode = mode) }
        }
    }
}
