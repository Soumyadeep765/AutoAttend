package app.autoattend.domain.usecase

import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.gateway.EmergencyDirectory
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.gateway.ZoneProvider
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import app.autoattend.domain.phone.PhoneNumbers
import app.autoattend.domain.phone.RingDurations
import app.autoattend.domain.schedule.NextAlarmCalculator
import javax.inject.Inject

sealed interface SaveResult {
    data class Armed(val triggerAtMillis: Long) : SaveResult
    data class NeedsAccess(val blockers: List<AccessBlocker>) : SaveResult
    data class Invalid(val message: String) : SaveResult
    data object Disabled : SaveResult
}

sealed interface RescheduleResult {
    data object Idle : RescheduleResult
    data class Blocked(val blockers: List<AccessBlocker>) : RescheduleResult
    data class Scheduled(val triggerAtMillis: Long) : RescheduleResult
    data class CatchingUp(val occurrenceKey: Long) : RescheduleResult
    data class MissedAndRescheduled(val triggerAtMillis: Long) : RescheduleResult
    data class FailedToSchedule(val blockers: List<AccessBlocker>) : RescheduleResult
}

class ScheduleUseCase @Inject constructor(
    private val schedules: ScheduleRepository,
    private val history: CallHistoryRepository,
    private val alarms: AlarmScheduler,
    private val permissions: PermissionGateway,
    private val emergency: EmergencyDirectory,
    private val clock: AppClock,
    private val zone: ZoneProvider,
    private val lock: AutomationLock,
    private val nextCallScheduler: NextCallScheduler,
) {
    suspend fun save(rawPhone: String, hour: Int, minute: Int, durationSec: Int): SaveResult = lock.exclusive {
        val phone = when (val validated = PhoneNumbers.validate(rawPhone)) {
            is app.autoattend.domain.phone.PhoneValidation.Invalid -> {
                return@exclusive SaveResult.Invalid(validated.message)
            }
            is app.autoattend.domain.phone.PhoneValidation.Valid -> validated.normalized
        }
        if (emergency.isEmergency(phone)) {
            return@exclusive SaveResult.Invalid(PhoneNumbers.EMERGENCY_MESSAGE)
        }
        if (!RingDurations.isAllowed(durationSec)) {
            return@exclusive SaveResult.Invalid("Choose a ring duration of 10, 15, 20, 30, or 45 seconds.")
        }
        if (hour !in 0..23 || minute !in 0..59) {
            return@exclusive SaveResult.Invalid("Choose a valid time.")
        }
        val blockers = permissions.snapshot().armBlockers()
        if (blockers.isNotEmpty()) {
            schedules.updateConfig {
                it.copy(
                    phoneNumber = phone,
                    hour = hour,
                    minute = minute,
                    durationSec = durationSec,
                    enabled = false,
                    nextAlarmAtMillis = null,
                )
            }
            alarms.cancelCall()
            return@exclusive SaveResult.NeedsAccess(blockers)
        }
        schedules.updateConfig {
            it.copy(
                phoneNumber = phone,
                hour = hour,
                minute = minute,
                durationSec = durationSec,
                enabled = true,
                nextAlarmAtMillis = null,
            )
        }
        val trigger = nextCallScheduler.scheduleNextFromConfig()
            ?: return@exclusive SaveResult.NeedsAccess(listOf(AccessBlocker.EXACT_ALARM))
        SaveResult.Armed(trigger)
    }

    suspend fun setEnabled(enabled: Boolean): SaveResult = lock.exclusive {
        val config = schedules.getConfig()
        if (!enabled) {
            schedules.updateConfig { it.copy(enabled = false, nextAlarmAtMillis = null) }
            alarms.cancelCall()
            return@exclusive SaveResult.Disabled
        }
        if (config.phoneNumber.isBlank()) {
            return@exclusive SaveResult.Invalid("Add a phone number first.")
        }
        saveLocked(config.phoneNumber, config.hour, config.minute, config.durationSec)
    }

    suspend fun rescheduleFromStored(): RescheduleResult = lock.exclusive {
        val config = schedules.getConfig()
        if (!config.enabled || config.phoneNumber.isBlank()) {
            alarms.cancelCall()
            return@exclusive RescheduleResult.Idle
        }
        val blockers = permissions.snapshot().armBlockers()
        if (blockers.isNotEmpty()) {
            alarms.cancelCall()
            schedules.updateConfig { it.copy(nextAlarmAtMillis = null) }
            return@exclusive RescheduleResult.Blocked(blockers)
        }
        val now = clock.now()
        val stored = config.nextAlarmAtMillis
        if (stored != null && now in stored..stored + MISSED_GRACE_MS) {
            val soon = now + CATCH_UP_DELAY_MS
            val armed = alarms.scheduleCall(soon, stored)
            return@exclusive if (armed) {
                RescheduleResult.CatchingUp(stored)
            } else {
                RescheduleResult.FailedToSchedule(listOf(AccessBlocker.EXACT_ALARM))
            }
        }
        if (stored != null && stored < now - MISSED_GRACE_MS && !history.hasOccurrence(stored)) {
            history.insertIfAbsent(
                CallRecord(
                    occurrenceKey = stored,
                    token = "missed-$stored",
                    phoneNumber = config.phoneNumber,
                    scheduledAtMillis = stored,
                    startedAtMillis = null,
                    endedAtMillis = null,
                    requestedDurationSec = config.durationSec,
                    actualDurationSec = null,
                    outcome = CallOutcome.MISSED_WHILE_OFF,
                    disconnectRequested = false,
                    disconnectConfirmed = false,
                    failureDetail = "The scheduled time passed while the phone was off or the alarm could not run. No call was placed.",
                    createdAtMillis = now,
                ),
            )
        }
        val next = NextAlarmCalculator.nextTriggerMillis(config.hour, config.minute, now, zone.zone())
        val armed = alarms.scheduleCall(next, next)
        if (!armed) {
            schedules.updateConfig { it.copy(nextAlarmAtMillis = null) }
            return@exclusive RescheduleResult.FailedToSchedule(listOf(AccessBlocker.EXACT_ALARM))
        }
        schedules.updateConfig { it.copy(nextAlarmAtMillis = next) }
        if (stored != null && stored < now - MISSED_GRACE_MS) {
            RescheduleResult.MissedAndRescheduled(next)
        } else {
            RescheduleResult.Scheduled(next)
        }
    }

    private suspend fun saveLocked(rawPhone: String, hour: Int, minute: Int, durationSec: Int): SaveResult {
        val phone = when (val validated = PhoneNumbers.validate(rawPhone)) {
            is app.autoattend.domain.phone.PhoneValidation.Invalid -> return SaveResult.Invalid(validated.message)
            is app.autoattend.domain.phone.PhoneValidation.Valid -> validated.normalized
        }
        if (emergency.isEmergency(phone)) return SaveResult.Invalid(PhoneNumbers.EMERGENCY_MESSAGE)
        val blockers = permissions.snapshot().armBlockers()
        if (blockers.isNotEmpty()) {
            schedules.updateConfig {
                it.copy(
                    phoneNumber = phone,
                    hour = hour,
                    minute = minute,
                    durationSec = durationSec,
                    enabled = false,
                    nextAlarmAtMillis = null,
                )
            }
            alarms.cancelCall()
            return SaveResult.NeedsAccess(blockers)
        }
        schedules.updateConfig {
            it.copy(
                phoneNumber = phone,
                hour = hour,
                minute = minute,
                durationSec = durationSec,
                enabled = true,
            )
        }
        val trigger = nextCallScheduler.scheduleNextFromConfig()
            ?: return SaveResult.NeedsAccess(listOf(AccessBlocker.EXACT_ALARM))
        return SaveResult.Armed(trigger)
    }

    private companion object {
        const val MISSED_GRACE_MS = 2 * 60 * 1000L
        const val CATCH_UP_DELAY_MS = 5_000L
    }
}
