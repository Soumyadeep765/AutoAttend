package app.autoattend.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.BuildConfig
import app.autoattend.R
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.AccessWarning
import app.autoattend.domain.model.ThemeMode
import app.autoattend.ui.access.rememberAccessActions
import app.autoattend.ui.components.AutoCard
import app.autoattend.ui.components.SectionHeading
import app.autoattend.ui.components.tickHaptic

@Composable
fun SettingsRoute(viewModel: SettingsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccess()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val actions = rememberAccessActions(viewModel::refreshAccess)
    val view = LocalView.current
    SettingsScreen(
        state = state,
        onTheme = { mode ->
            view.tickHaptic()
            viewModel.setTheme(mode)
        },
        onBlocker = actions.request,
        onWarning = actions.requestWarning,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onTheme: (ThemeMode) -> Unit,
    onBlocker: (AccessBlocker) -> Unit,
    onWarning: (AccessWarning) -> Unit,
) {
    val access = state.access
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionHeading(stringResource(R.string.settings_access))
        AutoCard {
            SettingRow(
                title = stringResource(R.string.perm_call),
                body = stringResource(R.string.perm_call_help),
                allowed = access.callPhone,
                onClick = { onBlocker(AccessBlocker.CALL_PHONE) },
            )
            SettingRow(
                title = stringResource(R.string.perm_dialer),
                body = stringResource(R.string.perm_dialer_help),
                allowed = access.defaultDialer,
                onClick = { onBlocker(AccessBlocker.DEFAULT_DIALER) },
            )
            SettingRow(
                title = stringResource(R.string.perm_alarm),
                body = stringResource(R.string.perm_alarm_help),
                allowed = access.exactAlarm,
                onClick = { onBlocker(AccessBlocker.EXACT_ALARM) },
            )
            SettingRow(
                title = stringResource(R.string.perm_phone_state),
                body = stringResource(R.string.perm_phone_state_help),
                allowed = access.readPhoneState,
                onClick = { onWarning(AccessWarning.READ_PHONE_STATE) },
            )
            SettingRow(
                title = stringResource(R.string.perm_notifications),
                body = stringResource(R.string.perm_notifications_help),
                allowed = access.notifications,
                onClick = { onWarning(AccessWarning.NOTIFICATIONS) },
            )
            SettingRow(
                title = stringResource(R.string.perm_battery),
                body = stringResource(R.string.perm_battery_help),
                allowed = access.batteryUnrestricted,
                onClick = { onWarning(AccessWarning.BATTERY) },
            )
            SettingRow(
                title = stringResource(R.string.perm_fullscreen),
                body = stringResource(R.string.perm_fullscreen_help),
                allowed = access.fullScreenIntent,
                onClick = { onWarning(AccessWarning.FULL_SCREEN_INTENT) },
            )
        }
        SectionHeading(stringResource(R.string.settings_appearance))
        val options = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.themeMode == mode,
                    onClick = { onTheme(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        when (mode) {
                            ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                            ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                            ThemeMode.DARK -> stringResource(R.string.theme_dark)
                        },
                    )
                }
            }
        }
        SectionHeading(stringResource(R.string.limitations_title))
        AutoCard {
            Text(stringResource(R.string.limitations_body), color = MaterialTheme.colorScheme.onSurface)
        }
        SectionHeading(stringResource(R.string.privacy_title))
        AutoCard {
            Text(stringResource(R.string.privacy_body))
            Text(
                stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    body: String,
    allowed: Boolean,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (allowed) stringResource(R.string.allowed) else stringResource(R.string.needed),
                    color = if (allowed) ColorSafe else MaterialTheme.colorScheme.error,
                )
            }
            TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (allowed) stringResource(R.string.open_settings) else stringResource(R.string.fix))
            }
        }
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val ColorSafe = androidx.compose.ui.graphics.Color(0xFF1F9D55)
