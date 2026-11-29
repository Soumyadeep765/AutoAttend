package app.autoattend.domain.usecase

import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.gateway.ZoneProvider
import app.autoattend.domain.schedule.NextAlarmCalculator
import javax.inject.Inject

/**
 * Writes the next wall-clock alarm. Caller must hold [app.autoattend.domain.gateway.AutomationLock].
 * This method does not acquire the lock.
 */
class NextCallScheduler @Inject constructor(
    private val schedules: ScheduleRepository,
    private val alarms: AlarmScheduler,
    private val clock: AppClock,
    private val zone: ZoneProvider,
) {
    suspend fun scheduleNextFromConfig(): Long? {
        val config = schedules.getConfig()
        if (!config.enabled || config.phoneNumber.isBlank()) {
            alarms.cancelCall()
            schedules.updateConfig { it.copy(nextAlarmAtMillis = null) }
            return null
        }
        val next = NextAlarmCalculator.nextTriggerMillis(
            hour = config.hour,
            minute = config.minute,
            nowMillis = clock.now(),
            zone = zone.zone(),
        )
        val armed = alarms.scheduleCall(next, next)
        schedules.updateConfig { it.copy(nextAlarmAtMillis = if (armed) next else null) }
        return if (armed) next else null
    }
}
