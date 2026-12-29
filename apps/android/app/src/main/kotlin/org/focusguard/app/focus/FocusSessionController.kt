package org.focusguard.app.focus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.focusguard.app.history.SessionRecord
import org.focusguard.app.history.SessionRecorder
import org.focusguard.engine.FocusEngineException
import org.focusguard.engine.FocusFailure
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.FocusSession
import org.focusguard.engine.FocusSessionEngine
import org.focusguard.engine.FocusSnapshot

private const val MS_PER_MINUTE = 60_000L
private const val STEP_MINUTES = 5
private const val DEFAULT_MINUTES = 25

data class FocusState(
    val selectedMinutes: Int,
    val minuteRange: IntRange,
    /** Null when there is no session to show. */
    val snapshot: FocusSnapshot? = null,
    /** The last thing that went wrong, until the next successful action. */
    val failure: FocusFailure? = null,
    /** The session is paused because the phone restarted, not because the user chose to. */
    val pausedByRestart: Boolean = false,
)

/** How often a running session is saved while it is on screen. */
private const val CHECKPOINT_MS = 60_000L

/** Connects the focus screen to the engine. Plain Kotlin, so it runs in unit tests. */
class FocusSessionController(
    private val engine: FocusSessionEngine,
    private val storage: SessionStorage,
    private val device: Device,
    private val alarm: SessionAlarm,
    private val history: SessionRecorder,
) {
    private var session: FocusSession? = null
    private val mutableState: MutableStateFlow<FocusState>
    val state: StateFlow<FocusState>

    init {
        val limits = engine.durationRangeMs
        val range = (limits.first / MS_PER_MINUTE).toInt()..(limits.last / MS_PER_MINUTE).toInt()
        mutableState = MutableStateFlow(FocusState(DEFAULT_MINUTES.coerceIn(range), range))
        state = mutableState.asStateFlow()
        storage.session?.let(::restore)
    }

    fun select(minutes: Int) =
        mutableState.update { it.copy(selectedMinutes = minutes.coerceIn(it.minuteRange)) }

    /** Moves to the next multiple of five minutes. */
    fun lengthen() = select((state.value.selectedMinutes / STEP_MINUTES + 1) * STEP_MINUTES)

    /** Moves to the previous multiple of five minutes. */
    fun shorten() = select((state.value.selectedMinutes - 1) / STEP_MINUTES * STEP_MINUTES)

    fun start() = attempt {
        val now = device.clock()
        val next = engine.start(state.value.selectedMinutes * MS_PER_MINUTE, now)
        val stored =
            StoredSession(
                id = device.newId(),
                data = "",
                day = device.today(),
                startedAtMs = device.wallClock(),
                bootCount = device.bootCount(),
                savedAtMs = now,
            )
        show(next, stored)
    }

    fun pause() = change { engine.pause(it, device.clock()) }

    fun resume() = change { engine.resume(it, device.clock()) }

    fun end() = change { engine.end(it, device.clock()) }

    /** Recomputes what is on screen. Time is derived, so missed calls do no harm. */
    fun refresh() {
        val current = session ?: return
        attempt(keepFailure = true) {
            val now = device.clock()
            val snapshot = engine.snapshot(current, now)
            mutableState.update { it.copy(snapshot = snapshot) }
            record(snapshot)
            val stored = storage.session ?: return@attempt
            if (snapshot.phase == FocusPhase.RUNNING && now - stored.savedAtMs >= CHECKPOINT_MS) {
                storage.session = stored.copy(savedAtMs = now)
            }
        }
    }

    /** Saves the last moment known to have happened, for a restart to resume from. */
    fun checkpoint() {
        if (session == null) return
        storage.session?.let { storage.session = it.copy(savedAtMs = device.clock()) }
    }

    /** Leaves a finished session and goes back to choosing a duration. */
    fun dismiss() {
        clear()
        mutableState.update { it.copy(failure = null) }
    }

    private fun change(action: (FocusSession) -> FocusSession) {
        val current = session ?: return
        val stored = storage.session ?: return
        attempt { show(action(current), stored) }
    }

    private fun restore(stored: StoredSession) = attempt {
        val saved = engine.decode(stored.data)
        val boot = device.bootCount()
        if (stored.bootCount == boot) {
            show(saved, stored)
            return@attempt
        }
        // The phone restarted, so the monotonic clock did too. Count up to the last save:
        // nobody knows when the phone went off.
        when (engine.snapshot(saved, stored.savedAtMs).phase) {
            FocusPhase.RUNNING ->
                show(
                    engine.pause(saved, stored.savedAtMs),
                    stored.copy(bootCount = boot, pausedByRestart = true),
                )
            FocusPhase.PAUSED, FocusPhase.ENDED_EARLY -> show(saved, stored.copy(bootCount = boot))
            // It was already over, and its running times cannot be read any more.
            FocusPhase.COMPLETED -> {
                record(engine.snapshot(saved, stored.savedAtMs))
                clear()
            }
        }
    }

    private fun show(next: FocusSession, stored: StoredSession) {
        val now = device.clock()
        val snapshot = engine.snapshot(next, now)
        val byRestart = stored.pausedByRestart && snapshot.phase == FocusPhase.PAUSED
        session = next
        storage.session =
            stored.copy(data = engine.encode(next), savedAtMs = now, pausedByRestart = byRestart)
        mutableState.update { it.copy(snapshot = snapshot, pausedByRestart = byRestart) }
        when (snapshot.phase) {
            FocusPhase.RUNNING -> alarm.schedule(stored.id, now + snapshot.remainingMs)
            FocusPhase.PAUSED, FocusPhase.ENDED_EARLY -> alarm.cancel()
            // Left to ring: it may be due this very instant.
            FocusPhase.COMPLETED -> Unit
        }
        record(snapshot)
    }

    /** Puts a finished session in the history, once. */
    private fun record(snapshot: FocusSnapshot) {
        if (!snapshot.phase.isOver) return
        val stored = storage.session ?: return
        if (stored.recorded) return
        history.record(stored.toRecord(snapshot))
        storage.session = stored.copy(recorded = true)
    }

    private fun clear() {
        alarm.cancel()
        session = null
        storage.session = null
        mutableState.update { it.copy(snapshot = null, pausedByRestart = false) }
    }

    private fun attempt(keepFailure: Boolean = false, block: () -> Unit) {
        try {
            block()
            if (!keepFailure) mutableState.update { it.copy(failure = null) }
        } catch (e: FocusEngineException) {
            val failure = e.failure
            if (failure is FocusFailure.ActionNotPossible && failure.phase.isOver) {
                // The tap raced the end of the session. Showing it finished says enough.
                refresh()
                mutableState.update { it.copy(failure = null) }
                return
            }
            when (failure) {
                // The session cannot be used any more, so do not keep failing on it.
                FocusFailure.ClockWentBackwards, FocusFailure.InvalidStoredSession -> clear()
                // The screen was behind: show what the session is really doing.
                is FocusFailure.ActionNotPossible -> refresh()
                else -> Unit
            }
            mutableState.update { it.copy(failure = failure) }
        }
    }
}

fun StoredSession.toRecord(snapshot: FocusSnapshot) =
    SessionRecord(id, day, startedAtMs, snapshot.plannedMs, snapshot.elapsedMs)

val FocusPhase.isOver
    get() = this == FocusPhase.COMPLETED || this == FocusPhase.ENDED_EARLY
