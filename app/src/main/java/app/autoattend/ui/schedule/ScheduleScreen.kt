package app.autoattend.ui.schedule

import android.text.format.DateFormat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.R
import app.autoattend.domain.format.formatClock
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.phone.RingDurations
import app.autoattend.ui.access.rememberAccessActions
import app.autoattend.ui.components.AutoCard
import app.autoattend.ui.components.SectionHeading
import app.autoattend.ui.components.confirmHaptic
import app.autoattend.ui.components.tickHaptic

@Composable
fun ScheduleRoute(viewModel: ScheduleViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    LaunchedEffect(state.savedPulse) {
        if (state.savedPulse > 0) view.confirmHaptic()
    }
    ScheduleScreen(
        state = state,
        onPhoneChange = viewModel::onPhoneChange,
        onTimeChange = viewModel::onTimeChange,
        onDurationChange = { seconds ->
            view.tickHaptic()
            viewModel.onDurationChange(seconds)
        },
        onSave = viewModel::save,
        onAccessChanged = viewModel::refreshAccess,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onPhoneChange: (String) -> Unit,
    onTimeChange: (Int, Int) -> Unit,
    onDurationChange: (Int) -> Unit,
    onSave: () -> Unit,
    onAccessChanged: () -> Unit,
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    var showTime by remember { mutableStateOf(false) }
    val actions = rememberAccessActions(onAccessChanged)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.schedule_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!state.loaded) {
            CircularProgressIndicator()
            return@Column
        }
        SectionHeading(stringResource(R.string.phone_label))
        OutlinedTextField(
            value = state.phone,
            onValueChange = onPhoneChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.phone_label)) },
            placeholder = { Text(stringResource(R.string.phone_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
        )
        SectionHeading(stringResource(R.string.daily_time))
        AutoCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatClock(state.hour, state.minute, is24Hour), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = { showTime = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.change_time))
                }
            }
        }
        SectionHeading(stringResource(R.string.duration_label))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RingDurations.allowed.forEach { seconds ->
                FilterChip(
                    selected = state.durationSec == seconds,
                    onClick = { onDurationChange(seconds) },
                    label = { Text("${seconds}s") },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Text(stringResource(R.string.duration_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = onSave,
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            if (state.saving) {
                CircularProgressIndicator(
                    modifier = Modifier.height(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text(stringResource(R.string.save_schedule))
            }
        }
        state.message?.let { message ->
            Text(
                message,
                color = if (state.messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        if (state.blockers.isNotEmpty()) {
            AutoCard {
                state.blockers.forEach { blocker ->
                    TextButton(
                        onClick = { actions.request(blocker) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(blockerLabel(blocker) + " · " + stringResource(R.string.fix))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (showTime) {
        val pickerState = rememberTimePickerState(
            initialHour = state.hour,
            initialMinute = state.minute,
            is24Hour = is24Hour,
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text(stringResource(R.string.time_picker_title)) },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(onClick = {
                    onTimeChange(pickerState.hour, pickerState.minute)
                    showTime = false
                }) { Text(stringResource(R.string.done)) }
            },
            dismissButton = {
                TextButton(onClick = { showTime = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun blockerLabel(blocker: AccessBlocker): String = when (blocker) {
    AccessBlocker.CALL_PHONE -> stringResource(R.string.perm_call)
    AccessBlocker.DEFAULT_DIALER -> stringResource(R.string.perm_dialer)
    AccessBlocker.EXACT_ALARM -> stringResource(R.string.perm_alarm)
}
