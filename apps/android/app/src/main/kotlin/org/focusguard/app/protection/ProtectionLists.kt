package org.focusguard.app.protection

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.focusguard.engine.SiteFilter

/** Lists larger than this are refused: the shipped one is 2 MB of text. */
private const val MAX_IMPORT_BYTES = 30 * 1024 * 1024

private const val ADULT_ASSET = "adult-domains.bin"

/** The large lists: the adult one shipped with the app, and one the user imported. */
class ProtectionLists(private val context: Context) {
    private val personal = File(context.filesDir, "personal-list.bin")

    /** The lists to filter with, in compact form. */
    fun enabled(): List<ByteArray> =
        listOfNotNull(
            if (ProtectionStore(context).adultList) adult() else null,
            if (personal.exists()) personal.readBytes() else null,
        )

    fun adult(): ByteArray = context.assets.open(ADULT_ASSET).use { it.readBytes() }

    /** How many domains the imported list holds, 0 without one. */
    fun personalEntries(): Int =
        if (personal.exists()) SiteFilter.entries(personal.readBytes()) ?: 0 else 0

    /**
     * Replaces the imported list with the domains of a text or hosts file. Returns how many it
     * holds, or null, leaving the previous list, if the file names none or is too large.
     * Only the compact form is kept.
     */
    fun import(source: InputStream): Int? {
        val text = source.readAtMost(MAX_IMPORT_BYTES) ?: return null
        val list = SiteFilter.compile(text)
        if (list.entries == 0) return null
        val written = File(context.filesDir, "personal-list.new")
        written.writeBytes(list.bytes)
        if (!written.renameTo(personal)) throw IOException("cannot store the list")
        return list.entries
    }

    fun removePersonal() {
        personal.delete()
    }

    private fun InputStream.readAtMost(limit: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
    }
}
