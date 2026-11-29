package app.autoattend.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import app.autoattend.domain.usecase.ScheduleUseCase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ScheduleRecoveryReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduleUseCase: ScheduleUseCase

    override fun onReceive(context: Context, intent: Intent?) {
        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager != null && !userManager.isUserUnlocked) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                scheduleUseCase.rescheduleFromStored()
            } finally {
                pending.finish()
            }
        }
    }
}
