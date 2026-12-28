package org.focusguard.engine

import org.focusguard.ffi.FocusException
import org.focusguard.ffi.SessionPhase
import org.focusguard.ffi.decodeSession
import org.focusguard.ffi.encodeSession
import org.focusguard.ffi.endSession
import org.focusguard.ffi.pauseSession
import org.focusguard.ffi.resumeSession
import org.focusguard.ffi.sessionLimits
import org.focusguard.ffi.sessionSnapshot
import org.focusguard.ffi.startSession

/** [FocusSessionEngine] backed by the Rust core. Contains no logic of its own. */
class RustFocusSessionEngine : FocusSessionEngine {
    override val durationRangeMs: LongRange by lazy {
        val limits = sessionLimits()
        limits.minMs.toLong()..limits.maxMs.toLong()
    }

    override fun start(plannedMs: Long, nowMs: Long) = call {
        FocusSession(startSession(unsigned(plannedMs), unsigned(nowMs)))
    }

    override fun pause(session: FocusSession, nowMs: Long) = call {
        FocusSession(pauseSession(session.record, unsigned(nowMs)))
    }

    override fun resume(session: FocusSession, nowMs: Long) = call {
        FocusSession(resumeSession(session.record, unsigned(nowMs)))
    }

    override fun end(session: FocusSession, nowMs: Long) = call {
        FocusSession(endSession(session.record, unsigned(nowMs)))
    }

    override fun snapshot(session: FocusSession, nowMs: Long) = call {
        val snapshot = sessionSnapshot(session.record, unsigned(nowMs))
        FocusSnapshot(
            phase = snapshot.phase.toPhase(),
            plannedMs = snapshot.plannedMs.toLong(),
            elapsedMs = snapshot.elapsedMs.toLong(),
            remainingMs = snapshot.remainingMs.toLong(),
        )
    }

    override fun encode(session: FocusSession) = call { encodeSession(session.record) }

    override fun decode(data: String) = call { FocusSession(decodeSession(data)) }
}

/** Kotlin times are signed. A negative one is a caller bug, not a huge duration. */
private fun unsigned(ms: Long): ULong {
    require(ms >= 0) { "time must not be negative" }
    return ms.toULong()
}

private inline fun <T> call(block: () -> T): T =
    try {
        block()
    } catch (e: FocusException) {
        throw FocusEngineException(e.toFailure(), e)
    }

private fun FocusException.toFailure(): FocusFailure =
    when (this) {
        is FocusException.DurationOutOfRange ->
            FocusFailure.DurationOutOfRange(minMs.toLong(), maxMs.toLong())
        is FocusException.InvalidTransition -> FocusFailure.ActionNotPossible(phase.toPhase())
        is FocusException.ClockWentBackwards -> FocusFailure.ClockWentBackwards
        is FocusException.InvalidStoredSession -> FocusFailure.InvalidStoredSession
        is FocusException.Internal -> FocusFailure.Internal
    }

private fun SessionPhase.toPhase(): FocusPhase =
    when (this) {
        SessionPhase.RUNNING -> FocusPhase.RUNNING
        SessionPhase.PAUSED -> FocusPhase.PAUSED
        SessionPhase.COMPLETED -> FocusPhase.COMPLETED
        SessionPhase.ENDED_EARLY -> FocusPhase.ENDED_EARLY
    }
