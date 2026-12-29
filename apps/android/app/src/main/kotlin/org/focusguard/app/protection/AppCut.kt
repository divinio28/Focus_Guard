package org.focusguard.app.protection

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import org.focusguard.app.BuildConfig
import org.focusguard.app.focus.PreferencesSessionStorage
import org.focusguard.app.focus.androidDevice
import org.focusguard.engine.FocusEngineException
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.RustFocusSessionEngine

/**
 * Whether this build offers it at all, and Android can tell which app a connection belongs to,
 * which it does from Android 10. Everything that starts the relay goes through here, so a choice
 * saved by an earlier build does nothing.
 */
val canCutApps: Boolean
    get() = BuildConfig.APP_CUT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/** The first user id given to an installed app: lower ones are parts of the system. */
private const val FIRST_APP_UID = 10_000

/** Never cut, whatever they are: calls, emergencies and their messages. */
private val ALWAYS_FREE =
    setOf(
        "com.android.phone",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver",
        "com.android.settings",
    )

/** Apps that are never cut: the phone, messages, emergencies, settings and FOCUS GUARD. */
fun freePackages(context: Context): Set<String> {
    val manager = context.packageManager
    val dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
    val settings =
        manager.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
    val dial =
        manager.resolveActivity(Intent(Intent.ACTION_DIAL), 0)?.activityInfo?.packageName
    return ALWAYS_FREE +
        listOfNotNull(
            context.packageName,
            dialer,
            dial,
            Telephony.Sms.getDefaultSmsPackage(context),
            settings,
        )
}

/** An app the user can choose. */
data class AppChoice(val packageName: String, val label: String)

/** The apps with an icon on the home screen, without those that are never cut. */
fun choosableApps(context: Context): List<AppChoice> {
    val manager = context.packageManager
    val free = freePackages(context)
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return manager
        .queryIntentActivities(launcher, 0)
        .filter { it.activityInfo.packageName !in free }
        .filter { it.activityInfo.applicationInfo.uid >= FIRST_APP_UID }
        .map { AppChoice(it.activityInfo.packageName, it.loadLabel(manager).toString()) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/** Time left in a running focus session, or null when none runs. */
fun focusRemainingMs(context: Context): Long? {
    val stored = PreferencesSessionStorage(context).session ?: return null
    val device = androidDevice(context)
    if (stored.bootCount != device.bootCount()) return null
    return try {
        val engine = RustFocusSessionEngine()
        val snapshot = engine.snapshot(engine.decode(stored.data), device.clock())
        snapshot.remainingMs.takeIf { snapshot.phase == FocusPhase.RUNNING }
    } catch (error: FocusEngineException) {
        null
    }
}

/** Whether the chosen apps are to be cut right now. */
fun cutWanted(context: Context): Boolean {
    val store = ProtectionStore(context)
    if (!canCutApps || store.cutApps.isEmpty()) return false
    return store.cutNow || (store.cutDuringFocus && focusRemainingMs(context) != null)
}

/** The user ids to cut: those of the chosen apps, never one shared with a free app. */
fun cutUids(context: Context): Set<Int> {
    fun uid(name: String): Int? =
        try {
            context.packageManager.getPackageUid(name, 0)
        } catch (error: PackageManager.NameNotFoundException) {
            null
        }
    val free = freePackages(context).mapNotNull(::uid).toSet()
    return ProtectionStore(context)
        .cutApps
        .mapNotNull(::uid)
        .filter { it >= FIRST_APP_UID && it !in free }
        .toSet()
}
