package org.focusguard.app.protection

import android.content.Context
import java.net.IDN
import org.focusguard.engine.SiteFilter

/** The user's site lists, and whether they want the filter on. Kept on this device only. */
class ProtectionStore(context: Context) {
    private val preferences = context.getSharedPreferences("protection", Context.MODE_PRIVATE)

    /** Set when the user turns protection on, cleared when they turn it off. */
    var wanted: Boolean
        get() = preferences.getBoolean(WANTED, false)
        set(value) = preferences.edit().putBoolean(WANTED, value).apply()

    /** Another VPN, or the user in Android's settings, took ours away. */
    var revoked: Boolean
        get() = preferences.getBoolean(REVOKED, false)
        set(value) = preferences.edit().putBoolean(REVOKED, value).apply()

    /** The problem already notified, so that it is said once. */
    var alerted: String?
        get() = preferences.getString(ALERTED, null)
        set(value) = preferences.edit().putString(ALERTED, value).apply()

    /** Whether to refuse the sites of the adult list shipped with the app. Off by default. */
    var adultList: Boolean
        get() = preferences.getBoolean(ADULT_LIST, false)
        set(value) = preferences.edit().putBoolean(ADULT_LIST, value).apply()

    val blocked: Set<String>
        get() = read(BLOCKED)

    val allowed: Set<String>
        get() = read(ALLOWED)

    /** False when the text does not name a site. */
    fun block(input: String): Boolean = add(BLOCKED, input)

    /** False when the text does not name a site. */
    fun allow(input: String): Boolean = add(ALLOWED, input)

    fun unblock(domain: String) = write(BLOCKED, blocked - domain)

    fun disallow(domain: String) = write(ALLOWED, allowed - domain)

    private fun add(key: String, input: String): Boolean {
        val domain = domainFrom(input) ?: return false
        write(key, read(key) + domain)
        return true
    }

    // A copy: the set the preferences return must not be modified.
    private fun read(key: String): Set<String> =
        preferences.getStringSet(key, emptySet()).orEmpty().toSet()

    private fun write(key: String, values: Set<String>) {
        preferences.edit().putStringSet(key, values).apply()
    }

    private companion object {
        const val WANTED = "wanted"
        const val REVOKED = "revoked"
        const val ALERTED = "alerted"
        const val ADULT_LIST = "adult_list"
        const val BLOCKED = "blocked"
        const val ALLOWED = "allowed"
    }
}

/** Accented names are written in Punycode, as they travel in DNS. */
internal fun domainFrom(input: String): String? {
    val address = input.trim().substringAfter("://")
    val host = address.takeWhile { it != '/' && it != '?' && it != '#' }
    val ascii =
        try {
            IDN.toASCII(host)
        } catch (error: IllegalArgumentException) {
            return null
        }
    return SiteFilter.domainFrom(ascii)
}
