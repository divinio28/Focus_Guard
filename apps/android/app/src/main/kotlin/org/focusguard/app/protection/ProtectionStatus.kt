package org.focusguard.app.protection

import android.content.Context
import android.net.VpnService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.focusguard.engine.Observed
import org.focusguard.engine.ProtectionState

/** What the service last saw. Nothing about the sites asked. */
data class Snapshot(
    /** The VPN is being set up, or set up again after a failure. */
    val starting: Boolean = false,
    val tunnelUp: Boolean = false,
    /** Null until a check ends. */
    val witnessBlocked: Boolean? = null,
    val strictPrivateDns: Boolean = false,
    val lockdown: Boolean = false,
    /** Null when Android does not tell. */
    val alwaysOn: Boolean? = null,
    val online: Boolean = true,
    val dnsServers: Int = 0,
    val ipv6: Boolean = false,
    /** Changes at every report, so that screens read the stored choices again. */
    val revision: Long = 0,
)

/** Shared by the service and the screens, which live in the same process. */
object ProtectionStatus {
    val observed = MutableStateFlow(Snapshot())

    fun report(change: (Snapshot) -> Snapshot) =
        observed.update { change(it).copy(revision = it.revision + 1) }
}

/** What to tell the user now. The Rust core decides from what was seen. */
fun protectionState(context: Context, seen: Snapshot): ProtectionState {
    val store = ProtectionStore(context)
    val wanted = store.wanted
    return Observed(
        wanted = wanted,
        revoked = store.revoked,
        consent = !wanted || VpnService.prepare(context) == null,
        strictPrivateDns = seen.strictPrivateDns,
        // While it is being set up, it is neither working nor stopped.
        tunnelUp = seen.tunnelUp || seen.starting,
        lockdown = seen.lockdown,
        witnessBlocked = seen.witnessBlocked.takeIf { seen.tunnelUp },
    )
        .state()
}
