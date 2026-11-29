package app.autoattend.telecom

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.R
import app.autoattend.domain.gateway.AppClock
import app.autoattend.ui.theme.AutoAttendTheme
import app.autoattend.domain.model.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.delay

@AndroidEntryPoint
class InCallActivity : ComponentActivity() {
    @Inject lateinit var uiBus: InCallUiBus
    @Inject lateinit var registry: LiveCallRegistry
    @Inject lateinit var controls: InCallControls
    @Inject lateinit var clock: AppClock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        enableEdgeToEdge()
        setContent {
            AutoAttendTheme(ThemeMode.SYSTEM) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val session by uiBus.session.collectAsStateWithLifecycle()
                    val now by androidx.compose.runtime.produceState(clock.now()) {
                        while (true) {
                            value = clock.now()
                            delay(500)
                        }
                    }
                    InCallScreen(
                        session = session,
                        nowMillis = now,
                        onAnswer = registry::answer,
                        onDecline = registry::reject,
                        onHangup = registry::userHangup,
                        onSpeaker = controls::setSpeaker,
                        onMute = controls::setMuted,
                        onClose = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun InCallScreen(
    session: InCallSessionUi,
    nowMillis: Long,
    onAnswer: (String) -> Unit,
    onDecline: (String) -> Unit,
    onHangup: (String) -> Unit,
    onSpeaker: (Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val call = session.calls.firstOrNull { it.showAnswer }
        ?: session.calls.firstOrNull { it.autoAttend }
        ?: session.calls.firstOrNull()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (call == null) {
            Text(stringResource(R.string.no_active_call), style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onClose, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.close))
            }
            return
        }
        Text(
            call.title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            call.subtitle,
            modifier = Modifier.padding(top = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            call.status,
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        val ends = call.countdownEndsAtMillis
        if (call.autoAttend && ends != null) {
            val remaining = ((ends - nowMillis) / 1000L).coerceAtLeast(0L)
            Text(
                stringResource(R.string.hangup_in, remaining.toInt()),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (call.showAnswer) {
                OutlinedButton(
                    onClick = { onDecline(call.id) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.in_call_decline)) }
                Button(
                    onClick = { onAnswer(call.id) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.in_call_answer)) }
            } else {
                Button(
                    onClick = { onHangup(call.id) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.in_call_end)) }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = { onSpeaker(!session.speakerOn) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.speaker)) }
            OutlinedButton(
                onClick = { onMute(!session.muted) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.mute)) }
        }
    }
}
