package org.focusguard.app

import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.Process
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.runBlocking
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.history.UsageRuleRecord
import org.focusguard.app.usage.UsageStore
import org.focusguard.app.usage.remindIfDue
import org.focusguard.app.usage.syncUsageWatch
import org.focusguard.app.usage.untouchablePackages
import org.focusguard.engine.Usage
import org.focusguard.engine.UsageChange
import org.focusguard.engine.UsageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class UsageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Before fun skipFirstLaunch() = pastFirstLaunch()

    private fun grant(allowed: Boolean) =
        shadowOf(context.getSystemService(AppOpsManager::class.java))
            .setMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
                if (allowed) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED,
            )

    private fun opened(packageName: String, at: Long) =
        shadowOf(context.getSystemService(UsageStatsManager::class.java))
            .addEvent(packageName, at, UsageEvents.Event.MOVE_TO_FOREGROUND)

    private fun reminders() =
        shadowOf(context.getSystemService(NotificationManager::class.java)).size()

    @Test
    fun `the core adds up the time and knows what is at the front`() {
        val today =
            Usage.today(
                listOf(
                    UsageChange("a", "main", 100, UsageKind.OPENED),
                    UsageChange("", "", 400, UsageKind.SCREEN_OFF),
                    UsageChange("b", "main", 500, UsageKind.OPENED),
                ),
                fromMs = 0,
                nowMs = 700,
            )
        assertEquals("b", today.front)
        assertEquals(mapOf("a" to 300L, "b" to 200L), today.totals)
        assertNull(Usage.today(emptyList(), 0, 1).front)
        assertTrue(Usage.reminderDue(60_000, 22 * 60, 6 * 60, 23 * 60, 60_000))
        assertEquals(false, Usage.reminderDue(60_000, 22 * 60, 6 * 60, 12 * 60, 60_000))
    }

    @Test
    fun `a reminder is given once a day for the app at the front`() = runBlocking {
        grant(true)
        val dao = HistoryDatabase.get(context).usageRules()
        dao.put(UsageRuleRecord("com.example.video", 0, null, null, -1))
        opened("com.example.video", System.currentTimeMillis() - 60_000)
        remindIfDue(context)
        assertEquals(1, reminders())
        context.getSystemService(NotificationManager::class.java).cancelAll()
        remindIfDue(context)
        assertEquals(0, reminders())
    }

    @Test
    fun `no reminder before the time chosen`() = runBlocking {
        grant(true)
        HistoryDatabase.get(context)
            .usageRules()
            .put(UsageRuleRecord("com.example.video", 60, null, null, -1))
        opened("com.example.video", System.currentTimeMillis() - 60_000)
        remindIfDue(context)
        assertEquals(0, reminders())
    }

    @Test
    fun `the watch runs only while the reminders are on and usage access is granted`() {
        val started = shadowOf(context)
        grant(false)
        UsageStore(context).enabled = true
        syncUsageWatch(context)
        assertNull(started.nextStartedService)
        grant(true)
        syncUsageWatch(context)
        assertEquals(
            "org.focusguard.app.usage.UsageWatchService",
            started.nextStartedService?.component?.className,
        )
        UsageStore(context).enabled = false
        syncUsageWatch(context)
        assertNull(started.nextStartedService)
    }

    @Test
    fun `the phone, settings and FOCUS GUARD are never touched`() {
        val untouchable = untouchablePackages(context)
        listOf(context.packageName, "com.android.phone", "com.android.settings").forEach {
            assertTrue(it, it in untouchable)
        }
    }

    @Test
    fun `usage access is explained before it is asked`() {
        grant(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Open app reminders").performScrollTo().performClick()
            compose.onNodeWithText("Grant usage access").assertDoesNotExist()
            compose.onNodeWithText("Reminders on").performScrollTo().performClick()
            compose.onNodeWithText("Not now").performClick()
            compose.onNodeWithText("Grant usage access").performScrollTo().assertIsDisplayed()
        }
    }
}
