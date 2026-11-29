package app.autoattend.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.R
import app.autoattend.domain.format.formatWhen
import app.autoattend.domain.model.CallRecord
import app.autoattend.domain.model.OutcomeTone
import app.autoattend.domain.model.tone
import app.autoattend.domain.phone.PhoneNumbers
import app.autoattend.ui.components.AutoCard
import app.autoattend.ui.components.confirmHaptic
import java.time.ZoneId

@Composable
fun HistoryRoute(
    viewModel: HistoryViewModel,
    onClearRequested: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val view = LocalView.current
    HistoryScreen(
        state = state,
        onClear = { confirm = true },
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.clear_history)) },
            text = { Text(stringResource(R.string.clear_history_body)) },
            confirmButton = {
                TextButton(onClick = {
                    view.confirmHaptic()
                    viewModel.clear()
                    confirm = false
                    onClearRequested()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onClear: () -> Unit,
) {
    if (!state.loading && state.records.isEmpty()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.history_empty_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.records.isNotEmpty()) {
            item {
                TextButton(onClick = onClear) { Text(stringResource(R.string.clear_history)) }
            }
        }
        items(state.records, key = { it.id }) { record ->
            HistoryCard(record)
        }
    }
}

@Composable
private fun HistoryCard(record: CallRecord) {
    val tone = record.outcome.tone()
    val bar = when (tone) {
        OutcomeTone.SUCCESS -> Color(0xFF1F9D55)
        OutcomeTone.WARNING -> Color(0xFFC9841A)
        OutcomeTone.FAILURE -> MaterialTheme.colorScheme.error
    }
    val whenLabel = formatWhen(record.createdAtMillis, ZoneId.systemDefault())
    val duration = when (val actual = record.actualDurationSec) {
        null -> stringResource(R.string.duration_not_recorded)
        else -> stringResource(R.string.actual_duration, actual)
    }
    AutoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(72.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(bar),
            )
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(whenLabel, style = MaterialTheme.typography.titleMedium)
                Text(PhoneNumbers.mask(record.phoneNumber), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    color = bar.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        stringResource(record.outcome.labelRes()),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    "$duration · ${stringResource(R.string.requested_duration, record.requestedDurationSec)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                record.failureDetail?.let { detail ->
                    Text(detail, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
