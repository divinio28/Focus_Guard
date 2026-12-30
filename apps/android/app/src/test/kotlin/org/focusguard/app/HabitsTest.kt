package org.focusguard.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.focusguard.app.history.CheckInRecord
import org.focusguard.app.history.CommitmentRecord
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.notifications.HabitReminderReceiver
import org.focusguard.app.notifications.ReminderStore
import org.focusguard.app.notifications.nextReminder
import org.focusguard.app.notifications.scheduleHabitReminder
import org.focusguard.engine.DayAnswer
import org.focusguard.engine.HabitProgress
import org.focusguard.engine.Habits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class HabitsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Before fun skipFirstLaunch() = pastFirstLaunch()

    private fun launch(block: () -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use { block() }

    private fun await(text: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun gone(text: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }

    private fun open() {
        compose.onNodeWithText("Open my commitments").performScrollTo().performClick()
    }

    @Test
    fun `a commitment is added, answered, changed and removed`() = launch {
        open()
        compose.onNodeWithText("A new commitment").performScrollTo().performTextInput(" Walk ")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        await("Walk")

        compose.onNodeWithText("Kept").performScrollTo().performClick()
        await("Last 7 days: 1 kept out of 1 noted")
        compose.onNodeWithText("Kept").assertIsSelected()
        compose.onNodeWithText("Hard moment").performClick()
        await("Last 7 days: 0 kept out of 1 noted")
        compose.onNodeWithText("Kept").assertIsNotSelected()
        // Tapped again, the answer is taken back: the day is unknown, not failed.
        compose.onNodeWithText("Hard moment").performClick()
        await("Last 7 days: nothing noted yet")

        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Walk")).performTextReplacement("Read")
        compose.onNodeWithText("Save").performClick()
        await("Read")

        compose.onNodeWithText("Remove").performScrollTo().performClick()
        compose.onAllNodesWithText("Remove")[2].performClick()
        gone("Read")
    }

    @Test
    fun `progress counts only the days with an answer`() {
        val answers = listOf(DayAnswer(100, true), DayAnswer(94, false), DayAnswer(80, true))
        assertEquals(HabitProgress(1, 2), Habits.progress(answers, 100, 7))
        assertEquals(HabitProgress(2, 3), Habits.progress(answers, 100, 30))
        assertEquals("Walk", Habits.title("  Walk "))
        assertNull(Habits.title("   "))
    }

    @Test
    fun `the reminder is the next time the clock shows it`() {
        val zone = ZoneId.of("Europe/Paris")
        val evening = ZonedDateTime.of(2026, 3, 28, 20, 0, 0, 0, zone)
        assertEquals(evening, nextReminder(evening.minusMinutes(1), 20 * 60))
        // The night the clocks change still gives 20:00.
        assertEquals(20, nextReminder(evening, 20 * 60).hour)
        assertEquals(29, nextReminder(evening, 20 * 60).dayOfMonth)
    }

    @Test
    fun `the reminder is set only while it is on`() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        scheduleHabitReminder(context)
        assertEquals(0, alarms.scheduledAlarms.size)
        ReminderStore(context).enabled = true
        scheduleHabitReminder(context)
        assertEquals(1, alarms.scheduledAlarms.size)
        ReminderStore(context).enabled = false
        scheduleHabitReminder(context)
        assertEquals(0, alarms.scheduledAlarms.size)
    }

    @Test
    fun `the reminder speaks only when the day is not noted`() {
        val dao = HistoryDatabase.get(context).commitments()
        val id = runBlocking { dao.insert(CommitmentRecord(title = "Walk", createdAtMs = 0)) }
        ReminderStore(context).enabled = true
        val notifications =
            shadowOf(context.getSystemService(NotificationManager::class.java))

        fun ring() {
            HabitReminderReceiver().onReceive(context, Intent())
            // The receiver reads the database off the main thread.
            Thread.sleep(500)
        }

        ring()
        assertEquals(1, notifications.size())
        context.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking {
            dao.answer(CheckInRecord(id, LocalDate.now().toEpochDay().toInt(), false))
            assertEquals(1, dao.observeCheckIns().first().size)
        }
        ring()
        assertEquals(0, notifications.size())
    }

    @Test
    @Config(qualifiers = "fr-w640dp-h336dp-land")
    fun `the commitments can be opened and left in landscape with the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        launch {
            compose.onNodeWithText("Ouvrir mes engagements").performScrollTo().performClick()
            compose.onNodeWithText("Retour à l'accueil").assertIsDisplayed()
        }
    }
}
