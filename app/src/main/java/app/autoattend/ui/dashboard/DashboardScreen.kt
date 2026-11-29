package app.autoattend.ui.dashboard

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.R
import app.autoattend.domain.format.formatClock
import app.autoattend.domain.format.formatCountdown
import app.autoattend.domain.format.formatDayLabel
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.phone.PhoneNumbers
import app.autoattend.ui.components.AutoCard
import app.autoattend.ui.components.SectionHeading
import app.autoattend.ui.components.tickHaptic
import app.autoattend.ui.theme.pulseAlpha
import java.time.ZoneId

@Composable
fun DashboardRoute(
    viewModel: DashboardViewModel,
    onEditSchedule: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccess()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DashboardScreen(
        state = state,
        onToggle = { enabled -> viewModel.setEnabled(enabled) },
        onEditSchedule = onEditSchedule,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    onToggle: (Boolean) -> Unit,
    onEditSchedule: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val zone = ZoneId.systemDefault()
    val clock = formatClock(state.hour, state.minute, is24Hour)
    val countdown = formatCountdown(state.nowMillis, state.nextAlarmAtMillis)
    val nextLabel = state.nextAlarmAtMillis?.let { formatDayLabel(it, state.nowMillis, zone, is24Hour) }
        ?: stringResource(R.string.automation_off)
    val masked = if (state.phoneNumber.isBlank()) {
        stringResource(R.string.no_number)
    } else {
        PhoneNumbers.mask(state.phoneNumber)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.banner != null) {
            AutoCard {
                Text(state.banner, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.review_access))
                }
            }
        }
        AutomationHero(
            enabled = state.enabled,
            countdown = countdown,
            nextLabel = nextLabel,
            onToggle = { enabled ->
                view.tickHaptic()
                onToggle(enabled)
            },
        )
        if (!state.hasSchedule) {
            AutoCard {
                Text(stringResource(R.string.today_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.today_empty_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onEditSchedule, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.set_schedule))
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(clock, stringResource(R.string.daily_time), Modifier.weight(1f))
                StatCard("${state.durationSec}s", stringResource(R.string.ring_time), Modifier.weight(1f))
            }
            AutoCard {
                Text(stringResource(R.string.phone_label), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        masked,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onEditSchedule, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.edit))
                    }
                }
            }
        }
        SectionHeading(stringResource(R.string.access_heading))
        AutoCard {
            AccessLine(stringResource(R.string.perm_call), AccessBlocker.CALL_PHONE !in state.blockers)
            AccessLine(stringResource(R.string.perm_dialer), AccessBlocker.DEFAULT_DIALER !in state.blockers)
            AccessLine(stringResource(R.string.perm_alarm), AccessBlocker.EXACT_ALARM !in state.blockers)
            if (state.blockers.isNotEmpty() || state.warnings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.review_access))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AutomationHero(
    enabled: Boolean,
    countdown: String,
    nextLabel: String,
    onToggle: (Boolean) -> Unit,
) {
    val status = if (enabled) stringResource(R.string.status_on) else stringResource(R.string.status_off)
    val description = if (enabled) stringResource(R.string.cd_status_on) else stringResource(R.string.cd_status_off)
    val gradient = Brush.linearGradient(listOf(Color(0xFF2F6BFF), Color(0xFF14398F)))
    val alpha = pulseAlpha(enabled)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(if (enabled) gradient else Brush.linearGradient(
                listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface),
            ))
            .padding(22.dp)
            .semantics { contentDescription = description },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (enabled) Color.White.copy(alpha = alpha) else MaterialTheme.colorScheme.outline,
                        ),
                )
                Text(
                    stringResource(R.string.automation_label).uppercase(),
                    modifier = Modifier.padding(start = 8.dp),
                    color = if (enabled) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    letterSpacing = 1.2.sp,
                )
                Spacer(Modifier.weight(1f))
                val switchDescription = stringResource(R.string.cd_automation_switch)
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.semantics { contentDescription = switchDescription },
                )
            }
            AnimatedContent(
                targetState = status,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "status",
            ) { value ->
                Text(
                    value,
                    color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurface,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 60.sp,
                )
            }
            Text(
                stringResource(R.string.next_call),
                color = if (enabled) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                countdown,
                color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                nextLabel,
                color = if (enabled) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    AutoCard(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AccessLine(label: String, allowed: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (allowed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (allowed) Color(0xFF1F9D55) else MaterialTheme.colorScheme.error,
        )
        Text(label, modifier = Modifier.padding(start = 12.dp).weight(1f))
        Text(
            if (allowed) stringResource(R.string.allowed) else stringResource(R.string.needed),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
