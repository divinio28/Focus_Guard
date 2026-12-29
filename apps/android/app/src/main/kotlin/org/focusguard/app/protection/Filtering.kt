package org.focusguard.app.protection

/** The user's site rules, with the large lists in use. */
class Rules(val blocked: Set<String>, val allowed: Set<String>, val lists: List<ByteArray>)

/** What runs over the VPN: the filter for lookups alone, or the relay of all traffic. */
interface Filtering {
    /** Whether all traffic goes through, so that apps can be cut. */
    val relaysApps: Boolean

    fun setRules(blocked: Set<String>, allowed: Set<String>, lists: List<ByteArray>)

    /** The user ids whose connections are refused. Ignored without the relay. */
    fun setCut(uids: Set<Int>) = Unit

    fun sawWitness(name: String): Boolean

    /** For a bug report: what it is doing, with counts. No site and no app. */
    fun progress(): String = ""

    fun close()
}
