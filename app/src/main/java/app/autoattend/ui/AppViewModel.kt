package app.autoattend.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class AppViewModel @Inject constructor(
    schedules: ScheduleRepository,
) : ViewModel() {
    val themeMode = schedules.observeConfig()
        .map { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)
}
