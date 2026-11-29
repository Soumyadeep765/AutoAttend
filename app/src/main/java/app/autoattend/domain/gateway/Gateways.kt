package app.autoattend.domain.gateway

import app.autoattend.domain.model.AttemptSnapshot
import app.autoattend.domain.model.CallRecord
import app.autoattend.domain.model.LineSnapshot
import app.autoattend.domain.model.PermissionSnapshot
import app.autoattend.domain.model.ScheduleConfig
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ScheduleRepository {
    suspend fun getConfig(): ScheduleConfig
    suspend fun updateConfig(transform: (ScheduleConfig) -> ScheduleConfig)
    fun observeConfig(): Flow<ScheduleConfig>
}

interface AttemptStore {
    suspend fun getAttempt(): AttemptSnapshot
    suspend fun updateAttempt(transform: (AttemptSnapshot) -> AttemptSnapshot)
    fun observeAttempt(): Flow<AttemptSnapshot>
}

interface CallHistoryRepository {
    fun observeHistory(): Flow<List<CallRecord>>
    suspend fun insertIfAbsent(record: CallRecord)
    suspend fun findByToken(token: String): CallRecord?
    suspend fun hasOccurrence(occurrenceKey: Long): Boolean
    suspend fun clear()
}

interface AlarmScheduler {
    fun scheduleCall(triggerAtMillis: Long, occurrenceKey: Long): Boolean
    fun cancelCall()
    fun scheduleWatchdog(triggerAtMillis: Long, token: String): Boolean
    fun cancelWatchdog()
}

interface PermissionGateway {
    fun snapshot(): PermissionSnapshot
}

interface EmergencyDirectory {
    fun isEmergency(rawNumber: String): Boolean
}

interface DeviceLineStatus {
    fun snapshot(): LineSnapshot
}

interface CallPlacer {
    fun placeAttendanceCall(number: String, token: String)
    fun placeManualCall(number: String)
}

class CallPlaceException(message: String) : Exception(message)

fun interface AppClock {
    fun now(): Long
}

fun interface ZoneProvider {
    fun zone(): ZoneId
}

fun interface TokenFactory {
    fun newToken(): String
}

/**
 * Serializes schedule, place, and hang-up bookkeeping.
 * Not re-entrant. Callers must release it before invoking Telecom, which can call back inline.
 */
class AutomationLock {
    private val mutex = Mutex()

    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }
}
