package app.autoattend.telecom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import app.autoattend.R
import javax.inject.Inject
import javax.inject.Singleton

object NotificationChannels {
    const val INCOMING = "autoattend_incoming"
    const val ONGOING = "autoattend_ongoing"
    const val STATUS = "autoattend_status"
    const val STATUS_NOTIFICATION_ID = 42
    const val CALL_NOTIFICATION_ID = 43

    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val ringtoneAudio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val incoming = NotificationChannel(
            INCOMING,
            context.getString(R.string.channel_incoming_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_incoming_desc)
            setSound(ringtone, ringtoneAudio)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val ongoing = NotificationChannel(
            ONGOING,
            context.getString(R.string.channel_ongoing_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.channel_ongoing_desc)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val status = NotificationChannel(
            STATUS,
            context.getString(R.string.channel_status_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_status_desc)
            setSound(null, null)
        }
        manager.createNotificationChannel(incoming)
        manager.createNotificationChannel(ongoing)
        manager.createNotificationChannel(status)
    }
}

object InCallActions {
    const val ANSWER = "app.autoattend.action.ANSWER"
    const val REJECT = "app.autoattend.action.REJECT"
    const val HANGUP = "app.autoattend.action.HANGUP"
    const val EXTRA_CALL_ID = "call_id"
}

@Singleton
class InCallNotifier @Inject constructor() {
    fun show(context: Context, session: InCallSessionUi) {
        NotificationChannels.ensure(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val primary = session.calls.firstOrNull { it.showAnswer }
            ?: session.calls.firstOrNull { it.autoAttend }
            ?: session.calls.firstOrNull()
        if (primary == null) {
            manager.cancel(NotificationChannels.CALL_NOTIFICATION_ID)
            return
        }
        val incoming = primary.showAnswer
        val channel = if (incoming) NotificationChannels.INCOMING else NotificationChannels.ONGOING
        val content = activityIntent(context, 21)
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_phone)
            .setContentTitle(primary.title)
            .setContentText(primary.subtitle)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setContentIntent(content)
            .setFullScreenIntent(content, incoming || primary.autoAttend)
        if (Build.VERSION.SDK_INT >= 31) {
            val person = android.app.Person.Builder().setName(primary.title).setImportant(true).build()
            val style = if (incoming) {
                Notification.CallStyle.forIncomingCall(
                    person,
                    actionIntent(context, InCallActions.REJECT, primary.id, 31),
                    actionIntent(context, InCallActions.ANSWER, primary.id, 32),
                )
            } else {
                Notification.CallStyle.forOngoingCall(
                    person,
                    actionIntent(context, InCallActions.HANGUP, primary.id, 33),
                )
            }
            builder.setStyle(style)
        } else if (incoming) {
            builder.addAction(0, context.getString(R.string.in_call_decline), actionIntent(context, InCallActions.REJECT, primary.id, 31))
            builder.addAction(0, context.getString(R.string.in_call_answer), actionIntent(context, InCallActions.ANSWER, primary.id, 32))
        } else {
            builder.addAction(0, context.getString(R.string.in_call_end), actionIntent(context, InCallActions.HANGUP, primary.id, 33))
        }
        manager.notify(NotificationChannels.CALL_NOTIFICATION_ID, builder.build())
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(NotificationChannels.CALL_NOTIFICATION_ID)
    }

    private fun activityIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(context: Context, action: String, callId: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, InCallActionReceiver::class.java).apply {
            this.action = action
            putExtra(InCallActions.EXTRA_CALL_ID, callId)
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
