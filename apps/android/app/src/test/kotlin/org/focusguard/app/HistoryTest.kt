package org.focusguard.app

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.history.SessionRecord
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HistoryTest {
    @get:Rule
    val migrations =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            HistoryDatabase::class.java,
        )

    private val context = RuntimeEnvironment.getApplication()

    private fun record(id: String, focusedMs: Long, startedAtMs: Long = 0) =
        SessionRecord(id, 20_000, startedAtMs, 1_500_000, focusedMs)

    private fun database() =
        Room.inMemoryDatabaseBuilder(context, HistoryDatabase::class.java).build()

    @Test
    fun `the same session reported twice is kept once`() = runBlocking {
        val database = database()
        val sessions = database.sessions()
        sessions.insert(record("a", 1_500_000))
        sessions.insert(record("a", 60_000))
        assertEquals(listOf(record("a", 1_500_000)), sessions.observeAll().first())
        database.close()
    }

    @Test
    fun `lists newest first and deletes one or all`() = runBlocking {
        val database = database()
        val sessions = database.sessions()
        sessions.insert(record("old", 1, startedAtMs = 10))
        sessions.insert(record("new", 2, startedAtMs = 20))
        assertEquals(listOf("new", "old"), sessions.observeAll().first().map { it.id })

        sessions.delete("new")
        assertEquals(listOf("old"), sessions.observeAll().first().map { it.id })
        sessions.deleteAll()
        assertEquals(emptyList<SessionRecord>(), sessions.observeAll().first())
        database.close()
    }

    /** A database as the previous version of the app left it, with what the user had done. */
    @Test
    fun `the history of version 1 is kept by the later versions`() = runBlocking {
        // The helper wants the same full path the driver will open.
        val name = context.getDatabasePath("migration-test.db").path
        migrations.createDatabase(name, 1).use {
            it.execSQL(
                "INSERT INTO sessions (id, day, startedAtMs, plannedMs, focusedMs) " +
                    "VALUES ('a', 20000, 0, 1500000, 60000)",
            )
        }
        // Checks the result against the schema the code expects.
        migrations
            .runMigrationsAndValidate(
                name,
                4,
                true,
                HistoryDatabase.FROM_1_TO_2,
                HistoryDatabase.FROM_2_TO_3,
                HistoryDatabase.FROM_3_TO_4,
            )
            .close()
        val database =
            Room.databaseBuilder(context, HistoryDatabase::class.java, name).build()
        assertEquals(listOf(record("a", 60_000)), database.sessions().observeAll().first())
        assertEquals(emptyList<Any>(), database.sosNotes().observeAll().first())
        database.close()
    }

    @Test
    fun `the commitments of version 3 are kept when the app reminders are added`() = runBlocking {
        val name = context.getDatabasePath("migration-3-test.db").path
        migrations.createDatabase(name, 3).use {
            it.execSQL("INSERT INTO commitments (title, createdAtMs) VALUES ('Walk', 1)")
            it.execSQL("INSERT INTO check_ins (commitmentId, day, kept) VALUES (1, 20000, 1)")
        }
        migrations.runMigrationsAndValidate(name, 4, true, HistoryDatabase.FROM_3_TO_4).close()
        val database = Room.databaseBuilder(context, HistoryDatabase::class.java, name).build()
        val commitments = database.commitments()
        assertEquals(listOf("Walk"), commitments.observeAll().first().map { it.title })
        assertEquals(1, commitments.observeCheckIns().first().size)
        assertEquals(emptyList<Any>(), database.usageRules().all())
        database.close()
    }

    @Test
    fun `the notes of version 2 are kept when the commitments are added`() = runBlocking {
        val name = context.getDatabasePath("migration-2-test.db").path
        migrations.createDatabase(name, 2).use {
            it.execSQL(
                "INSERT INTO sessions (id, day, startedAtMs, plannedMs, focusedMs) " +
                    "VALUES ('a', 20000, 0, 1500000, 60000)",
            )
            it.execSQL("INSERT INTO sos_notes (createdAtMs, text) VALUES (5, 'tired')")
        }
        migrations
            .runMigrationsAndValidate(
                name,
                4,
                true,
                HistoryDatabase.FROM_2_TO_3,
                HistoryDatabase.FROM_3_TO_4,
            )
            .close()
        val database = Room.databaseBuilder(context, HistoryDatabase::class.java, name).build()
        assertEquals(listOf(record("a", 60_000)), database.sessions().observeAll().first())
        assertEquals(listOf("tired"), database.sosNotes().observeAll().first().map { it.text })
        assertEquals(emptyList<Any>(), database.commitments().observeAll().first())
        database.close()
    }
}
