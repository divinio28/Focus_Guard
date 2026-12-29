package org.focusguard.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.focusguard.app.focus.AndroidSessionAlarm
import org.focusguard.app.focus.PreferencesSessionStorage
import org.focusguard.app.focus.StoredSession
import org.focusguard.app.focus.androidDevice
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.notifications.SessionEndReceiver
import org.focusguard.engine.RustFocusSessionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionEndTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

    @Test
    fun `with the app closed, the alarm writes the history and notifies`() {
        val engine = RustFocusSessionEngine()
        val storage = PreferencesSessionStorage(context)
        val start = SystemClock.elapsedRealtime()
        val boot = androidDevice(context).bootCount()
        storage.session =
            StoredSession("a", engine.encode(engine.start(60_000, start)), 20_000, 5, boot, start)
        ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(1))

        SessionEndReceiver()
            .onReceive(context, Intent().putExtra(AndroidSessionAlarm.EXTRA_ID, "a"))

        val sessions = HistoryDatabase.get(context).sessions()
        val deadline = System.currentTimeMillis() + 5_000
        while (storage.session?.recorded != true && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(true, storage.session?.recorded)
        assertEquals(
            listOf(60_000L),
            runBlocking { sessions.observeAll().first() }.map { it.focusedMs },
        )
        assertEquals(1, notifications.allNotifications.size)
    }

    @Test
    @Config(qualifiers = "en")
    fun `an exact alarm is set, and cancelled`() {
        val alarm = AndroidSessionAlarm(context)
        alarm.schedule("a", 123_000)
        assertEquals(123_000L, alarms.scheduledAlarms.single().triggerAtMs)
        alarm.cancel()
        assertEquals(0, alarms.scheduledAlarms.size)
    }

    @Test
    @Config(sdk = [31], qualifiers = "en")
    fun `refused exact alarms give an approximate one, and the screen says so`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        AndroidSessionAlarm(context).schedule("a", 123_000)

        val scheduled = alarms.scheduledAlarms.single()
        assertEquals(123_000L, scheduled.triggerAtMs)
        assertTrue(scheduled.isAllowWhileIdle)
        assertNotEquals("the alarm is exact", 0L, scheduled.windowLengthMs)

        pastFirstLaunch()
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Focus").performClick()
            compose
                .onNodeWithText(context.getString(R.string.notification_late))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }
}
