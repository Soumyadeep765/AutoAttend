package app.autoattend.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.usecase.DisconnectCallUseCase
import app.autoattend.domain.usecase.StartCallUseCase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class CallAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var permissions: PermissionGateway
    @Inject lateinit var startCall: StartCallUseCase
    @Inject lateinit var disconnectCall: DisconnectCallUseCase

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmContract.ACTION_RECONCILE -> {
                val token = intent.getStringExtra(AlarmContract.EXTRA_TOKEN) ?: return
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        disconnectCall.reconcile(token)
                    } finally {
                        pending.finish()
                    }
                }
            }

            AlarmContract.ACTION_FIRE -> {
                val occurrence = intent.getLongExtra(AlarmContract.EXTRA_OCCURRENCE, -1L)
                if (occurrence <= 0L) return
                if (permissions.snapshot().canArm) {
                    val service = Intent(context, AttendanceCallService::class.java).apply {
                        action = AlarmContract.ACTION_FIRE
                        putExtra(AlarmContract.EXTRA_OCCURRENCE, occurrence)
                    }
                    ContextCompat.startForegroundService(context, service)
                } else {
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            startCall.start(occurrence)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
        }
    }
}
