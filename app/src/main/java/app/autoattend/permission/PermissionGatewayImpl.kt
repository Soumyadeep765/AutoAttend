package app.autoattend.permission

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.model.PermissionSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PermissionGatewayImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : PermissionGateway {
    override fun snapshot(): PermissionSnapshot {
        val notificationsGranted = if (Build.VERSION.SDK_INT >= 33) {
            granted(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val exactAlarm = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        } else {
            true
        }
        val fullScreen = if (Build.VERSION.SDK_INT >= 34) {
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
        } else {
            true
        }
        val battery = context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
        val telecom = context.getSystemService(TelecomManager::class.java)
        return PermissionSnapshot(
            callPhone = granted(Manifest.permission.CALL_PHONE),
            readPhoneState = granted(Manifest.permission.READ_PHONE_STATE),
            notifications = notificationsGranted,
            defaultDialer = telecom?.defaultDialerPackage == context.packageName,
            exactAlarm = exactAlarm,
            batteryUnrestricted = battery,
            fullScreenIntent = fullScreen,
        )
    }

    private fun granted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
