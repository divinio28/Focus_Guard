package org.focusguard.app.protection

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.focusguard.app.BuildConfig
import org.focusguard.app.R
import org.focusguard.app.language.localeOverride

/**
 * What the diagnosis shows and what the user may copy. It names no site, no application, no server
 * and no network.
 */
fun diagnosis(context: Context, seen: Snapshot): List<Pair<String, String>> {
    val words = context.createConfigurationContext(localeOverride(context))
    val text = { id: Int -> words.getString(id) }
    val yesNo = { value: Boolean? ->
        when (value) {
            true -> text(R.string.answer_yes)
            false -> text(R.string.answer_no)
            null -> text(R.string.answer_unknown)
        }
    }
    val notifications =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    val apps =
        if (BuildConfig.APP_CUT) {
            listOf(
                text(R.string.diagnosis_apps_cut) to yesNo(seen.cutting),
                text(R.string.diagnosis_apps_chosen) to
                    ProtectionStore(context).cutApps.size.toString(),
            )
        } else {
            emptyList()
        }
    return listOf(
        text(R.string.diagnosis_state) to text(stateTitle(protectionState(context, seen))),
        text(R.string.diagnosis_vpn) to yesNo(seen.tunnelUp),
        text(R.string.diagnosis_witness) to yesNo(seen.witnessBlocked.takeIf { seen.tunnelUp }),
        text(R.string.diagnosis_private_dns) to yesNo(seen.strictPrivateDns),
        text(R.string.diagnosis_network) to
            yesNo(seen.online.takeIf { seen.tunnelUp }),
        text(R.string.diagnosis_dns_servers) to seen.dnsServers.toString(),
        text(R.string.diagnosis_networks_seen) to UnderlyingNetworks(context).visible().toString(),
        text(R.string.diagnosis_networks_at) to
            (seen.networksAt?.let {
                DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM)
                    .withLocale(words.resources.configuration.locales[0])
                    .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
            } ?: text(R.string.answer_unknown)),
        text(R.string.diagnosis_ipv6) to yesNo(seen.ipv6.takeIf { seen.tunnelUp }),
        text(R.string.diagnosis_always_on) to yesNo(seen.alwaysOn),
        text(R.string.diagnosis_lockdown) to yesNo(seen.lockdown.takeIf { seen.tunnelUp }),
        text(R.string.diagnosis_notifications) to yesNo(notifications),
    ) + apps + listOf(
        text(R.string.diagnosis_adult_list) to yesNo(ProtectionStore(context).adultList),
        text(R.string.diagnosis_personal_list) to
            String.format(
                words.resources.configuration.locales[0],
                "%,d",
                ProtectionLists(context).personalEntries(),
            ),
    )
}

/** The summary to copy, with the versions needed to make sense of it. */
fun diagnosisSummary(context: Context, seen: Snapshot): String =
    buildString {
        appendLine("FOCUS GUARD ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}")
        diagnosis(context, seen).forEach { (label, value) -> appendLine("$label: $value") }
    }
