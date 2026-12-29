# What Android allows

This is the feasibility analysis behind the features that need special access. Site filtering is partly built; see the [protection study and design](protection.md). Google Play policies change, so check them again before each release.

## Domain filtering with `VpnService`

- The user must approve a system dialog, and can revoke it at any time.
- Android runs one VPN at a time. FOCUS GUARD can't work alongside another VPN app.
- A local DNS filter sees domain names only. It can't see pages, images or videos.
- Apps and browsers with their own encrypted DNS bypass it. Private DNS in the system settings can interfere too.
- Known encrypted DNS servers can be blocked, but no list is complete.
- The service needs a permanent notification, and some manufacturers stop background services anyway.

**Consequence:** the app shows the observed state (`ProtectionState`), not the requested one, and never promises complete filtering.

See the [protection study and design](protection.md).

## Usage time with `UsageStatsManager`

- The user grants access in a system settings page, not in a dialog.
- Android keeps detailed events for a few days only, so the app must record its own totals.
- The app can only learn about usage by asking regularly, not through instant events.

## Blocking other apps

Android gives an ordinary app no direct way to block another one. FOCUS GUARD cuts the network of chosen apps through its VPN; it cannot close or hide them.

| Option | Assessment |
| --- | --- |
| Cutting an app's network through `VpnService` | Works for online apps. Uses consent the user already gave. **Preferred.** |
| Reminder when a chosen app has been used for a while | Reliable enough with usage access. Doesn't block. **Preferred.** |
| Drawing over other apps | Needs a sensitive permission and is easy to misuse. To be discussed. |
| `AccessibilityService` | Can see screen content. Excluded by the project's rules. |
| Device owner mode | Needs a reset device. Not realistic for the public. |

## Notifications and background work

- Android 13 and later ask the user before showing notifications.
- WorkManager repeats at most every 15 minutes and may be delayed. It suits summaries, not the end of a session.
- An exact end-of-session alert needs an exact alarm or a foreground service, each with its own restrictions.
