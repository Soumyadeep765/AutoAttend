package app.autoattend.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.autoattend.domain.gateway.AttemptStore
import app.autoattend.domain.gateway.ScheduleRepository
import app.autoattend.domain.model.AttemptPhase
import app.autoattend.domain.model.AttemptSnapshot
import app.autoattend.domain.model.ScheduleConfig
import app.autoattend.domain.model.ThemeMode
import app.autoattend.domain.phone.RingDurations
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.autoAttendDataStore by preferencesDataStore(name = "autoattend")

@Singleton
class UserPreferencesDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : ScheduleRepository, AttemptStore {
    override suspend fun getConfig(): ScheduleConfig {
        return context.autoAttendDataStore.data.map { it.toConfig() }.first()
    }

    override suspend fun updateConfig(transform: (ScheduleConfig) -> ScheduleConfig) {
        context.autoAttendDataStore.edit { prefs ->
            prefs.writeConfig(transform(prefs.toConfig()))
        }
    }

    override fun observeConfig(): Flow<ScheduleConfig> {
        return context.autoAttendDataStore.data.map { it.toConfig() }
    }

    override suspend fun getAttempt(): AttemptSnapshot {
        return context.autoAttendDataStore.data.map { it.toAttempt() }.first()
    }

    override suspend fun updateAttempt(transform: (AttemptSnapshot) -> AttemptSnapshot) {
        context.autoAttendDataStore.edit { prefs ->
            prefs.writeAttempt(transform(prefs.toAttempt()))
        }
    }

    override fun observeAttempt(): Flow<AttemptSnapshot> {
        return context.autoAttendDataStore.data.map { it.toAttempt() }
    }

    private fun Preferences.toConfig(): ScheduleConfig {
        val duration = this[Keys.DURATION]?.takeIf { RingDurations.isAllowed(it) } ?: 20
        val hour = (this[Keys.HOUR] ?: 9).coerceIn(0, 23)
        val minute = (this[Keys.MINUTE] ?: 0).coerceIn(0, 59)
        val theme = runCatching { ThemeMode.valueOf(this[Keys.THEME] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
        return ScheduleConfig(
            phoneNumber = this[Keys.PHONE].orEmpty(),
            hour = hour,
            minute = minute,
            durationSec = duration,
            enabled = this[Keys.ENABLED] ?: false,
            nextAlarmAtMillis = this[Keys.NEXT],
            themeMode = theme,
        )
    }

    private fun MutablePreferences.writeConfig(config: ScheduleConfig) {
        this[Keys.PHONE] = config.phoneNumber
        this[Keys.HOUR] = config.hour
        this[Keys.MINUTE] = config.minute
        this[Keys.DURATION] = config.durationSec
        this[Keys.ENABLED] = config.enabled
        this[Keys.THEME] = config.themeMode.name
        val next = config.nextAlarmAtMillis
        if (next == null) remove(Keys.NEXT) else this[Keys.NEXT] = next
    }

    private fun Preferences.toAttempt(): AttemptSnapshot {
        val token = this[Keys.A_TOKEN].orEmpty()
        val phase = runCatching { AttemptPhase.valueOf(this[Keys.A_PHASE] ?: AttemptPhase.NONE.name) }
            .getOrDefault(AttemptPhase.NONE)
        if (token.isBlank() || phase == AttemptPhase.NONE) return AttemptSnapshot()
        return AttemptSnapshot(
            occurrenceKey = this[Keys.A_OCCURRENCE] ?: 0L,
            token = token,
            phoneNumber = this[Keys.A_PHONE].orEmpty(),
            durationSec = this[Keys.A_DURATION]?.takeIf { RingDurations.isAllowed(it) } ?: 20,
            phase = phase,
            startedAtMillis = this[Keys.A_STARTED],
            identifiedAtMillis = this[Keys.A_IDENTIFIED],
            disconnectRequested = this[Keys.A_DISCONNECT] ?: false,
        )
    }

    private fun MutablePreferences.writeAttempt(attempt: AttemptSnapshot) {
        if (attempt.phase == AttemptPhase.NONE || attempt.token.isBlank()) {
            listOf(
                Keys.A_OCCURRENCE,
                Keys.A_TOKEN,
                Keys.A_PHONE,
                Keys.A_DURATION,
                Keys.A_PHASE,
                Keys.A_STARTED,
                Keys.A_IDENTIFIED,
                Keys.A_DISCONNECT,
            ).forEach { remove(it) }
            return
        }
        this[Keys.A_OCCURRENCE] = attempt.occurrenceKey
        this[Keys.A_TOKEN] = attempt.token
        this[Keys.A_PHONE] = attempt.phoneNumber
        this[Keys.A_DURATION] = attempt.durationSec
        this[Keys.A_PHASE] = attempt.phase.name
        this[Keys.A_DISCONNECT] = attempt.disconnectRequested
        val started = attempt.startedAtMillis
        if (started == null) remove(Keys.A_STARTED) else this[Keys.A_STARTED] = started
        val identified = attempt.identifiedAtMillis
        if (identified == null) remove(Keys.A_IDENTIFIED) else this[Keys.A_IDENTIFIED] = identified
    }

    private object Keys {
        val PHONE = stringPreferencesKey("phone")
        val HOUR = intPreferencesKey("hour")
        val MINUTE = intPreferencesKey("minute")
        val DURATION = intPreferencesKey("duration")
        val ENABLED = booleanPreferencesKey("enabled")
        val NEXT = longPreferencesKey("next_alarm")
        val THEME = stringPreferencesKey("theme")
        val A_OCCURRENCE = longPreferencesKey("a_occurrence")
        val A_TOKEN = stringPreferencesKey("a_token")
        val A_PHONE = stringPreferencesKey("a_phone")
        val A_DURATION = intPreferencesKey("a_duration")
        val A_PHASE = stringPreferencesKey("a_phase")
        val A_STARTED = longPreferencesKey("a_started")
        val A_IDENTIFIED = longPreferencesKey("a_identified")
        val A_DISCONNECT = booleanPreferencesKey("a_disconnect")
    }
}
