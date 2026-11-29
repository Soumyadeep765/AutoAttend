package app.autoattend.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import app.autoattend.MainActivity
import app.autoattend.R
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.usecase.StartCallUseCase
import app.autoattend.domain.usecase.StartResult
import app.autoattend.telecom.NotificationChannels
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

@AndroidEntryPoint
class AttendanceCallService : Service() {
    @Inject lateinit var startCall: StartCallUseCase
    @Inject lateinit var attempts: AttemptStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val work = Mutex()
    private val inFlight = AtomicInteger(0)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground(getString(R.string.notif_placing))
        acquireWakeLock()
        val occurrence = intent?.getLongExtra(AlarmContract.EXTRA_OCCURRENCE, -1L) ?: -1L
        inFlight.incrementAndGet()
        scope.launch {
            try {
                work.withLock {
                    if (occurrence > 0L) {
                        when (val result = startCall.start(occurrence)) {
                            is StartResult.Placed -> awaitAttempt(result.token, result.durationSec)
                            else -> Unit
                        }
                    }
                }
            } finally {
                releaseWakeLock()
                if (inFlight.decrementAndGet() == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun awaitAttempt(token: String, durationSec: Int) {
        withTimeoutOrNull(durationSec * 1000L + 30_000L) {
            attempts.observeAttempt().first { attempt ->
                attempt.token != token || !attempt.isActive
            }
        }
    }

    private fun startInForeground(text: String) {
        NotificationChannels.ensure(this)
        val notification = statusNotification(text)
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                startForeground(
                    NotificationChannels.STATUS_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
                )
            } catch (error: Exception) {
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(
                        NotificationChannels.STATUS_NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
                    )
                } else {
                    throw error
                }
            }
        } else {
            startForeground(NotificationChannels.STATUS_NOTIFICATION_ID, notification)
        }
    }

    private fun statusNotification(text: String): Notification {
        val content = PendingIntent.getActivity(
            this,
            8,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, NotificationChannels.STATUS)
            .setSmallIcon(R.drawable.ic_stat_phone)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(content)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun acquireWakeLock() {
        val power = getSystemService(PowerManager::class.java) ?: return
        val lock = wakeLock ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "autoattend:call").also {
            it.setReferenceCounted(true)
            wakeLock = it
        }
        lock.acquire(2 * 60 * 1000L)
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        try {
            if (lock.isHeld) lock.release()
        } catch (error: RuntimeException) {
            // The timeout already released this acquire.
        }
    }

}
