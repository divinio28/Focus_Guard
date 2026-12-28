package org.focusguard.app.language

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    private fun resolve(choice: AppLanguage, vararg system: String): String =
        resolveLocale(choice, system.map(Locale::forLanguageTag)).toLanguageTag()

    @Test
    fun `follows a supported system language and keeps its region`() {
        assertEquals("fr-MG", resolve(AppLanguage.SYSTEM, "fr-MG"))
        assertEquals("en-GB", resolve(AppLanguage.SYSTEM, "en-GB"))
    }

    @Test
    fun `uses French when no system language is supported`() {
        assertEquals("fr", resolve(AppLanguage.SYSTEM, "de-DE", "mg-MG"))
        assertEquals("fr", resolve(AppLanguage.SYSTEM))
    }

    @Test
    fun `respects the order of system languages`() {
        assertEquals("en-US", resolve(AppLanguage.SYSTEM, "mg-MG", "en-US", "fr-FR"))
    }

    @Test
    fun `an explicit choice wins over the system`() {
        assertEquals("fr", resolve(AppLanguage.FRENCH, "en-US"))
        assertEquals("en", resolve(AppLanguage.ENGLISH, "fr-FR"))
        assertEquals("fr-MG", resolve(AppLanguage.FRENCH, "en-US", "fr-MG"))
    }

    @Test
    fun `unknown stored values mean the system language`() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey("xx"))
        AppLanguage.entries.forEach { assertEquals(it, AppLanguage.fromKey(it.key)) }
    }
}
