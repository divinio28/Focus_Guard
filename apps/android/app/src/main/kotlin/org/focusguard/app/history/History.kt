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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

/** What the user chose to write during a pause. It never leaves the device. */
@Entity(tableName = "sos_notes")
data class SosNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMs: Long,
    val text: String,
)

@Dao
interface SosNoteDao {
    @Insert suspend fun insert(note: SosNote)

    @Query("SELECT * FROM sos_notes ORDER BY createdAtMs DESC, id DESC")
    fun observeAll(): Flow<List<SosNote>>

    @Query("DELETE FROM sos_notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM sos_notes")
    suspend fun deleteAll()
}

/** Raise the version with a migration, never by destroying the user's history. */
@Database(
    entities =
        [
            SessionRecord::class,
            SosNote::class,
            CommitmentRecord::class,
            CheckInRecord::class,
            UsageRuleRecord::class,
        ],
    version = 4,
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    abstract fun sosNotes(): SosNoteDao

    abstract fun commitments(): CommitmentDao

    abstract fun usageRules(): UsageRuleDao

    companion object {
        const val NAME = "history.db"

        /** Adds the notes of the SOS pause. The sessions are not touched. */
        val FROM_1_TO_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `sos_notes` " +
                            "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`createdAtMs` INTEGER NOT NULL, `text` TEXT NOT NULL)",
                    )
                }
            }

        /** Adds the commitments and their daily answers. Nothing else is touched. */
        val FROM_2_TO_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `commitments` " +
                            "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`title` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL)",
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `check_ins` " +
                            "(`commitmentId` INTEGER NOT NULL, `day` INTEGER NOT NULL, " +
                            "`kept` INTEGER NOT NULL, PRIMARY KEY(`commitmentId`, `day`))",
                    )
                }
            }

        /** Adds the reminders about apps. Nothing else is touched. */
        val FROM_3_TO_4 =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `usage_rules` " +
                            "(`packageName` TEXT NOT NULL, `limitMinutes` INTEGER NOT NULL, " +
                            "`fromMinute` INTEGER, `toMinute` INTEGER, " +
                            "`remindedDay` INTEGER NOT NULL, PRIMARY KEY(`packageName`))",
                    )
                }
            }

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
                            .addMigrations(FROM_1_TO_2, FROM_2_TO_3, FROM_3_TO_4)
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
