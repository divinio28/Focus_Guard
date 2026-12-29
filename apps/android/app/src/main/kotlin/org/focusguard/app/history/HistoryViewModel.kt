package org.focusguard.app.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = HistoryDatabase.get(application).sessions()

    /** Newest first. Null until the database has answered. */
    val sessions =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val goalStore = GoalStore(application)
    private val mutableGoal = MutableStateFlow(goalStore.minutes)

    /** Minutes a day, or null without a goal. */
    val goal = mutableGoal.asStateFlow()

    fun setGoal(minutes: Int?) {
        goalStore.minutes = minutes
        mutableGoal.value = minutes
    }

    fun delete(id: String) {
        HistoryDatabase.writes.launch { dao.delete(id) }
    }

    fun deleteAll() {
        HistoryDatabase.writes.launch { dao.deleteAll() }
    }
}
