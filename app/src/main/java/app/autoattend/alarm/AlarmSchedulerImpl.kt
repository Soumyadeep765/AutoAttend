package app.autoattend.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.autoattend.MainActivity
import app.autoattend.domain.gateway.AlarmScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlarmSchedulerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : AlarmScheduler {
    override fun scheduleCall(triggerAtMillis: Long, occurrenceKey: Long): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        if (!canScheduleExact(alarmManager)) return false
        val operation = pendingBroadcast(
            requestCode = AlarmContract.REQUEST_CALL,
            action = AlarmContract.ACTION_FIRE,
            extras = mapOf(AlarmContract.EXTRA_OCCURRENCE to occurrenceKey),
        )
        val show = PendingIntent.getActivity(
            context,
            AlarmContract.REQUEST_SHOW,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return try {
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, show), operation)
            true
        } catch (error: SecurityException) {
            false
        }
    }

    override fun cancelCall() {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(
            pendingBroadcast(
                requestCode = AlarmContract.REQUEST_CALL,
                action = AlarmContract.ACTION_FIRE,
                extras = emptyMap(),
            ),
        )
    }

    override fun scheduleWatchdog(triggerAtMillis: Long, token: String): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        if (!canScheduleExact(alarmManager)) return false
        val operation = pendingBroadcast(
            requestCode = AlarmContract.REQUEST_WATCHDOG,
            action = AlarmContract.ACTION_RECONCILE,
            extras = mapOf(AlarmContract.EXTRA_TOKEN to token),
        )
        return try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            true
        } catch (error: SecurityException) {
            false
        }
    }

    override fun cancelWatchdog() {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(
            pendingBroadcast(
                requestCode = AlarmContract.REQUEST_WATCHDOG,
                action = AlarmContract.ACTION_RECONCILE,
                extras = emptyMap(),
            ),
        )
    }

    private fun canScheduleExact(alarmManager: AlarmManager): Boolean {
        return Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
    }

    private fun pendingBroadcast(
        requestCode: Int,
        action: String,
        extras: Map<String, Any>,
    ): PendingIntent {
        val intent = Intent(context, CallAlarmReceiver::class.java).apply {
            this.action = action
            extras.forEach { (key, value) ->
                when (value) {
                    is Long -> putExtra(key, value)
                    is String -> putExtra(key, value)
                }
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
