package org.focusguard.app.focus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
)

/** Keeps an encoded session across process death. */
interface SessionStorage {
    var session: String?
}

/** Connects the focus screen to the engine. Plain Kotlin, so it runs in unit tests. */
class FocusSessionController(
    private val engine: FocusSessionEngine,
    private val storage: SessionStorage,
    private val clock: () -> Long,
) {
    private var session: FocusSession? = null
    private val mutableState: MutableStateFlow<FocusState>
    val state: StateFlow<FocusState>

    init {
        val limits = engine.durationRangeMs
        val range = (limits.first / MS_PER_MINUTE).toInt()..(limits.last / MS_PER_MINUTE).toInt()
        mutableState = MutableStateFlow(FocusState(DEFAULT_MINUTES.coerceIn(range), range))
        state = mutableState.asStateFlow()
        storage.session?.let { data -> attempt { show(engine.decode(data)) } }
    }

    fun select(minutes: Int) =
        mutableState.update { it.copy(selectedMinutes = minutes.coerceIn(it.minuteRange)) }

    /** Moves to the next multiple of five minutes. */
    fun lengthen() = select((state.value.selectedMinutes / STEP_MINUTES + 1) * STEP_MINUTES)

    /** Moves to the previous multiple of five minutes. */
    fun shorten() = select((state.value.selectedMinutes - 1) / STEP_MINUTES * STEP_MINUTES)

    fun start() = attempt {
        show(engine.start(state.value.selectedMinutes * MS_PER_MINUTE, clock()))
    }

    fun pause() = change { engine.pause(it, clock()) }

    fun resume() = change { engine.resume(it, clock()) }

    fun end() = change { engine.end(it, clock()) }

    /** Recomputes what is on screen. Time is derived, so missed calls do no harm. */
    fun refresh() {
        val current = session ?: return
        attempt(keepFailure = true) {
            val snapshot = engine.snapshot(current, clock())
            mutableState.update { it.copy(snapshot = snapshot) }
        }
    }

    /** Leaves a finished session and goes back to choosing a duration. */
    fun dismiss() {
        clear()
        mutableState.update { it.copy(failure = null) }
    }

    private fun change(action: (FocusSession) -> FocusSession) {
        val current = session ?: return
        attempt { show(action(current)) }
    }

    private fun show(next: FocusSession) {
        val snapshot = engine.snapshot(next, clock())
        val encoded = engine.encode(next)
        session = next
        storage.session = encoded
        mutableState.update { it.copy(snapshot = snapshot) }
    }

    private fun clear() {
        session = null
        storage.session = null
        mutableState.update { it.copy(snapshot = null) }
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

private val FocusPhase.isOver
    get() = this == FocusPhase.COMPLETED || this == FocusPhase.ENDED_EARLY
