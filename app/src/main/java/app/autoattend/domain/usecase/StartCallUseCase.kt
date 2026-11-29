package app.autoattend.domain.usecase

import app.autoattend.domain.call.AttemptPolicy
import app.autoattend.domain.call.StartDecision
import app.autoattend.domain.gateway.AlarmScheduler
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.gateway.CallPlaceException
import app.autoattend.domain.gateway.CallPlacer
import app.autoattend.domain.gateway.DeviceLineStatus
import app.autoattend.domain.gateway.PermissionGateway
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.gateway.TokenFactory
import app.autoattend.domain.model.AccessBlocker
import app.autoattend.domain.model.AttemptPhase
import app.autoattend.domain.model.AttemptSnapshot
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import javax.inject.Inject

sealed interface StartResult {
    data class Placed(val token: String, val durationSec: Int) : StartResult
    data class Suppressed(val reason: String) : StartResult
    data class Failed(val outcome: CallOutcome, val detail: String) : StartResult
    data object Ignored : StartResult
}

class StartCallUseCase @Inject constructor(
    private val schedules: ScheduleRepository,
    private val attempts: AttemptStore,
    private val history: CallHistoryRepository,
    private val alarms: AlarmScheduler,
    private val placer: CallPlacer,
    private val permissions: PermissionGateway,
    private val lineStatus: DeviceLineStatus,
    private val clock: AppClock,
    private val tokens: TokenFactory,
    private val lock: AutomationLock,
    private val nextCallScheduler: NextCallScheduler,
    private val disconnectCallUseCase: DisconnectCallUseCase,
) {
    suspend fun start(occurrenceKey: Long): StartResult {
        if (occurrenceKey <= 0L) return StartResult.Ignored
        val prepared = lock.exclusive { prepareLocked(occurrenceKey) }
        when (prepared) {
            is Prepare.Ready -> Unit
            is Prepare.Done -> return prepared.result
        }
        try {
            placer.placeAttendanceCall(prepared.number, prepared.token)
        } catch (error: CallPlaceException) {
            return failAfterPlace(prepared, error.message ?: "The phone service rejected the attendance call.")
        } catch (error: SecurityException) {
            return failAfterPlace(
                prepared,
                "AutoAttend couldn't place the call. Set it as the default phone app and allow phone permission.",
            )
        } catch (error: Exception) {
            return failAfterPlace(prepared, "The phone service rejected the attendance call.")
        }
        return lock.exclusive {
            val current = attempts.getAttempt()
            if (current.token != prepared.token) {
                StartResult.Placed(prepared.token, prepared.durationSec)
            } else if (
                current.phase == AttemptPhase.IDENTIFIED ||
                current.phase == AttemptPhase.DISCONNECT_REQUESTED ||
                current.phase == AttemptPhase.FINISHED
            ) {
                alarms.scheduleWatchdog(
                    triggerAtMillis = (current.startedAtMillis ?: clock.now()) + prepared.durationSec * 1000L + WATCHDOG_EXTRA_MS,
                    token = prepared.token,
                )
                StartResult.Placed(prepared.token, prepared.durationSec)
            } else {
                attempts.updateAttempt { it.copy(phase = AttemptPhase.PLACED) }
                alarms.scheduleWatchdog(
                    triggerAtMillis = (current.startedAtMillis ?: clock.now()) + prepared.durationSec * 1000L + WATCHDOG_EXTRA_MS,
                    token = prepared.token,
                )
                StartResult.Placed(prepared.token, prepared.durationSec)
            }
        }
    }

    private suspend fun failAfterPlace(prepared: Prepare.Ready, detail: String): StartResult {
        return lock.exclusive {
            val current = attempts.getAttempt()
            if (current.token == prepared.token &&
                (
                    current.phase == AttemptPhase.IDENTIFIED ||
                        current.phase == AttemptPhase.DISCONNECT_REQUESTED ||
                        current.phase == AttemptPhase.FINISHED
                    )
            ) {
                return@exclusive StartResult.Placed(prepared.token, prepared.durationSec)
            }
            recordFailure(
                occurrenceKey = prepared.occurrenceKey,
                phone = prepared.number,
                durationSec = prepared.durationSec,
                token = prepared.token,
                startedAt = current.startedAtMillis,
                outcome = CallOutcome.FAILED_PLACE_CALL,
                detail = detail,
            )
            nextCallScheduler.scheduleNextFromConfig()
            StartResult.Failed(CallOutcome.FAILED_PLACE_CALL, detail)
        }
    }

    private suspend fun prepareLocked(occurrenceKey: Long): Prepare {
        val config = schedules.getConfig()
        if (!config.enabled) {
            alarms.cancelCall()
            return Prepare.Done(StartResult.Ignored)
        }
        if (config.nextAlarmAtMillis == null || config.nextAlarmAtMillis != occurrenceKey) {
            return Prepare.Done(
                StartResult.Suppressed("This alarm does not match the current schedule."),
            )
        }
        when (val decision = AttemptPolicy.decide(attempts.getAttempt(), occurrenceKey, clock.now())) {
            is StartDecision.Proceed -> Unit
            is StartDecision.Suppressed -> return Prepare.Done(StartResult.Suppressed(decision.reason))
            is StartDecision.Stale -> {
                disconnectCallUseCase.closeWithoutRescheduleLocked(decision.token)
                val closed = attempts.getAttempt()
                if (closed.occurrenceKey == occurrenceKey) {
                    nextCallScheduler.scheduleNextFromConfig()
                    return Prepare.Done(
                        StartResult.Suppressed("This scheduled attendance call already finished."),
                    )
                }
            }
        }
        val blockers = permissions.snapshot().armBlockers()
        if (blockers.isNotEmpty()) {
            val outcome = outcomeFor(blockers.first())
            val detail = detailFor(blockers.first())
            recordFailure(
                occurrenceKey = occurrenceKey,
                phone = config.phoneNumber,
                durationSec = config.durationSec,
                token = "failed-$occurrenceKey-${outcome.name}",
                startedAt = null,
                outcome = outcome,
                detail = detail,
            )
            nextCallScheduler.scheduleNextFromConfig()
            return Prepare.Done(StartResult.Failed(outcome, detail))
        }
        val line = try {
            lineStatus.snapshot()
        } catch (error: Exception) {
            val detail = "AutoAttend could not confirm the line was free, so it did not place a call."
            recordFailure(
                occurrenceKey = occurrenceKey,
                phone = config.phoneNumber,
                durationSec = config.durationSec,
                token = "failed-$occurrenceKey-${CallOutcome.FAILED_LINE_UNKNOWN.name}",
                startedAt = null,
                outcome = CallOutcome.FAILED_LINE_UNKNOWN,
                detail = detail,
            )
            nextCallScheduler.scheduleNextFromConfig()
            return Prepare.Done(StartResult.Failed(CallOutcome.FAILED_LINE_UNKNOWN, detail))
        }
        if (line.inCall) {
            val detail = "Another call is already on the line. AutoAttend did not place a new call and did not end the current one."
            recordFailure(
                occurrenceKey = occurrenceKey,
                phone = config.phoneNumber,
                durationSec = config.durationSec,
                token = "failed-$occurrenceKey-${CallOutcome.FAILED_LINE_BUSY.name}",
                startedAt = null,
                outcome = CallOutcome.FAILED_LINE_BUSY,
                detail = detail,
            )
            nextCallScheduler.scheduleNextFromConfig()
            return Prepare.Done(StartResult.Failed(CallOutcome.FAILED_LINE_BUSY, detail))
        }
        if (!line.hasOutgoingAccount) {
            val detail = "This phone has no outgoing calling account, so the attendance call was not placed."
            recordFailure(
                occurrenceKey = occurrenceKey,
                phone = config.phoneNumber,
                durationSec = config.durationSec,
                token = "failed-$occurrenceKey-${CallOutcome.FAILED_NO_PHONE_ACCOUNT.name}",
                startedAt = null,
                outcome = CallOutcome.FAILED_NO_PHONE_ACCOUNT,
                detail = detail,
            )
            nextCallScheduler.scheduleNextFromConfig()
            return Prepare.Done(StartResult.Failed(CallOutcome.FAILED_NO_PHONE_ACCOUNT, detail))
        }
        val token = tokens.newToken()
        val started = clock.now()
        attempts.updateAttempt {
            AttemptSnapshot(
                occurrenceKey = occurrenceKey,
                token = token,
                phoneNumber = config.phoneNumber,
                durationSec = config.durationSec,
                phase = AttemptPhase.PLACING,
                startedAtMillis = started,
                identifiedAtMillis = null,
                disconnectRequested = false,
            )
        }
        return Prepare.Ready(
            occurrenceKey = occurrenceKey,
            token = token,
            number = config.phoneNumber,
            durationSec = config.durationSec,
        )
    }

    private suspend fun recordFailure(
        occurrenceKey: Long,
        phone: String,
        durationSec: Int,
        token: String,
        startedAt: Long?,
        outcome: CallOutcome,
        detail: String,
    ) {
        val now = clock.now()
        history.insertIfAbsent(
            CallRecord(
                occurrenceKey = occurrenceKey,
                token = token,
                phoneNumber = phone,
                scheduledAtMillis = occurrenceKey,
                startedAtMillis = startedAt,
                endedAtMillis = null,
                requestedDurationSec = durationSec,
                actualDurationSec = null,
                outcome = outcome,
                disconnectRequested = false,
                disconnectConfirmed = false,
                failureDetail = detail,
                createdAtMillis = now,
            ),
        )
        attempts.updateAttempt {
            AttemptSnapshot(
                occurrenceKey = occurrenceKey,
                token = token,
                phoneNumber = phone,
                durationSec = durationSec,
                phase = AttemptPhase.FINISHED,
                startedAtMillis = startedAt,
                identifiedAtMillis = null,
                disconnectRequested = false,
            )
        }
        alarms.cancelWatchdog()
    }

    private fun outcomeFor(blocker: AccessBlocker): CallOutcome = when (blocker) {
        AccessBlocker.CALL_PHONE -> CallOutcome.FAILED_PERMISSION
        AccessBlocker.DEFAULT_DIALER -> CallOutcome.FAILED_NOT_DIALER
        AccessBlocker.EXACT_ALARM -> CallOutcome.FAILED_EXACT_ALARM
    }

    private fun detailFor(blocker: AccessBlocker): String = when (blocker) {
        AccessBlocker.CALL_PHONE -> "Phone permission is off, so the attendance call was not placed."
        AccessBlocker.DEFAULT_DIALER ->
            "AutoAttend is not the default phone app, so the call was not placed and no hang-up was attempted."
        AccessBlocker.EXACT_ALARM -> "Exact alarms are off, so the attendance call was not placed."
    }

    private sealed interface Prepare {
        data class Ready(
            val occurrenceKey: Long,
            val token: String,
            val number: String,
            val durationSec: Int,
        ) : Prepare

        data class Done(val result: StartResult) : Prepare
    }

    private companion object {
        const val WATCHDOG_EXTRA_MS = 45_000L
    }
}
