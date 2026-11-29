package app.autoattend.domain

import app.autoattend.domain.call.AttemptPolicy
import app.autoattend.domain.call.CallTokenExtractor
import app.autoattend.domain.call.DisconnectEvaluation
import app.autoattend.domain.call.DisconnectPolicy
import app.autoattend.domain.call.OutcomePolicy
import app.autoattend.domain.call.StartDecision
import app.autoattend.domain.format.formatClock
import app.autoattend.domain.format.formatCountdown
import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.gateway.CallPlaceException
import app.autoattend.domain.gateway.CallPlacer
import app.autoattend.domain.gateway.DeviceLineStatus
import app.autoattend.domain.gateway.EmergencyDirectory
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.gateway.TokenFactory
import app.autoattend.domain.gateway.ZoneProvider
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.AttemptPhase
import app.autoattend.domain.model.AttemptSnapshot
import app.autoattend.domain.model.CallDirection
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import app.autoattend.domain.model.LineSnapshot
import app.autoattend.domain.model.ObservedCall
import app.autoattend.domain.model.ObservedCallState
import app.autoattend.domain.model.PermissionSnapshot
import app.autoattend.domain.model.ScheduleConfig
import app.autoattend.domain.phone.PhoneNumbers
import app.autoattend.domain.schedule.NextAlarmCalculator
import app.autoattend.domain.usecase.DisconnectCallUseCase
import app.autoattend.domain.usecase.NextCallScheduler
import app.autoattend.domain.usecase.ObservedFinish
import app.autoattend.domain.usecase.SaveResult
import app.autoattend.domain.usecase.ScheduleUseCase
import app.autoattend.domain.usecase.StartCallUseCase
import app.autoattend.domain.usecase.StartResult
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAttendPolicyTest {
    @Test
    fun masksNumberAndKeepsLastFour() {
        assertEquals("+•••••• 2671", PhoneNumbers.mask("+14155552671"))
        assertEquals("No number", PhoneNumbers.mask("   "))
    }

    @Test
    fun rejectsShortAndMatchesSafely() {
        assertTrue(PhoneNumbers.validate("911") is app.autoattend.domain.phone.PhoneValidation.Invalid)
        assertEquals("+14155552671", (PhoneNumbers.validate("+1 (415) 555-2671") as app.autoattend.domain.phone.PhoneValidation.Valid).normalized)
        assertTrue(PhoneNumbers.sameNumber("+1 (415) 555-2671", "4155552671"))
        assertFalse(PhoneNumbers.sameNumber("123456", "1234567"))
        assertFalse(PhoneNumbers.sameNumber("4155552671", "4155550000"))
        assertTrue(PhoneNumbers.isWellKnownEmergency("911"))
    }

    @Test
    fun nextAlarmUsesWallClockAndSkipsPastTime() {
        val zone = ZoneOffset.UTC
        val morning = Instant.parse("2026-01-01T08:00:00Z").toEpochMilli()
        val atNine = Instant.parse("2026-01-01T09:00:00Z").toEpochMilli()
        assertEquals(atNine, NextAlarmCalculator.nextTriggerMillis(9, 0, morning, zone))
        val justAfter = Instant.parse("2026-01-01T09:00:00Z").toEpochMilli()
        val tomorrow = Instant.parse("2026-01-02T09:00:00Z").toEpochMilli()
        assertEquals(tomorrow, NextAlarmCalculator.nextTriggerMillis(9, 0, justAfter, zone))
    }

    @Test
    fun timeZoneChangeMovesTheInstant() {
        val now = Instant.parse("2026-06-01T12:00:00Z").toEpochMilli()
        val london = NextAlarmCalculator.nextTriggerMillis(9, 0, now, ZoneId.of("Europe/London"))
        val tokyo = NextAlarmCalculator.nextTriggerMillis(9, 0, now, ZoneId.of("Asia/Tokyo"))
        assertTrue(london != tokyo)
    }

    @Test
    fun springForwardGapStillReturnsAFutureInstant() {
        val zone = ZoneId.of("America/New_York")
        val beforeGap = Instant.parse("2026-03-08T06:30:00Z").toEpochMilli()
        val next = NextAlarmCalculator.nextTriggerMillis(2, 30, beforeGap, zone)
        assertTrue(next > beforeGap)
    }

    @Test
    fun personalCallsAreNeverEligibleForAutoHangup() {
        val attempt = activeAttempt()
        val incoming = observed(id = "in", direction = CallDirection.INCOMING, state = ObservedCallState.RINGING, token = null)
        val outgoingOther = observed(id = "out", direction = CallDirection.OUTGOING, state = ObservedCallState.DIALING, token = null)
        val wrongToken = observed(id = "bad", direction = CallDirection.OUTGOING, state = ObservedCallState.DIALING, token = "other")
        val differentNumber = observed(
            id = "num",
            direction = CallDirection.OUTGOING,
            state = ObservedCallState.DIALING,
            token = attempt.token,
            handle = "+19995550100",
        )
        val ringingUnknown = observed(id = "ring", direction = CallDirection.UNKNOWN, state = ObservedCallState.RINGING, token = attempt.token)
        listOf(incoming, outgoingOther, wrongToken, differentNumber, ringingUnknown).forEach { call ->
            val decision = DisconnectPolicy.evaluate(call, attempt, isEmergency = false)
            assertTrue(call.callId, decision is DisconnectEvaluation.DoNotTouch)
            assertFalse(DisconnectPolicy.automationDisconnectAllowed(decision, attempt.token, call.callId))
        }
    }

    @Test
    fun onlyTheMatchingOutgoingCallCanBeHungUp() {
        val attempt = activeAttempt()
        val ours = observed(id = "ours", direction = CallDirection.OUTGOING, state = ObservedCallState.DIALING, token = attempt.token)
        val personal = observed(id = "personal", direction = CallDirection.INCOMING, state = ObservedCallState.RINGING, token = null)
        val ourDecision = DisconnectPolicy.evaluate(ours, attempt, isEmergency = false)
        val personalDecision = DisconnectPolicy.evaluate(personal, attempt, isEmergency = false)
        assertTrue(ourDecision is DisconnectEvaluation.Arm)
        assertEquals("ours", (ourDecision as DisconnectEvaluation.Arm).callId)
        assertTrue(DisconnectPolicy.automationDisconnectAllowed(ourDecision, attempt.token, "ours"))
        assertFalse(DisconnectPolicy.automationDisconnectAllowed(ourDecision, attempt.token, "personal"))
        assertTrue(personalDecision is DisconnectEvaluation.DoNotTouch)
    }

    @Test
    fun emergencyNumberIsNeverDisconnectedEvenWithAMatchingToken() {
        val attempt = activeAttempt()
        val call = observed(id = "e", direction = CallDirection.OUTGOING, state = ObservedCallState.DIALING, token = attempt.token)
        val decision = DisconnectPolicy.evaluate(call, attempt, isEmergency = true)
        assertTrue(decision is DisconnectEvaluation.DoNotTouch)
    }

    @Test
    fun alreadyEndedMatchDoesNotAskForAnotherDisconnect() {
        val attempt = activeAttempt()
        val call = observed(id = "done", direction = CallDirection.OUTGOING, state = ObservedCallState.DISCONNECTED, token = attempt.token)
        assertTrue(DisconnectPolicy.evaluate(call, attempt, false) is DisconnectEvaluation.AlreadyEnded)
    }

    @Test
    fun outcomeRequiresObservedDisconnect() {
        assertEquals(CallOutcome.COMPLETED, OutcomePolicy.resolve(disconnectRequested = true, disconnectConfirmed = true))
        assertEquals(CallOutcome.ENDED_EARLY, OutcomePolicy.resolve(disconnectRequested = false, disconnectConfirmed = true))
        assertEquals(
            CallOutcome.DISCONNECT_UNCONFIRMED,
            OutcomePolicy.resolve(disconnectRequested = true, disconnectConfirmed = false),
        )
    }

    @Test
    fun duplicateOccurrenceIsSuppressed() {
        val attempt = activeAttempt().copy(phase = AttemptPhase.FINISHED)
        val decision = AttemptPolicy.decide(attempt, attempt.occurrenceKey, nowMillis = 10_000)
        assertTrue(decision is StartDecision.Suppressed)
        val nextDay = AttemptPolicy.decide(attempt, attempt.occurrenceKey + 86_400_000, nowMillis = 10_000)
        assertTrue(nextDay is StartDecision.Proceed)
    }

    @Test
    fun tokenExtractorIgnoresBlankValues() {
        assertEquals("abc", CallTokenExtractor.extract(null, " ", "abc"))
        assertEquals(null, CallTokenExtractor.extract(null, "", null))
    }

    @Test
    fun countdownAndClockFormatting() {
        assertEquals("Not scheduled", formatCountdown(0, null))
        assertEquals("Due now", formatCountdown(5_000, 5_000))
        assertEquals("1h 05m", formatCountdown(0, 3_900_000))
        assertEquals("9:05 AM", formatClock(9, 5, is24Hour = false))
        assertEquals("21:05", formatClock(21, 5, is24Hour = true))
    }

    @Test
    fun saveDoesNotArmWithoutDialerRole() = runBlocking {
        val harness = Harness()
        harness.permissions.snapshot = granted().copy(defaultDialer = false)
        val result = harness.schedule.save("+14155552671", 9, 0, 20)
        assertTrue(result is SaveResult.NeedsAccess)
        assertTrue(AccessBlocker.DEFAULT_DIALER in (result as SaveResult.NeedsAccess).blockers)
        assertFalse(harness.schedules.getConfig().enabled)
        assertTrue(harness.alarms.scheduled.isEmpty())
    }

    @Test
    fun saveArmsExactNextAlarmWhenAccessIsComplete() = runBlocking {
        val harness = Harness()
        val result = harness.schedule.save("+1 (415) 555-2671", 9, 0, 20)
        assertTrue(result is SaveResult.Armed)
        assertEquals("+14155552671", harness.schedules.getConfig().phoneNumber)
        assertEquals(1, harness.alarms.scheduled.size)
        assertTrue(harness.schedules.getConfig().enabled)
    }

    @Test
    fun saveRejectsEmergencyNumbers() = runBlocking {
        val harness = Harness()
        harness.emergency.blocked = setOf("999999")
        val result = harness.schedule.save("999999", 9, 0, 20)
        assertTrue(result is SaveResult.Invalid)
        assertTrue(harness.alarms.scheduled.isEmpty())
    }

    @Test
    fun missedAlarmIsRecordedAndTheNextDayIsScheduled() = runBlocking {
        val harness = Harness()
        val yesterday = harness.clock.now - 3 * 60 * 60 * 1000
        harness.schedules.updateConfig {
            it.copy(phoneNumber = "+14155552671", enabled = true, hour = 9, minute = 0, nextAlarmAtMillis = yesterday)
        }
        val result = harness.schedule.rescheduleFromStored()
        assertTrue(result is app.autoattend.domain.usecase.RescheduleResult.MissedAndRescheduled)
        assertEquals(CallOutcome.MISSED_WHILE_OFF, harness.history.records.single().outcome)
        assertEquals(false, harness.history.records.single().disconnectRequested)
        assertTrue(harness.alarms.scheduled.single().second > harness.clock.now)
    }

    @Test
    fun startDoesNotPlaceWhenLineIsBusyOrDuplicate() = runBlocking {
        val harness = Harness()
        val whenMillis = 1_700_000_000_000
        harness.schedules.updateConfig {
            it.copy(phoneNumber = "+14155552671", enabled = true, nextAlarmAtMillis = whenMillis, durationSec = 20)
        }
        harness.line.inCall = true
        val busy = harness.start.start(whenMillis)
        assertTrue(busy is StartResult.Failed)
        assertEquals(CallOutcome.FAILED_LINE_BUSY, (busy as StartResult.Failed).outcome)
        assertTrue(harness.placer.attendance.isEmpty())
        assertEquals(1, harness.history.records.size)

        harness.line.inCall = false
        val nextKey = harness.schedules.getConfig().nextAlarmAtMillis ?: 0L
        harness.attempts.updateAttempt {
            AttemptSnapshot(
                occurrenceKey = nextKey,
                token = "already",
                phoneNumber = "+14155552671",
                durationSec = 20,
                phase = AttemptPhase.PLACED,
                startedAtMillis = harness.clock.now,
            )
        }
        val duplicate = harness.start.start(harness.schedules.getConfig().nextAlarmAtMillis ?: 0)
        assertTrue(duplicate is StartResult.Suppressed)
        assertTrue(harness.placer.attendance.isEmpty())
    }

    @Test
    fun startPlacesOnlyTheConfiguredNumberWithAToken() = runBlocking {
        val harness = Harness()
        val whenMillis = harness.clock.now + 60_000
        harness.clock.now = whenMillis - 1_000
        harness.schedules.updateConfig {
            it.copy(
                phoneNumber = "+14155552671",
                enabled = true,
                nextAlarmAtMillis = whenMillis,
                durationSec = 15,
            )
        }
        val result = harness.start.start(whenMillis)
        assertTrue(result is StartResult.Placed)
        assertEquals("+14155552671" to "token-1", harness.placer.attendance.single())
        assertEquals(AttemptPhase.PLACED, harness.attempts.getAttempt().phase)
        assertEquals(1, harness.alarms.watchdogs.size)
    }

    @Test
    fun finishRecordsConfirmationAndDoesNotDoubleWrite() = runBlocking {
        val harness = Harness()
        harness.schedules.updateConfig {
            it.copy(phoneNumber = "+14155552671", enabled = true, hour = 9, minute = 0)
        }
        harness.attempts.updateAttempt {
            AttemptSnapshot(
                occurrenceKey = 50,
                token = "token-1",
                phoneNumber = "+14155552671",
                durationSec = 20,
                phase = AttemptPhase.DISCONNECT_REQUESTED,
                startedAtMillis = harness.clock.now - 20_000,
                disconnectRequested = true,
            )
        }
        val outcome = harness.disconnect.finish(
            ObservedFinish(
                token = "token-1",
                disconnectRequested = true,
                disconnectConfirmed = true,
                endedAtMillis = harness.clock.now,
            ),
        )
        assertEquals(CallOutcome.COMPLETED, outcome)
        val again = harness.disconnect.finish(
            ObservedFinish("token-1", true, true, harness.clock.now),
        )
        assertEquals(null, again)
        assertEquals(1, harness.history.records.size)
        assertTrue(harness.history.records.single().disconnectConfirmed)
        assertEquals(20, harness.history.records.single().actualDurationSec)
        assertEquals(1, harness.alarms.scheduled.size)
    }

    @Test
    fun unconfirmedHangupIsNotStoredAsSuccess() = runBlocking {
        val harness = Harness()
        harness.schedules.updateConfig { it.copy(phoneNumber = "+14155552671", enabled = true, hour = 9, minute = 0) }
        harness.attempts.updateAttempt {
            AttemptSnapshot(
                occurrenceKey = 70,
                token = "token-1",
                phoneNumber = "+14155552671",
                durationSec = 20,
                phase = AttemptPhase.IDENTIFIED,
                startedAtMillis = harness.clock.now - 20_000,
            )
        }
        val outcome = harness.disconnect.reconcile("token-1")
        assertEquals(CallOutcome.DISCONNECT_UNCONFIRMED, outcome)
        assertFalse(harness.history.records.single().disconnectConfirmed)
        assertFalse(harness.history.records.single().disconnectRequested)
    }

    private fun activeAttempt() = AttemptSnapshot(
        occurrenceKey = 100,
        token = "token-1",
        phoneNumber = "+14155552671",
        durationSec = 20,
        phase = AttemptPhase.PLACED,
        startedAtMillis = 1_000,
    )

    private fun observed(
        id: String,
        direction: CallDirection,
        state: ObservedCallState,
        token: String?,
        handle: String = "+14155552671",
    ) = ObservedCall(id, handle, direction, state, token)

    private fun granted() = PermissionSnapshot(
        callPhone = true,
        readPhoneState = true,
        notifications = true,
        defaultDialer = true,
        exactAlarm = true,
        batteryUnrestricted = true,
        fullScreenIntent = true,
    )

    private inner class Harness {
        val clock = MutableClock(Instant.parse("2026-06-01T15:00:00Z").toEpochMilli())
        val schedules = MemorySchedules()
        val attempts = MemoryAttempts()
        val history = MemoryHistory()
        val alarms = MemoryAlarms()
        val permissions = MemoryPermissions(granted())
        val emergency = MemoryEmergency()
        val line = MemoryLine()
        val placer = MemoryPlacer()
        val lock = AutomationLock()
        val zone = ZoneProvider { ZoneOffset.UTC }
        val next = NextCallScheduler(schedules, alarms, clock, zone)
        val disconnect = DisconnectCallUseCase(attempts, history, alarms, clock, lock, next)
        val schedule = ScheduleUseCase(schedules, history, alarms, permissions, emergency, clock, zone, lock, next)
        val start = StartCallUseCase(
            schedules = schedules,
            attempts = attempts,
            history = history,
            alarms = alarms,
            placer = placer,
            permissions = permissions,
            lineStatus = line,
            clock = clock,
            tokens = TokenFactory { "token-1" },
            lock = lock,
            nextCallScheduler = next,
            disconnectCallUseCase = disconnect,
        )
    }
}

private class MutableClock(var now: Long) : AppClock {
    override fun now(): Long = now
}

private class MemorySchedules(initial: ScheduleConfig = ScheduleConfig()) : ScheduleRepository {
    private val state = MutableStateFlow(initial)
    override suspend fun getConfig(): ScheduleConfig = state.value
    override suspend fun updateConfig(transform: (ScheduleConfig) -> ScheduleConfig) {
        state.value = transform(state.value)
    }
    override fun observeConfig(): Flow<ScheduleConfig> = state
}

private class MemoryAttempts : AttemptStore {
    private val state = MutableStateFlow(AttemptSnapshot())
    override suspend fun getAttempt(): AttemptSnapshot = state.value
    override suspend fun updateAttempt(transform: (AttemptSnapshot) -> AttemptSnapshot) {
        state.value = transform(state.value)
    }
    override fun observeAttempt(): Flow<AttemptSnapshot> = state
}

private class MemoryHistory : CallHistoryRepository {
    val records = mutableListOf<CallRecord>()
    override fun observeHistory(): Flow<List<CallRecord>> = MutableStateFlow(records.toList())
    override suspend fun insertIfAbsent(record: CallRecord) {
        if (records.none { it.token == record.token }) records += record
    }
    override suspend fun findByToken(token: String): CallRecord? = records.find { it.token == token }
    override suspend fun hasOccurrence(occurrenceKey: Long): Boolean = records.any { it.occurrenceKey == occurrenceKey }
    override suspend fun clear() = records.clear()
}

private class MemoryAlarms : AlarmScheduler {
    val scheduled = mutableListOf<Pair<Long, Long>>()
    val watchdogs = mutableListOf<Pair<Long, String>>()
    override fun scheduleCall(triggerAtMillis: Long, occurrenceKey: Long): Boolean {
        scheduled.clear()
        scheduled += triggerAtMillis to occurrenceKey
        return true
    }
    override fun cancelCall() {
        scheduled.clear()
    }
    override fun scheduleWatchdog(triggerAtMillis: Long, token: String): Boolean {
        watchdogs += triggerAtMillis to token
        return true
    }
    override fun cancelWatchdog() {
        watchdogs.clear()
    }
}

private class MemoryPermissions(var snapshot: PermissionSnapshot) : PermissionGateway {
    override fun snapshot(): PermissionSnapshot = snapshot
}

private class MemoryEmergency : EmergencyDirectory {
    var blocked: Set<String> = emptySet()
    override fun isEmergency(rawNumber: String): Boolean {
        val digits = rawNumber.filter { it.isDigit() }
        return PhoneNumbers.isWellKnownEmergency(rawNumber) || digits in blocked
    }
}

private class MemoryLine : DeviceLineStatus {
    var inCall: Boolean = false
    var hasAccount: Boolean = true
    override fun snapshot(): LineSnapshot = LineSnapshot(inCall, hasAccount)
}

private class MemoryPlacer : CallPlacer {
    val attendance = mutableListOf<Pair<String, String>>()
    var failure: String? = null
    override fun placeAttendanceCall(number: String, token: String) {
        failure?.let { throw CallPlaceException(it) }
        attendance += number to token
    }
    override fun placeManualCall(number: String) = Unit
}
