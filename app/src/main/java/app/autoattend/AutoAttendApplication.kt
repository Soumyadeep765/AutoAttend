package app.autoattend

import android.app.Application
import app.autoattend.domain.usecase.ScheduleUseCase
import app.autoattend.telecom.NotificationChannels
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class AutoAttendApplication : Application() {
    @Inject lateinit var scheduleUseCase: ScheduleUseCase

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensure(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { scheduleUseCase.rescheduleFromStored() }
        }
    }
}
