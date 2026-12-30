package org.focusguard.app.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.focusguard.engine.DayAnswer
import org.focusguard.engine.Habits

data class Commitment(val id: Long, val title: String, val answers: List<DayAnswer>) {
    /** Null when the day has no answer. */
    fun answerOn(day: Int): Boolean? = answers.firstOrNull { it.day == day }?.kept
}

class CommitmentsViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = HistoryDatabase.get(application).commitments()

    /** Null until the database has answered. */
    val commitments =
        dao.observeAll()
            .combine(dao.observeCheckIns()) { commitments, checkIns ->
                val byCommitment = checkIns.groupBy { it.commitmentId }
                commitments.map { commitment ->
                    Commitment(
                        commitment.id,
                        commitment.title,
                        byCommitment[commitment.id].orEmpty().map { DayAnswer(it.day, it.kept) },
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun add(written: String) {
        val title = Habits.title(written) ?: return
        HistoryDatabase.writes.launch {
            dao.insert(CommitmentRecord(title = title, createdAtMs = System.currentTimeMillis()))
        }
    }

    fun rename(id: Long, written: String) {
        val title = Habits.title(written) ?: return
        HistoryDatabase.writes.launch { dao.rename(id, title) }
    }

    fun remove(id: Long) {
        HistoryDatabase.writes.launch { dao.remove(id) }
    }

    /** A null answer takes the day's answer back. */
    fun answer(id: Long, day: Int, kept: Boolean?) {
        HistoryDatabase.writes.launch {
            if (kept == null) {
                dao.clearAnswer(id, day)
            } else {
                dao.answer(CheckInRecord(id, day, kept))
            }
        }
    }
}
