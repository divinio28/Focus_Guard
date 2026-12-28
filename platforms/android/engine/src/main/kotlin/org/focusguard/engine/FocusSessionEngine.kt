package org.focusguard.engine

import org.focusguard.ffi.Session

/** An immutable focus session. Only the engine can look inside. */
@JvmInline
value class FocusSession internal constructor(internal val record: Session)

enum class FocusPhase { RUNNING, PAUSED, COMPLETED, ENDED_EARLY }

/** A session as seen at one moment, in milliseconds. */
data class FocusSnapshot(
    val phase: FocusPhase,
    val plannedMs: Long,
    val elapsedMs: Long,
    val remainingMs: Long,
)

/** What went wrong, without any wording. The app turns it into localized text. */
sealed interface FocusFailure {
    data class DurationOutOfRange(val minMs: Long, val maxMs: Long) : FocusFailure

    data class ActionNotPossible(val phase: FocusPhase) : FocusFailure

    data object ClockWentBackwards : FocusFailure

    data object InvalidStoredSession : FocusFailure

    data object Internal : FocusFailure
}

class FocusEngineException(val failure: FocusFailure, cause: Throwable? = null) :
    Exception(failure.toString(), cause)

/**
 * Session calculations. Every `nowMs` must come from the same monotonic clock.
 *
 * All functions throw [FocusEngineException] when the core refuses the request.
 */
interface FocusSessionEngine {
    /** Accepted session durations, in milliseconds. */
    val durationRangeMs: LongRange

    fun start(plannedMs: Long, nowMs: Long): FocusSession

    fun pause(session: FocusSession, nowMs: Long): FocusSession

    fun resume(session: FocusSession, nowMs: Long): FocusSession

    fun end(session: FocusSession, nowMs: Long): FocusSession

    fun snapshot(session: FocusSession, nowMs: Long): FocusSnapshot

    fun encode(session: FocusSession): String

    fun decode(data: String): FocusSession
}
