package app.autoattend.telecom

import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import app.autoattend.domain.call.CallTokenExtractor
import app.autoattend.domain.call.DisconnectPolicy
import app.autoattend.domain.gateway.AppClock
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.AutomationLock
import app.autoattend.domain.gateway.EmergencyDirectory
import app.autoattend.domain.model.CallDirection
import app.autoattend.domain.model.ObservedCall
import app.autoattend.domain.model.ObservedCallState
import app.autoattend.domain.phone.PhoneNumbers
import app.autoattend.domain.call.DisconnectEvaluation
import app.autoattend.domain.usecase.DisconnectCallUseCase
import app.autoattend.domain.usecase.ObservedFinish
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Presents every call while AutoAttend is the default phone app.
 * Automation hangs up only the single outgoing call whose token and number match the
 * attendance attempt. The request is confirmed only after the call reports DISCONNECTED.
 */
@AndroidEntryPoint
class AutoAttendInCallService : InCallService() {
    @Inject lateinit var attempts: AttemptStore
    @Inject lateinit var disconnectCall: DisconnectCallUseCase
    @Inject lateinit var emergency: EmergencyDirectory
    @Inject lateinit var clock: AppClock
    @Inject lateinit var lock: AutomationLock
    @Inject lateinit var registry: LiveCallRegistry
    @Inject lateinit var uiBus: InCallUiBus
    @Inject lateinit var controls: InCallControls
    @Inject lateinit var notifier: InCallNotifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val timers = ConcurrentHashMap<String, Job>()
    private val armedTokens = ConcurrentHashMap<String, String>()
    private val countdownEnds = ConcurrentHashMap<String, Long>()
    private val callbacks = ConcurrentHashMap<String, Call.Callback>()

    override fun onCreate() {
        super.onCreate()
        controls.setRoute = { route -> setAudioRoute(route) }
        controls.setMuted = { muted -> setMuted(muted) }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val id = registry.add(call)
        val callback = object : Call.Callback() {
            override fun onStateChanged(changed: Call, state: Int) {
                publish()
                if (state == Call.STATE_DISCONNECTED) {
                    val token = armedTokens[id] ?: return
                    cleanupScope.launch {
                        disconnectCall.finish(
                            ObservedFinish(
                                token = token,
                                disconnectRequested = false,
                                disconnectConfirmed = true,
                                endedAtMillis = clock.now(),
                            ),
                        )
                        publish()
                    }
                }
            }
        }
        callbacks[id] = callback
        call.registerCallback(callback)
        scope.launch { consider(call, id) }
        publish()
        openUi()
    }

    override fun onCallRemoved(call: Call) {
        val id = registry.remove(call)
        if (id != null) {
            timers.remove(id)?.cancel()
            callbacks.remove(id)?.let { callback -> call.unregisterCallback(callback) }
            countdownEnds.remove(id)
            val token = armedTokens.remove(id)
            if (token != null && call.state == Call.STATE_DISCONNECTED) {
                cleanupScope.launch {
                    disconnectCall.finish(
                        ObservedFinish(
                            token = token,
                            disconnectRequested = false,
                            disconnectConfirmed = true,
                            endedAtMillis = clock.now(),
                        ),
                    )
                }
            }
        }
        publish()
        super.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        uiBus.update {
            it.copy(
                speakerOn = audioState.route == CallAudioState.ROUTE_SPEAKER,
                muted = audioState.isMuted,
            )
        }
    }

    override fun onDestroy() {
        timers.values.forEach { it.cancel() }
        timers.clear()
        controls.setRoute = null
        controls.setMuted = null
        cleanupScope.launch {
            val attempt = attempts.getAttempt()
            if (attempt.isActive) {
                disconnectCall.reconcile(attempt.token)
            }
            notifier.cancel(this@AutoAttendInCallService)
        }
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun consider(call: Call, id: String) {
        val observed = call.toObserved(id)
        val attempt = attempts.getAttempt()
        val emergencyNumber = emergency.isEmergency(observed.handleRaw.orEmpty())
        when (val decision = DisconnectPolicy.evaluate(observed, attempt, emergencyNumber)) {
            is DisconnectEvaluation.DoNotTouch -> Unit
            is DisconnectEvaluation.AlreadyEnded -> {
                armedTokens[id] = decision.token
                disconnectCall.finish(
                    ObservedFinish(
                        token = decision.token,
                        disconnectRequested = false,
                        disconnectConfirmed = true,
                        endedAtMillis = clock.now(),
                    ),
                )
            }
            is DisconnectEvaluation.Arm -> {
                val started = attempt.startedAtMillis ?: clock.now()
                arm(call, id, decision, started + decision.durationSec * 1000L)
            }
        }
        publish()
    }

    private fun arm(call: Call, id: String, decision: DisconnectEvaluation.Arm, endsAtMillis: Long) {
        armedTokens[id] = decision.token
        countdownEnds[id] = endsAtMillis
        scope.launch { disconnectCall.markIdentified(decision.token) }
        val job = scope.launch {
            val attempt = attempts.getAttempt()
            val started = attempt.startedAtMillis ?: clock.now()
            val remaining = decision.durationSec * 1000L - (clock.now() - started)
            delay(remaining.coerceAtLeast(0L))
            if (armedTokens[id] != decision.token) return@launch
            disconnectIfStillEligible(call, id, decision.token)
        }
        timers[id] = job
    }

    private suspend fun disconnectIfStillEligible(call: Call, id: String, token: String) {
        val observed = call.toObserved(id)
        val emergencyNumber = emergency.isEmergency(observed.handleRaw.orEmpty())
        val allowed = lock.exclusive {
            val attempt = attempts.getAttempt()
            val decision = DisconnectPolicy.evaluate(observed, attempt, emergencyNumber)
            if (!DisconnectPolicy.automationDisconnectAllowed(decision, token, id)) {
                false
            } else if (call.state == Call.STATE_DISCONNECTED) {
                false
            } else {
                attempts.updateAttempt { current ->
                    if (current.token != token || !current.isActive) current
                    else current.copy(
                        phase = app.autoattend.domain.model.AttemptPhase.DISCONNECT_REQUESTED,
                        disconnectRequested = true,
                    )
                }
                true
            }
        }
        if (!allowed) {
            if (call.state == Call.STATE_DISCONNECTED && armedTokens[id] == token) {
                disconnectCall.finish(
                    ObservedFinish(
                        token = token,
                        disconnectRequested = false,
                        disconnectConfirmed = true,
                        endedAtMillis = clock.now(),
                    ),
                )
            }
            return
        }
        val requested = try {
            if (call.state != Call.STATE_DISCONNECTED) {
                call.disconnect()
            }
            true
        } catch (error: Exception) {
            false
        }
        val confirmed = call.state == Call.STATE_DISCONNECTED || awaitDisconnected(call)
        disconnectCall.finish(
            ObservedFinish(
                token = token,
                disconnectRequested = requested,
                disconnectConfirmed = confirmed,
                endedAtMillis = clock.now(),
                detail = if (!requested) {
                    "AutoAttend could not request hang-up for the attendance call."
                } else {
                    null
                },
            ),
        )
        publish()
    }

    private suspend fun awaitDisconnected(call: Call): Boolean {
        if (call.state == Call.STATE_DISCONNECTED) return true
        val signaled = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val callback = object : Call.Callback() {
                    override fun onStateChanged(changed: Call, state: Int) {
                        if (state == Call.STATE_DISCONNECTED && continuation.isActive) {
                            continuation.resume(true)
                        }
                    }
                }
                call.registerCallback(callback)
                continuation.invokeOnCancellation { call.unregisterCallback(callback) }
                if (call.state == Call.STATE_DISCONNECTED && continuation.isActive) {
                    continuation.resume(true)
                }
            }
        }
        return signaled == true || call.state == Call.STATE_DISCONNECTED
    }

    private fun publish() {
        val attemptToken = armedTokens.values.toSet()
        val calls = registry.snapshot().map { (id, call) ->
            val observed = call.toObserved(id)
            val autoAttend = armedTokens[id] != null && attemptToken.contains(armedTokens[id])
            val incoming = observed.direction == CallDirection.INCOMING ||
                (observed.direction == CallDirection.UNKNOWN && observed.state == ObservedCallState.RINGING)
            val number = observed.handleRaw?.takeIf { it.isNotBlank() }
            val title = if (autoAttend) {
                getString(app.autoattend.R.string.in_call_attendance)
            } else {
                number ?: getString(app.autoattend.R.string.unknown_number)
            }
            val subtitle = if (autoAttend) {
                PhoneNumbers.mask(number.orEmpty())
            } else {
                statusLabel(observed.state, incoming)
            }
            LiveCallUi(
                id = id,
                title = title,
                subtitle = subtitle,
                autoAttend = autoAttend,
                status = statusLabel(observed.state, incoming),
                showAnswer = incoming && observed.state == ObservedCallState.RINGING,
                countdownEndsAtMillis = countdownEnds[id],
            )
        }
        uiBus.update { current -> current.copy(calls = calls) }
        notifier.show(this, uiBus.session.value)
        if (calls.isEmpty()) notifier.cancel(this)
    }

    private fun statusLabel(state: ObservedCallState, incoming: Boolean): String = when (state) {
        ObservedCallState.RINGING -> if (incoming) getString(app.autoattend.R.string.status_incoming) else getString(app.autoattend.R.string.status_calling)
        ObservedCallState.DIALING, ObservedCallState.CONNECTING -> getString(app.autoattend.R.string.status_calling)
        ObservedCallState.ACTIVE -> getString(app.autoattend.R.string.status_in_call)
        ObservedCallState.DISCONNECTED -> getString(app.autoattend.R.string.status_ended)
        ObservedCallState.OTHER -> getString(app.autoattend.R.string.status_connecting)
    }

    private fun openUi() {
        val intent = Intent(this, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        try {
            startActivity(intent)
        } catch (error: Exception) {
            // The full-screen notification is the fallback when the activity cannot start.
        }
    }

    private fun Call.toObserved(id: String): ObservedCall {
        val extras = details?.extras
        val intentExtras = details?.intentExtras
        val token = CallTokenExtractor.extract(
            topLevel = extras?.getString(AttendanceExtras.TOKEN),
            intentLevel = intentExtras?.getString(AttendanceExtras.TOKEN),
            nested = intentExtras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)
                ?.getString(AttendanceExtras.TOKEN)
                ?: extras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)
                    ?.getString(AttendanceExtras.TOKEN),
        )
        return ObservedCall(
            callId = id,
            handleRaw = details?.handle?.schemeSpecificPart,
            direction = platformDirection(),
            state = platformState(),
            token = token,
        )
    }

    private fun Call.platformDirection(): CallDirection {
        if (Build.VERSION.SDK_INT < 29) return CallDirection.UNKNOWN
        return when (details.callDirection) {
            Call.Details.DIRECTION_OUTGOING -> CallDirection.OUTGOING
            Call.Details.DIRECTION_INCOMING -> CallDirection.INCOMING
            else -> CallDirection.UNKNOWN
        }
    }

    private fun Call.platformState(): ObservedCallState {
        val value = if (Build.VERSION.SDK_INT >= 31) details.state else state
        return when (value) {
            Call.STATE_DIALING -> ObservedCallState.DIALING
            Call.STATE_CONNECTING -> ObservedCallState.CONNECTING
            Call.STATE_RINGING -> ObservedCallState.RINGING
            Call.STATE_ACTIVE, Call.STATE_HOLDING -> ObservedCallState.ACTIVE
            Call.STATE_DISCONNECTED -> ObservedCallState.DISCONNECTED
            else -> ObservedCallState.OTHER
        }
    }

    private companion object {
        const val CONFIRM_TIMEOUT_MS = 8_000L
    }
}
