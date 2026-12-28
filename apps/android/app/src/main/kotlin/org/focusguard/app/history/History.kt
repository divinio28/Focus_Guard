package org.focusguard.app.history

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** A finished session, completed or ended early. */
@Entity(tableName = "sessions")
data class SessionRecord(
    @PrimaryKey val id: String,
    /** Local day the session started on, as days since 1970-01-01. */
    val day: Int,
    val startedAtMs: Long,
    val plannedMs: Long,
    val focusedMs: Long,
)

@Dao
interface SessionDao {
    /** The same session can be reported twice; the first one stays. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: SessionRecord)

    @Query("SELECT * FROM sessions ORDER BY startedAtMs DESC")
    fun observeAll(): Flow<List<SessionRecord>>

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM sessions")
    suspend fun deleteAll()
}

/** Raise the version with a migration, never by destroying the user's history. */
@Database(entities = [SessionRecord::class], version = 1)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    companion object {
        const val NAME = "history.db"

        /** Writes outlive the screen that asked for them. */
        val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile private var instance: HistoryDatabase? = null

        fun get(context: Context): HistoryDatabase =
            instance
                ?: synchronized(this) {
                    instance
                        ?: Room.databaseBuilder(
                                context.applicationContext,
                                HistoryDatabase::class.java,
                                NAME,
                            )
                            .build()
                            .also { instance = it }
                }
    }
}

/** Where the session logic puts what is finished. */
fun interface SessionRecorder {
    fun record(record: SessionRecord)
}

fun databaseRecorder(context: Context): SessionRecorder {
    val sessions = HistoryDatabase.get(context).sessions()
    return SessionRecorder { HistoryDatabase.writes.launch { sessions.insert(it) } }
}
