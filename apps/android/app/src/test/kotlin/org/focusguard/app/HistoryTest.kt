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

    /**
     * There is only version 1 so far. This checks that the committed schema is the one the
     * code opens, which every later migration will start from.
     */
    @Test
    fun `a version 1 database keeps its rows when opened`() = runBlocking {
        // The helper wants the same full path the driver will open.
        val name = context.getDatabasePath("migration-test.db").path
        migrations.createDatabase(name, 1).use {
            it.execSQL(
                "INSERT INTO sessions (id, day, startedAtMs, plannedMs, focusedMs) " +
                    "VALUES ('a', 20000, 0, 1500000, 60000)",
            )
        }
        val database = Room.databaseBuilder(context, HistoryDatabase::class.java, name).build()
        assertEquals(listOf(record("a", 60_000)), database.sessions().observeAll().first())
        database.close()
    }
}
