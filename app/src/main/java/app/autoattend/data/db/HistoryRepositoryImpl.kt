package app.autoattend.data.db

import android.database.sqlite.SQLiteConstraintException
import app.autoattend.domain.gateway.CallHistoryRepository
import app.autoattend.domain.model.CallRecord
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class HistoryRepositoryImpl @Inject constructor(
    private val dao: CallHistoryDao,
) : CallHistoryRepository {
    override fun observeHistory(): Flow<List<CallRecord>> {
        return dao.observeAll().map { rows -> rows.map { it.toRecord() } }
    }

    override suspend fun insertIfAbsent(record: CallRecord) {
        if (dao.findByToken(record.token) != null) return
        try {
            dao.insert(record.toEntity().copy(id = 0))
        } catch (error: SQLiteConstraintException) {
            // Another writer stored this token first.
        }
    }

    override suspend fun findByToken(token: String): CallRecord? = dao.findByToken(token)?.toRecord()

    override suspend fun hasOccurrence(occurrenceKey: Long): Boolean = dao.countForOccurrence(occurrenceKey) > 0

    override suspend fun clear() {
        dao.clear()
    }
}
