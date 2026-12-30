package org.focusguard.app.usage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.history.UsageRuleRecord
import org.focusguard.app.protection.AppChoice
import org.focusguard.app.protection.choosableApps

class AppsViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = HistoryDatabase.get(application).usageRules()

    val rules = dao.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Apps with an icon, without those that are never touched. */
    val apps = MutableStateFlow<List<AppChoice>>(emptyList())

    /** Today's time in each app, in milliseconds. Empty without usage access. */
    val used = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Reads the installed apps and today's use again. Nothing of it is stored. */
    fun refresh() {
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.Default) {
            val untouchable = untouchablePackages(context)
            apps.value = choosableApps(context).filter { it.packageName !in untouchable }
            used.value = if (hasUsageAccess(context)) usageToday(context).totals else emptyMap()
        }
    }

    fun save(packageName: String, limitMinutes: Int, fromMinute: Int?, toMinute: Int?) {
        HistoryDatabase.writes.launch {
            // A changed rule may remind again the same day.
            dao.put(UsageRuleRecord(packageName, limitMinutes, fromMinute, toMinute, -1))
        }
    }

    fun remove(packageName: String) {
        HistoryDatabase.writes.launch { dao.delete(packageName) }
    }
}
