package app.autoattend.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val loading: Boolean = true,
    val records: List<CallRecord> = emptyList(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val history: CallHistoryRepository,
) : ViewModel() {
    val state: StateFlow<HistoryUiState> = history.observeHistory()
        .map { HistoryUiState(loading = false, records = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun clear() {
        viewModelScope.launch { history.clear() }
    }
}

fun CallOutcome.labelRes(): Int = when (this) {
    CallOutcome.COMPLETED -> app.autoattend.R.string.outcome_completed
    CallOutcome.ENDED_EARLY -> app.autoattend.R.string.outcome_ended_early
    CallOutcome.DISCONNECT_UNCONFIRMED -> app.autoattend.R.string.outcome_unconfirmed
    CallOutcome.NOT_IDENTIFIED -> app.autoattend.R.string.outcome_not_identified
    CallOutcome.FAILED_PERMISSION -> app.autoattend.R.string.outcome_permission
    CallOutcome.FAILED_NOT_DIALER -> app.autoattend.R.string.outcome_dialer
    CallOutcome.FAILED_EXACT_ALARM -> app.autoattend.R.string.outcome_alarm
    CallOutcome.FAILED_PLACE_CALL -> app.autoattend.R.string.outcome_place
    CallOutcome.FAILED_LINE_BUSY -> app.autoattend.R.string.outcome_busy
    CallOutcome.FAILED_NO_PHONE_ACCOUNT -> app.autoattend.R.string.outcome_no_account
    CallOutcome.FAILED_LINE_UNKNOWN -> app.autoattend.R.string.outcome_line_unknown
    CallOutcome.MISSED_WHILE_OFF -> app.autoattend.R.string.outcome_missed
    CallOutcome.FAILED_UNKNOWN -> app.autoattend.R.string.outcome_unknown
}
