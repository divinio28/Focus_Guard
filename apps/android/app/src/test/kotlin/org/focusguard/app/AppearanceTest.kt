package org.focusguard.app

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.contentColorFor
import org.focusguard.app.ui.theme.colors
import org.focusguard.app.ui.theme.palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppearanceTest {
    @Test
    fun `every colour of the theme is one of the palette`() {
        // A colour is a long inside; each role of the scheme has a getter returning one.
        val roles =
            ColorScheme::class.java.declaredMethods.filter {
                it.name.startsWith("get") &&
                    it.parameterCount == 0 &&
                    it.returnType == Long::class.javaPrimitiveType
            }
        assertTrue("found only ${roles.size} roles", roles.size >= 36)
        val allowed = palette.map { it.value.toLong() }.toSet()
        val strays =
            roles
                .filter { it.invoke(colors) as Long !in allowed }
                .map { it.name.removePrefix("get").substringBefore('-') }
        assertEquals(emptyList<String>(), strays.sorted())
    }

    @Test
    fun `text on every surface is the ordinary one`() {
        // Material finds the text colour from the background's: two roles sharing a background
        // would give the cards the text of the other.
        with(colors) {
            listOf(
                background,
                surface,
                surfaceContainerLowest,
                surfaceContainerLow,
                surfaceContainer,
                surfaceContainerHigh,
                surfaceContainerHighest,
            )
                .forEach { assertEquals(onSurface, contentColorFor(it)) }
        }
    }

    @Test
    @Config(qualifiers = "fr")
    fun `large numbers are grouped in French`() {
        assertGrouped("76\u202F855", "76\u00A0855")
    }

    @Test
    @Config(qualifiers = "en")
    fun `large numbers are grouped in English`() {
        assertGrouped("76,855")
    }

    private fun assertGrouped(vararg expected: String) {
        val context = RuntimeEnvironment.getApplication()
        listOf(R.string.protection_adult_body, R.string.protection_import_count).forEach { id ->
            val text = context.getString(id, 76855)
            assertTrue(text, expected.any { it in text })
        }
    }
}
