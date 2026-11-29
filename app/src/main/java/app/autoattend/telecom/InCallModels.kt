package app.autoattend.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LiveCallUi(
    val id: String,
    val title: String,
    val subtitle: String,
    val autoAttend: Boolean,
    val status: String,
    val showAnswer: Boolean,
    val countdownEndsAtMillis: Long?,
)

data class InCallSessionUi(
    val calls: List<LiveCallUi> = emptyList(),
    val speakerOn: Boolean = false,
    val muted: Boolean = false,
)

@Singleton
class InCallUiBus @Inject constructor() {
    private val state = MutableStateFlow(InCallSessionUi())
    val session: StateFlow<InCallSessionUi> = state.asStateFlow()

    fun update(transform: (InCallSessionUi) -> InCallSessionUi) {
        state.value = transform(state.value)
    }
}

@Singleton
class LiveCallRegistry @Inject constructor() {
    private val calls = LinkedHashMap<String, Call>()

    fun add(call: Call): String = synchronized(calls) {
        val existing = calls.entries.firstOrNull { it.value === call }
        if (existing != null) return existing.key
        val id = UUID.randomUUID().toString()
        calls[id] = call
        id
    }

    fun remove(call: Call): String? = synchronized(calls) {
        val entry = calls.entries.firstOrNull { it.value === call } ?: return null
        calls.remove(entry.key)
        entry.key
    }

    fun snapshot(): List<Pair<String, Call>> = synchronized(calls) {
        calls.entries.map { it.key to it.value }
    }

    fun userHangup(id: String) {
        call(id)?.disconnect()
    }

    fun answer(id: String) {
        call(id)?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun reject(id: String) {
        call(id)?.reject(false, null)
    }

    private fun call(id: String): Call? = synchronized(calls) { calls[id] }
}

@Singleton
class InCallControls @Inject constructor() {
    @Volatile var setRoute: ((Int) -> Unit)? = null
    @Volatile var setMuted: ((Boolean) -> Unit)? = null

    fun setSpeaker(on: Boolean) {
        val route = if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
        setRoute?.invoke(route)
    }

    fun setMuted(on: Boolean) {
        setMuted?.invoke(on)
    }
}
