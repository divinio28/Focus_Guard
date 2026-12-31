package org.focusguard.app.protection

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import org.focusguard.app.MainActivity
import org.focusguard.app.R
import org.focusguard.app.language.localeOverride
import org.focusguard.engine.ProtectionState

private const val CHANNEL = "protection"
private const val ALERTS = "protection_alerts"
private const val ALERT_NOTIFICATION = 3
private const val RELAY_NOTIFICATION = 4
private const val STALLED_NOTIFICATION = 5

/** Title of what the app says about protection. */
fun stateTitle(state: ProtectionState): Int =
    when (state) {
        ProtectionState.OFF -> R.string.protection_off_title
        ProtectionState.NEEDS_CONSENT -> R.string.protection_consent_title
        ProtectionState.CHECKING -> R.string.protection_checking_title
        ProtectionState.ACTIVE -> R.string.protection_active_title
        ProtectionState.OTHER_VPN -> R.string.protection_replaced_title
        ProtectionState.TURNED_OFF -> R.string.protection_turned_off_title
        ProtectionState.STOPPED -> R.string.protection_stopped_title
        ProtectionState.STRICT_PRIVATE_DNS -> R.string.protection_strict_title
        ProtectionState.NOT_VERIFIED -> R.string.protection_unverified_title
        ProtectionState.INTERNET_BLOCKED -> R.string.protection_lockdown_title
    }

/** A network too weak to answer is said as such: protection itself is fine. */
fun stateTitle(state: ProtectionState, waiting: Boolean): Int =
    if (waiting && (state == ProtectionState.ACTIVE || state == ProtectionState.CHECKING)) {
        R.string.protection_waiting_title
    } else {
        stateTitle(state)
    }

/** What that state means for the user. */
fun stateBody(state: ProtectionState): Int =
    when (state) {
        ProtectionState.OFF -> R.string.protection_off_body
        ProtectionState.NEEDS_CONSENT -> R.string.protection_consent_body
        ProtectionState.CHECKING -> R.string.protection_checking_body
        ProtectionState.ACTIVE -> R.string.protection_active_body
        ProtectionState.OTHER_VPN -> R.string.protection_replaced_body
        ProtectionState.TURNED_OFF -> R.string.protection_turned_off_body
        ProtectionState.STOPPED -> R.string.protection_stopped_body
        ProtectionState.STRICT_PRIVATE_DNS -> R.string.protection_strict_body
        ProtectionState.NOT_VERIFIED -> R.string.protection_unverified_body
        ProtectionState.INTERNET_BLOCKED -> R.string.protection_lockdown_body
    }

/** The same intent as the launcher icon, so that it brings the app's task forward. */
/** A check waits for a network: saying so beats a check that never ends. */
fun stateBody(state: ProtectionState, seen: Snapshot): Int =
    when {
        state == ProtectionState.CHECKING && !seen.online -> R.string.protection_offline_body
        (state == ProtectionState.ACTIVE || state == ProtectionState.CHECKING) &&
            seen.waitingForNetwork -> R.string.protection_waiting_body
        else -> stateBody(state)
    }

internal fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

// In the language chosen in the app, which may not be the phone's.
private fun words(context: Context) = context.createConfigurationContext(localeOverride(context))

private fun channel(context: Context, id: String, name: Int, importance: Int) {
    context
        .getSystemService(NotificationManager::class.java)
        .createNotificationChannel(
            NotificationChannel(id, words(context).getString(name), importance),
        )
}

/** Shown while the service lives, with a way to turn protection off. */
internal fun runningNotification(
    context: Context,
    state: ProtectionState,
    waiting: Boolean = false,
): Notification {
    channel(context, CHANNEL, R.string.nav_protection, NotificationManager.IMPORTANCE_LOW)
    val stop =
        PendingIntent.getService(
            context,
            0,
            ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    return Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_protection)
        .setContentTitle(words(context).getString(stateTitle(state, waiting)))
        .setContentIntent(openApp(context))
        .setOngoing(true)
        .addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_protection),
                words(context).getString(R.string.protection_turn_off),
                stop,
            )
                .build(),
        )
        .build()
}

/** Says that apps are not being cut, although the user asked for it. */
internal fun alertRelayFailed(context: Context) {
    channel(context, ALERTS, R.string.protection_alerts_channel, NotificationManager.IMPORTANCE_DEFAULT)
    val body = words(context).getString(R.string.apps_failed)
    context.getSystemService(NotificationManager::class.java).notify(
        RELAY_NOTIFICATION,
        Notification.Builder(context, ALERTS)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(words(context).getString(R.string.apps_title))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build(),
    )
}

/** Says that protection stepped aside, so that the Internet would come back. */
internal fun alertStalled(context: Context, why: Int) {
    channel(context, ALERTS, R.string.protection_alerts_channel, NotificationManager.IMPORTANCE_DEFAULT)
    val body = words(context).getString(why)
    context.getSystemService(NotificationManager::class.java).notify(
        STALLED_NOTIFICATION,
        Notification.Builder(context, ALERTS)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(words(context).getString(R.string.nav_protection))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build(),
    )
}

internal fun cancelStalledAlert(context: Context) {
    context.getSystemService(NotificationManager::class.java).cancel(STALLED_NOTIFICATION)
}

/**
 * Says once that the phone started without the filter. The state it stands for is remembered, so
 * that the periodic check and the app don't say the same thing again.
 */
internal fun alertStoppedAtBoot(context: Context) {
    ProtectionStore(context).alerted = protectionState(context, Snapshot()).name
    channel(context, ALERTS, R.string.protection_alerts_channel, NotificationManager.IMPORTANCE_DEFAULT)
    val body = words(context).getString(R.string.protection_boot_stopped)
    context.getSystemService(NotificationManager::class.java).notify(
        ALERT_NOTIFICATION,
        Notification.Builder(context, ALERTS)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(words(context).getString(R.string.nav_protection))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build(),
    )
}

/** Updates the permanent notification of a running service. */
internal fun updateRunningNotification(
    context: Context,
    id: Int,
    state: ProtectionState,
    waiting: Boolean,
) {
    context
        .getSystemService(NotificationManager::class.java)
        .notify(id, runningNotification(context, state, waiting))
}

/**
 * Warns once when protection stops working, and takes the warning back when it works again or is
 * turned off. Silently does nothing without the permission to notify.
 */
internal fun alertProtection(context: Context, state: ProtectionState) {
    val store = ProtectionStore(context)
    val manager = context.getSystemService(NotificationManager::class.java)
    // A removal was already said, once: "stopped" would say it twice.
    if (store.stalled && state == ProtectionState.STOPPED) return
    when (state) {
        ProtectionState.OFF, ProtectionState.ACTIVE -> {
            store.alerted = null
            manager.cancel(ALERT_NOTIFICATION)
        }
        ProtectionState.CHECKING -> Unit
        else -> {
            if (store.alerted == state.name) return
            store.alerted = state.name
            channel(
                context,
                ALERTS,
                R.string.protection_alerts_channel,
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            val body = words(context).getString(stateBody(state))
            manager.notify(
                ALERT_NOTIFICATION,
                Notification.Builder(context, ALERTS)
                    .setSmallIcon(R.drawable.ic_protection)
                    .setContentTitle(words(context).getString(stateTitle(state)))
                    .setContentText(body)
                    .setStyle(Notification.BigTextStyle().bigText(body))
                    .setContentIntent(openApp(context))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }
}
