package app.autoattend.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import app.autoattend.domain.model.CallOutcome
import app.autoattend.domain.model.CallRecord
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "call_history",
    indices = [Index(value = ["token"], unique = true)],
)
data class CallHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val occurrenceKey: Long,
    val token: String,
    val phoneNumber: String,
    val scheduledAtMillis: Long,
    val startedAtMillis: Long?,
    val endedAtMillis: Long?,
    val requestedDurationSec: Int,
    val actualDurationSec: Int?,
    val outcome: String,
    val disconnectRequested: Boolean,
    val disconnectConfirmed: Boolean,
    val failureDetail: String?,
    val createdAtMillis: Long,
)

@Dao
interface CallHistoryDao {
    @Query("SELECT * FROM call_history ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<CallHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CallHistoryEntity)

    @Query("SELECT * FROM call_history WHERE token = :token LIMIT 1")
    suspend fun findByToken(token: String): CallHistoryEntity?

    @Query("SELECT COUNT(*) FROM call_history WHERE occurrenceKey = :occurrenceKey")
    suspend fun countForOccurrence(occurrenceKey: Long): Int

    @Query("DELETE FROM call_history")
    suspend fun clear()
}

@Database(entities = [CallHistoryEntity::class], version = 1, exportSchema = false)
abstract class AutoAttendDatabase : RoomDatabase() {
    abstract fun callHistoryDao(): CallHistoryDao
}

fun CallHistoryEntity.toRecord(): CallRecord = CallRecord(
    id = id,
    occurrenceKey = occurrenceKey,
    token = token,
    phoneNumber = phoneNumber,
    scheduledAtMillis = scheduledAtMillis,
    startedAtMillis = startedAtMillis,
    endedAtMillis = endedAtMillis,
    requestedDurationSec = requestedDurationSec,
    actualDurationSec = actualDurationSec,
    outcome = runCatching { CallOutcome.valueOf(outcome) }.getOrDefault(CallOutcome.FAILED_UNKNOWN),
    disconnectRequested = disconnectRequested,
    disconnectConfirmed = disconnectConfirmed,
    failureDetail = failureDetail,
    createdAtMillis = createdAtMillis,
)

fun CallRecord.toEntity(): CallHistoryEntity = CallHistoryEntity(
    id = id,
    occurrenceKey = occurrenceKey,
    token = token,
    phoneNumber = phoneNumber,
    scheduledAtMillis = scheduledAtMillis,
    startedAtMillis = startedAtMillis,
    endedAtMillis = endedAtMillis,
    requestedDurationSec = requestedDurationSec,
    actualDurationSec = actualDurationSec,
    outcome = outcome.name,
    disconnectRequested = disconnectRequested,
    disconnectConfirmed = disconnectConfirmed,
    failureDetail = failureDetail,
    createdAtMillis = createdAtMillis,
)
