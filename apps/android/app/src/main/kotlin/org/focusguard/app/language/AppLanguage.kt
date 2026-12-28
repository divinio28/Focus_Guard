package org.focusguard.app.language

import java.util.Locale

/** The user's choice of language. [key] is what gets stored. */
enum class AppLanguage(val key: String) {
    SYSTEM("system"),
    FRENCH("fr"),
    ENGLISH("en"),
    ;

    companion object {
        fun fromKey(key: String?): AppLanguage = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

private val supportedLanguages = listOf("fr", "en")

/** Android would fall back to `res/values`, which is English. The project wants French. */
private const val FALLBACK_LANGUAGE = "fr"

/**
 * Picks the locale of the whole app.
 *
 * [systemLocales] is in the user's order of preference. A matching system locale
 * is returned as is, so its regional date and number formats are kept.
 */
fun resolveLocale(choice: AppLanguage, systemLocales: List<Locale>): Locale =
    when (choice) {
        AppLanguage.SYSTEM ->
            systemLocales.firstOrNull { it.language in supportedLanguages }
                ?: Locale.forLanguageTag(FALLBACK_LANGUAGE)
        else ->
            systemLocales.firstOrNull { it.language == choice.key }
                ?: Locale.forLanguageTag(choice.key)
    }
