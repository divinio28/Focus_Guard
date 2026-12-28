package org.focusguard.app

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lays the real screens out on small screens, with real text measurement. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LayoutTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** The one-time question about notifications would cover the screen. */
    @Before
    fun alreadyAsked() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("notifications", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("asked", true)
            .apply()
    }

    private fun launch(block: () -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use { block() }

    @Test
    @Config(qualifiers = "en-w360dp-h616dp")
    fun `navigation labels are whole with the largest text, in English`() =
        assertWholeLabels("Home", "Protection", "Focus", "Progress", "Settings")

    @Test
    @Config(qualifiers = "fr-w360dp-h616dp")
    fun `navigation labels are whole with the largest text, in French`() =
        assertWholeLabels("Accueil", "Protection", "Focus", "Progrès", "Réglages")

    @Test
    @Config(qualifiers = "fr-w320dp-h544dp")
    fun `navigation labels are whole on a narrow screen`() =
        assertWholeLabels("Accueil", "Protection", "Focus", "Progrès", "Réglages")

    @Test
    @Config(qualifiers = "en-w640dp-h336dp-land")
    fun `a running session fits a landscape screen`() = assertSessionFits()

    @Test
    @Config(qualifiers = "fr-w640dp-h336dp-land")
    fun `a running session fits a landscape screen in French`() =
        assertSessionFits("Focus", "Commencer", "25 minutes restantes", "Mettre en pause", "Terminer la session")

    @Test
    @Config(qualifiers = "en-w360dp-h616dp")
    fun `a running session fits a small portrait screen`() = assertSessionFits()

    private fun assertWholeLabels(vararg labels: String) {
        RuntimeEnvironment.setFontScale(2f)
        launch {
            for (label in labels) {
                val layouts = mutableListOf<TextLayoutResult>()
                compose
                    .onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
                assertFalse(
                    "$label is cut",
                    layout.isLineEllipsized(0) || needed > layout.layoutInput.constraints.maxWidth,
                )
            }
        }
    }

    private fun assertSessionFits(
        tab: String = "Focus",
        start: String = "Start",
        timeLeft: String = "25 minutes left",
        pause: String = "Pause",
        end: String = "End session",
    ) = launch {
        compose.onNodeWithText(tab).performClick()
        compose.onNodeWithText(start).performScrollTo().performClick()

        compose.onNode(hasContentDescription(timeLeft)).assertWhollyVisible("the countdown")
        compose.onNodeWithText(pause).assertWhollyVisible(pause)
        compose.onNodeWithText(end).assertWhollyVisible(end)
    }

    /** Displayed is not enough: a node cut in half is displayed too. */
    private fun SemanticsNodeInteraction.assertWhollyVisible(name: String) {
        val node = fetchSemanticsNode()
        assertEquals("$name is cut", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
    }
}
