package app.autoattend.domain.call

import app.autoattend.domain.model.AttemptPhase
import app.autoattend.domain.model.AttemptSnapshot
import app.autoattend.domain.model.CallDirection
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.ObservedCall
import app.autoattend.domain.model.ObservedCallState
import app.autoattend.domain.phone.PhoneNumbers

sealed interface DisconnectEvaluation {
    data class DoNotTouch(val reason: String) : DisconnectEvaluation
    data class Arm(val token: String, val durationSec: Int, val callId: String) : DisconnectEvaluation
    data class AlreadyEnded(val token: String, val callId: String) : DisconnectEvaluation
}

object DisconnectPolicy {
    /**
     * Automation may hang up only a call that is still the outgoing attendance attempt:
     * matching token, matching number, outgoing (or unknown-but-not-ringing on older APIs),
     * and not an emergency number. Anything else is left completely alone.
     */
    fun evaluate(
        call: ObservedCall,
        attempt: AttemptSnapshot,
        isEmergency: Boolean,
    ): DisconnectEvaluation {
        if (!identityMatches(call, attempt) || !canBeOurOutgoingCall(call) || isEmergency) {
            return DisconnectEvaluation.DoNotTouch(rejectionReason(call, attempt, isEmergency))
        }
        if (call.state == ObservedCallState.DISCONNECTED) {
            return DisconnectEvaluation.AlreadyEnded(attempt.token, call.callId)
        }
        return DisconnectEvaluation.Arm(attempt.token, attempt.durationSec, call.callId)
    }

    fun automationDisconnectAllowed(
        evaluation: DisconnectEvaluation,
        expectedToken: String,
        expectedCallId: String,
    ): Boolean {
        return evaluation is DisconnectEvaluation.Arm &&
            evaluation.token == expectedToken &&
            evaluation.callId == expectedCallId
    }

    private fun identityMatches(call: ObservedCall, attempt: AttemptSnapshot): Boolean {
        if (!attempt.isActive || attempt.token.isBlank()) return false
        if (call.token.isNullOrBlank() || call.token != attempt.token) return false
        return PhoneNumbers.sameNumber(call.handleRaw, attempt.phoneNumber)
    }

    private fun canBeOurOutgoingCall(call: ObservedCall): Boolean = when (call.direction) {
        CallDirection.OUTGOING -> true
        CallDirection.INCOMING -> false
        CallDirection.UNKNOWN -> when (call.state) {
            ObservedCallState.DIALING,
            ObservedCallState.CONNECTING,
            ObservedCallState.ACTIVE,
            ObservedCallState.OTHER,
            -> true
            ObservedCallState.RINGING,
            ObservedCallState.DISCONNECTED,
            -> false
        }
    }

    private fun rejectionReason(
        call: ObservedCall,
        attempt: AttemptSnapshot,
        isEmergency: Boolean,
    ): String = when {
        isEmergency -> "emergency"
        !attempt.isActive || attempt.token.isBlank() -> "no-active-attempt"
        call.token.isNullOrBlank() || call.token != attempt.token -> "token"
        !PhoneNumbers.sameNumber(call.handleRaw, attempt.phoneNumber) -> "number"
        !canBeOurOutgoingCall(call) -> "direction"
        else -> "not-eligible"
    }
}

sealed interface StartDecision {
    data object Proceed : StartDecision
    data class Suppressed(val reason: String) : StartDecision
    data class Stale(val token: String) : StartDecision
}

object AttemptPolicy {
    const val STALE_MS: Long = 3 * 60 * 1000L

    fun decide(attempt: AttemptSnapshot, occurrenceKey: Long, nowMillis: Long): StartDecision {
        if (attempt.phase == AttemptPhase.FINISHED &&
            attempt.occurrenceKey == occurrenceKey &&
            attempt.token.isNotBlank()
        ) {
            return StartDecision.Suppressed("This scheduled attendance call already finished.")
        }
        if (!attempt.isActive || attempt.token.isBlank()) {
            return StartDecision.Proceed
        }
        val started = attempt.startedAtMillis ?: nowMillis
        if (nowMillis - started > STALE_MS) {
            return StartDecision.Stale(attempt.token)
        }
        if (attempt.occurrenceKey == occurrenceKey) {
            return StartDecision.Suppressed("This scheduled attendance call is already in progress.")
        }
        return StartDecision.Suppressed("Another attendance call is still in progress.")
    }
}

object OutcomePolicy {
    fun resolve(disconnectRequested: Boolean, disconnectConfirmed: Boolean): CallOutcome {
        return when {
            disconnectRequested && disconnectConfirmed -> CallOutcome.COMPLETED
            !disconnectRequested && disconnectConfirmed -> CallOutcome.ENDED_EARLY
            else -> CallOutcome.DISCONNECT_UNCONFIRMED
        }
    }
}

object CallTokenExtractor {
    fun extract(topLevel: String?, intentLevel: String?, nested: String?): String? {
        return sequenceOf(topLevel, intentLevel, nested).firstOrNull { !it.isNullOrBlank() }
    }
}
