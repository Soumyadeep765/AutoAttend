package app.autoattend.ui.access

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.AccessWarning

class AccessActions(
    val request: (AccessBlocker) -> Unit,
    val requestWarning: (AccessWarning) -> Unit,
)

@Composable
fun rememberAccessActions(onChanged: () -> Unit): AccessActions {
    val context = LocalContext.current
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { onChanged() }
    val intents = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { onChanged() }
    return remember(context, permissions, intents) {
        AccessActions(
            request = { blocker ->
                when (blocker) {
                    AccessBlocker.CALL_PHONE -> permissions.launch(arrayOf(Manifest.permission.CALL_PHONE))
                    AccessBlocker.DEFAULT_DIALER -> launchIntent(context, intents, PermissionIntents.dialerRole(context))
                    AccessBlocker.EXACT_ALARM -> launchIntent(context, intents, PermissionIntents.exactAlarm(context))
                }
            },
            requestWarning = { warning ->
                when (warning) {
                    AccessWarning.READ_PHONE_STATE -> permissions.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                    AccessWarning.NOTIFICATIONS -> {
                        if (Build.VERSION.SDK_INT >= 33) {
                            permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        } else {
                            launchIntent(context, intents, PermissionIntents.notificationSettings(context))
                        }
                    }
                    AccessWarning.BATTERY -> launchIntent(context, intents, PermissionIntents.battery(context))
                    AccessWarning.FULL_SCREEN_INTENT -> launchIntent(context, intents, PermissionIntents.fullScreen(context))
                }
            },
        )
    }
}

private fun launchIntent(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<Intent>,
    intent: Intent?,
) {
    val target = intent ?: PermissionIntents.appDetails(context)
    try {
        launcher.launch(target)
    } catch (error: ActivityNotFoundException) {
        try {
            launcher.launch(PermissionIntents.appDetails(context))
        } catch (nested: ActivityNotFoundException) {
            // The device has no settings screen for this request.
        }
    }
}

object PermissionIntents {
    fun dialerRole(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = context.getSystemService(RoleManager::class.java) ?: return null
            if (!roles.isRoleAvailable(RoleManager.ROLE_DIALER)) return null
            if (roles.isRoleHeld(RoleManager.ROLE_DIALER)) return null
            return roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        }
        return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(
            TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
            context.packageName,
        )
    }

    fun exactAlarm(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= 31) {
            return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
        return appDetails(context)
    }

    fun battery(context: Context): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun fullScreen(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            appDetails(context)
        }
    }

    fun notificationSettings(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    fun appDetails(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }
}
