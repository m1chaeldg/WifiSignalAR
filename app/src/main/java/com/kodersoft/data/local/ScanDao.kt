package com.kodersoft.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {

    @Query("SELECT * FROM scan_sessions ORDER BY createdAtEpochMs DESC")
    fun observeAllSessions(): Flow<List<ScanSessionEntity>>

    @Transaction
    @Query("SELECT * FROM scan_sessions WHERE id = :sessionId")
    fun observeSessionWithPoints(sessionId: Long): Flow<ScanSessionWithPoints?>

    @Transaction
    @Query("SELECT * FROM scan_sessions WHERE id = :sessionId")
    suspend fun getSessionWithPointsOnce(sessionId: Long): ScanSessionWithPoints?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ScanSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<SignalPointEntity>)

    @Transaction
    suspend fun saveSessionWithPoints(
        session: ScanSessionEntity,
        points: List<SignalPointEntity>
    ): Long {
        val newSessionId = insertSession(session)
        val linkedPoints = points.map { it.copy(sessionId = newSessionId) }
        insertPoints(linkedPoints)
        return newSessionId
    }

    @Query("DELETE FROM scan_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: Long)
}
