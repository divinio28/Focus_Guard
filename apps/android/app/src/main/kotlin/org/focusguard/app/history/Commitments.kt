package org.focusguard.app.history

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Something the user wants to do every day, in their own words. */
@Entity(tableName = "commitments")
data class CommitmentRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAtMs: Long,
)

/** How one local day went for one commitment. No row means no answer. */
@Entity(tableName = "check_ins", primaryKeys = ["commitmentId", "day"])
data class CheckInRecord(val commitmentId: Long, val day: Int, val kept: Boolean)

@Dao
interface CommitmentDao {
    @Insert suspend fun insert(commitment: CommitmentRecord): Long

    @Query("SELECT * FROM commitments ORDER BY createdAtMs, id")
    fun observeAll(): Flow<List<CommitmentRecord>>

    @Query("SELECT * FROM check_ins")
    fun observeCheckIns(): Flow<List<CheckInRecord>>

    @Query("UPDATE commitments SET title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String)

    /** Answering the same day again replaces the earlier answer. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun answer(checkIn: CheckInRecord)

    @Query("DELETE FROM check_ins WHERE commitmentId = :id AND day = :day")
    suspend fun clearAnswer(id: Long, day: Int)

    @Query("DELETE FROM commitments WHERE id = :id")
    suspend fun deleteCommitment(id: Long)

    @Query("DELETE FROM check_ins WHERE commitmentId = :id")
    suspend fun deleteAnswers(id: Long)

    @Transaction
    suspend fun remove(id: Long) {
        deleteAnswers(id)
        deleteCommitment(id)
    }

    @Query(
        "SELECT COUNT(*) FROM commitments WHERE id NOT IN " +
            "(SELECT commitmentId FROM check_ins WHERE day = :day)",
    )
    suspend fun unanswered(day: Int): Int
}
