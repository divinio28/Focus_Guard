package org.focusguard.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import org.focusguard.app.R
import org.focusguard.app.focus.FocusViewModel
import org.focusguard.app.history.CommitmentsViewModel
import org.focusguard.app.history.HistoryViewModel
import org.focusguard.app.language.AppLanguage
import org.focusguard.app.ui.components.NotificationPrompt
import org.focusguard.app.ui.components.shouldAskForNotifications
import org.focusguard.app.ui.components.rememberToday
import org.focusguard.app.ui.screens.AppsScreen
import org.focusguard.app.ui.screens.FocusScreen
import org.focusguard.app.ui.screens.HabitsScreen
import org.focusguard.app.ui.screens.HomeScreen
import org.focusguard.app.ui.screens.IntroScreen
import org.focusguard.app.ui.screens.IntroStore
import org.focusguard.app.ui.screens.ProgressScreen
import org.focusguard.app.ui.screens.ProtectionScreen
import org.focusguard.app.ui.screens.SettingsScreen
import org.focusguard.app.ui.screens.SosScreen
import org.focusguard.engine.FocusPhase

private const val REFRESH_MS = 250L

private enum class Tab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    HOME(R.string.nav_home, R.drawable.ic_home),
    PROTECTION(R.string.nav_protection, R.drawable.ic_protection),
    FOCUS(R.string.nav_focus, R.drawable.ic_focus),
    PROGRESS(R.string.nav_progress, R.drawable.ic_progress),
    SETTINGS(R.string.nav_settings, R.drawable.ic_settings),
}

@Composable
fun FocusGuardApp(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    viewModel: FocusViewModel = viewModel(),
    history: HistoryViewModel = viewModel(),
    habits: CommitmentsViewModel = viewModel(),
) {
    val controller = viewModel.controller
    val state by controller.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val sessions by history.sessions.collectAsStateWithLifecycle()
    val today = rememberToday()
    val goal by history.goal.collectAsStateWithLifecycle()
    val commitments by habits.commitments.collectAsStateWithLifecycle()

    // Refresh only while a session runs and the app is visible.
    val running = state.snapshot?.phase == FocusPhase.RUNNING
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running, lifecycle) {
        if (running) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    controller.refresh()
                    delay(REFRESH_MS)
                }
            }
        }
    }

    // A restart may follow at any time once the app is out of sight.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { controller.checkpoint() }

    val intro = remember { IntroStore(context) }
    var introSeen by rememberSaveable { mutableStateOf(intro.seen) }
    if (!introSeen) {
        IntroScreen(
            onDone = {
                intro.seen = true
                introSeen = true
            },
        )
        return
    }

    if (asking) NotificationPrompt(onClose = { asking = false })

    var pausing by rememberSaveable { mutableStateOf(false) }
    if (pausing) {
        SosScreen(
            onClose = { pausing = false },
            onStartFocus = {
                pausing = false
                tab = Tab.FOCUS
            },
        )
        return
    }

    var onHabits by rememberSaveable { mutableStateOf(false) }
    if (onHabits) {
        HabitsScreen(today = today, onClose = { onHabits = false })
        return
    }

    var onApps by rememberSaveable { mutableStateOf(false) }
    if (onApps) {
        AppsScreen(onClose = { onApps = false })
        return
    }

    Scaffold(
        bottomBar = { BottomBar(selected = tab, onSelect = { tab = it }) },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.HOME ->
                    HomeScreen(
                        state = state,
                        sessions = sessions,
                        today = today,
                        goalMinutes = goal,
                        onOpenFocus = { tab = Tab.FOCUS },
                        onOpenProtection = { tab = Tab.PROTECTION },
                        onSos = { pausing = true },
                        commitments = commitments,
                        onOpenHabits = { onHabits = true },
                        onOpenApps = { onApps = true },
                    )
                Tab.PROTECTION -> ProtectionScreen()
                Tab.FOCUS ->
                    FocusScreen(
                        state = state,
                        controller = controller,
                        onStart = {
                            controller.start()
                            asking = shouldAskForNotifications(context)
                        },
                    )
                Tab.PROGRESS ->
                    ProgressScreen(
                        sessions = sessions,
                        today = today,
                        goalMinutes = goal,
                        onGoalChange = history::setGoal,
                        onDelete = history::delete,
                        onDeleteAll = history::deleteAll,
                    )
                Tab.SETTINGS ->
                    SettingsScreen(language = language, onLanguageChange = onLanguageChange)
            }
        }
    }
}

/** The space NavigationBar leaves between two items, and a margin for rounding. */
private val ITEM_GAP = 10.dp

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    BoxWithConstraints {
        val labels = Tab.entries.associateWith { stringResource(it.label) }
        val style = MaterialTheme.typography.labelMedium
        val fittingStyle =
            style.copy(
                fontSize = fittingSize(labels.values, style, maxWidth / labels.size - ITEM_GAP),
            )
        NavigationBar {
            Tab.entries.forEach { item ->
                NavigationBarItem(
                    selected = item == selected,
                    onClick = { onSelect(item) },
                    // The label next to it already says the same thing.
                    icon = { Icon(painterResource(item.icon), contentDescription = null) },
                    label = {
                        Text(text = labels.getValue(item), style = fittingStyle, maxLines = 1)
                    },
                )
            }
        }
    }
}

/**
 * The user's text size, or the largest one at which the longest label stays whole.
 * Five words side by side cannot all double in size on a phone.
 */
@Composable
private fun fittingSize(labels: Collection<String>, style: TextStyle, room: Dp): TextUnit {
    val measurer = rememberTextMeasurer()
    val widest = labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
    return with(LocalDensity.current) {
        val ratio = (room.toPx() / widest).coerceAtMost(1f)
        (style.fontSize.toDp() * ratio).toSp()
    }
}
