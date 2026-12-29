package org.focusguard.app.protection

import kotlinx.coroutines.flow.MutableStateFlow

/** What the filter service is doing. It does not say that filtering works. */
enum class FilterState {
    STOPPED,
    STARTING,
    RUNNING,
    FAILED,
}

/** Shared by the service and the screens, which live in the same process. */
object ProtectionStatus {
    val filter = MutableStateFlow(FilterState.STOPPED)
}
