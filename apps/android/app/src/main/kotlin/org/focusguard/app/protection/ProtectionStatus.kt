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
    /** Lookups get no answer because the network is too weak. Protection stays. */
    val waitingForNetwork: Boolean = false,
    /** All traffic goes through the relay, and the chosen apps are cut. */
    val cutting: Boolean = false,
    val relayFailed: Boolean = false,
    val dnsServers: Int = 0,
    val ipv6: Boolean = false,
    /** When the service's list of networks last changed or was read, on the wall clock. */
    val networksAt: Long? = null,
    /** Changes at every report, so that screens read the stored choices again. */
    val revision: Long = 0,
) {
    /** Said as "waiting for a network": there is none, or it does not answer. */
    val waiting: Boolean
        get() = waitingForNetwork || !online
}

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
    val tunnelUp = seen.tunnelUp || seen.starting
    val revoked = store.revoked
    val otherVpn = wanted && !tunnelUp && otherVpnActive(context)
    // Asking Android for the consent is not a passive question: once given, VpnService.prepare
    // takes the VPN's place back and disconnects the one in use. Only ask when nothing is there
    // to disconnect and the answer matters.
    val consent =
        !wanted || revoked || otherVpn || tunnelUp || VpnService.prepare(context) == null
    return Observed(
        wanted = wanted,
        revoked = revoked,
        otherVpn = otherVpn,
        consent = consent,
        strictPrivateDns = seen.strictPrivateDns,
        // While it is being set up, it is neither working nor stopped.
        tunnelUp = tunnelUp,
        lockdown = seen.lockdown,
        witnessBlocked = seen.witnessBlocked.takeIf { seen.tunnelUp },
    )
        .state()
}
