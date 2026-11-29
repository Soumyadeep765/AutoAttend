package app.autoattend.domain.usecase

import app.autoattend.domain.call.OutcomePolicy
import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.model.AttemptPhase
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import javax.inject.Inject

data class ObservedFinish(
    val token: String,
    val disconnectRequested: Boolean,
    val disconnectConfirmed: Boolean,
    val endedAtMillis: Long,
    val detail: String? = null,
)

class DisconnectCallUseCase @Inject constructor(
    private val attempts: AttemptStore,
    private val history: CallHistoryRepository,
    private val alarms: AlarmScheduler,
    private val clock: AppClock,
    private val lock: AutomationLock,
    private val nextCallScheduler: NextCallScheduler,
) {
    suspend fun markIdentified(token: String) = lock.exclusive {
        val now = clock.now()
        attempts.updateAttempt { current ->
            if (current.token != token || current.phase == AttemptPhase.FINISHED || current.phase == AttemptPhase.NONE) {
                current
            } else {
                current.copy(
                    phase = if (current.phase == AttemptPhase.DISCONNECT_REQUESTED) {
                        current.phase
                    } else {
                        AttemptPhase.IDENTIFIED
                    },
                    identifiedAtMillis = current.identifiedAtMillis ?: now,
                )
            }
        }
    }

    suspend fun markDisconnectRequested(token: String) = lock.exclusive {
        attempts.updateAttempt { current ->
            if (current.token != token || !current.isActive) current
            else current.copy(phase = AttemptPhase.DISCONNECT_REQUESTED, disconnectRequested = true)
        }
    }

    suspend fun finish(input: ObservedFinish): CallOutcome? = lock.exclusive {
        finishLocked(input)
    }

    suspend fun reconcile(token: String): CallOutcome? = lock.exclusive {
        reconcileLocked(token)
    }

    /**
     * Caller must hold [AutomationLock]. Closes the attempt and arms the following day.
     */
    suspend fun reconcileLocked(token: String): CallOutcome? {
        val outcome = closeWithoutRescheduleLocked(token) ?: return null
        nextCallScheduler.scheduleNextFromConfig()
        return outcome
    }

    /**
     * Caller must hold [AutomationLock]. Records an unconfirmed ending and does not schedule.
     * Used when a newer alarm is about to run and must not be replaced by the stale attempt.
     */
    suspend fun closeWithoutRescheduleLocked(token: String): CallOutcome? {
        val attempt = attempts.getAttempt()
        if (attempt.token != token || !attempt.isActive) return null
        val outcome = if (attempt.phase == AttemptPhase.PLACING || attempt.phase == AttemptPhase.PLACED) {
            CallOutcome.NOT_IDENTIFIED
        } else {
            CallOutcome.DISCONNECT_UNCONFIRMED
        }
        val detail = when (outcome) {
            CallOutcome.NOT_IDENTIFIED ->
                "A call was placed, but AutoAttend could not prove it was the attendance call. No hang-up was requested."
            else -> if (attempt.disconnectRequested) {
                "A hang-up was requested, but the phone never confirmed that the call ended."
            } else {
                "The attendance call was identified, but AutoAttend did not see it end and did not confirm a hang-up."
            }
        }
        writeFinished(
            token = token,
            outcome = outcome,
            disconnectRequested = attempt.disconnectRequested,
            disconnectConfirmed = false,
            endedAt = null,
            detail = detail,
        )
        return outcome
    }

    private suspend fun finishLocked(input: ObservedFinish): CallOutcome? {
        val attempt = attempts.getAttempt()
        if (attempt.token != input.token || !attempt.isActive) return null
        val requested = input.disconnectRequested || attempt.disconnectRequested
        val outcome = OutcomePolicy.resolve(
            disconnectRequested = requested,
            disconnectConfirmed = input.disconnectConfirmed,
        )
        val detail = input.detail ?: when (outcome) {
            CallOutcome.COMPLETED -> "The attendance call ended after AutoAttend requested hang-up."
            CallOutcome.ENDED_EARLY -> "The call ended before the timer. AutoAttend did not need to hang up."
            CallOutcome.DISCONNECT_UNCONFIRMED -> if (requested) {
                "A hang-up was requested, but the phone never confirmed that the call ended."
            } else {
                "The attendance call was identified, but AutoAttend did not see it end and did not confirm a hang-up."
            }
            else -> null
        }
        writeFinished(
            token = input.token,
            outcome = outcome,
            disconnectRequested = requested,
            disconnectConfirmed = input.disconnectConfirmed,
            endedAt = if (input.disconnectConfirmed) input.endedAtMillis else null,
            detail = detail,
        )
        nextCallScheduler.scheduleNextFromConfig()
        alarms.cancelWatchdog()
        return outcome
    }

    private suspend fun writeFinished(
        token: String,
        outcome: CallOutcome,
        disconnectRequested: Boolean,
        disconnectConfirmed: Boolean,
        endedAt: Long?,
        detail: String?,
    ) {
        val attempt = attempts.getAttempt()
        if (attempt.token != token || !attempt.isActive) return
        val now = clock.now()
        val started = attempt.startedAtMillis
        val actual = if (started != null && endedAt != null && endedAt >= started) {
            ((endedAt - started) / 1000L).toInt()
        } else {
            null
        }
        history.insertIfAbsent(
            CallRecord(
                occurrenceKey = attempt.occurrenceKey,
                token = token,
                phoneNumber = attempt.phoneNumber,
                scheduledAtMillis = attempt.occurrenceKey,
                startedAtMillis = started,
                endedAtMillis = endedAt,
                requestedDurationSec = attempt.durationSec,
                actualDurationSec = actual,
                outcome = outcome,
                disconnectRequested = disconnectRequested,
                disconnectConfirmed = disconnectConfirmed,
                failureDetail = detail,
                createdAtMillis = now,
            ),
        )
        attempts.updateAttempt { current ->
            if (current.token != token) current
            else current.copy(phase = AttemptPhase.FINISHED, disconnectRequested = disconnectRequested)
        }
        alarms.cancelWatchdog()
    }
}
