package org.focusguard.app.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The notes written during a pause, kept until the user erases them. */
class SosViewModel(application: Application) : AndroidViewModel(application) {
    private val notesDao = HistoryDatabase.get(application).sosNotes()

    val notes =
        notesDao.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun keep(text: String) {
        val written = text.trim()
        if (written.isEmpty()) return
        HistoryDatabase.writes.launch {
            notesDao.insert(SosNote(createdAtMs = System.currentTimeMillis(), text = written))
        }
    }

    fun erase(id: Long) {
        HistoryDatabase.writes.launch { notesDao.delete(id) }
    }

    fun eraseAll() {
        HistoryDatabase.writes.launch { notesDao.deleteAll() }
    }
}
