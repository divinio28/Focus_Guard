# Data and privacy

## What the current version stores

| Data | Where | Until |
| --- | --- | --- |
| Current session: duration, time focused, running or not, start day and time | The app's private preferences | The session is dismissed, or the app is uninstalled or its data is cleared |
| History: for each finished session, its day, start time, planned and focused time | A database private to the app | You delete it in Progress, or the app is uninstalled or its data is cleared |
| Chosen language | The app's private preferences | The app is uninstalled or its data is cleared |
| Whether Android took the VPN away, and the last problem notified | The app's private preferences | The situation changes, or the app is uninstalled or its data is cleared |
| The sites you block and your exceptions, and whether protection is on | The app's private preferences | You remove them in Protection, or the app is uninstalled or its data is cleared |
| The apps you chose to cut, and when to cut them | The app's private preferences | You unchoose them in Protection, or the app is uninstalled or its data is cleared |

The imported list is kept in the app's private storage, as fingerprints, until you remove it.

Nothing else is stored, and nothing is sent to us: there is no server of ours. Android backup and device transfer are turned off.

## What protection sends

While protection is on and no app is being cut, only the requests for the address of a site go through the app. A blocked one is answered on the phone. The others are passed, unchanged, to the DNS servers of the network you are on, which receive them without the app as well. No other server is contacted. Neither the sites asked nor the apps asking are recorded or logged.

While apps are being cut, all of the phone's traffic goes through FOCUS GUARD, on the phone. The connections of the chosen apps are refused. The others are passed on to where they were going, without being read, recorded or sent anywhere else. To know which app a connection belongs to, the app asks Android, and keeps no record of it. The list of apps with an icon is read when you open the picker; no other list of your apps is asked for.

The diagnosis in Protection can be copied to the clipboard when you ask for it. It holds versions, settings and counts, and no site, app, server or network name.

## Permissions

For protection:

| Permission | Why | When |
| --- | --- | --- |
| `INTERNET` | Pass allowed lookups to the network's DNS servers, and the other apps' traffic while apps are cut | Granted at installation |
| `ACCESS_NETWORK_STATE` | Know which servers those are | Granted at installation |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | Keep the filter running with a visible notification | Granted at installation |
| `RECEIVE_BOOT_COMPLETED` | After the phone starts, only to take up protection you had left on and to pause a session that was running. If protection was off, nothing starts | Granted at installation |
| VPN consent (`BIND_VPN_SERVICE`) | Receive the requests for site addresses, and all traffic while apps are cut | Explained, then asked by Android when you turn protection on. Can be withdrawn at any time |

These say that a session has ended. `POST_NOTIFICATIONS` also serves to warn that protection stopped:

| Permission | Why | When |
| --- | --- | --- |
| `POST_NOTIFICATIONS` | Show the end-of-session notification (Android 13 and later) | Explained and asked at the first session. The app works without it |
| `USE_EXACT_ALARM` | Ring at the exact end of the session (Android 13 and later) | Granted at installation |
| `SCHEDULE_EXACT_ALARM` | The same on Android 12 | Granted by default, can be removed in Android's settings. The alert may then be late |

Google Play only accepts `USE_EXACT_ALARM` from apps whose core function needs it, such as timers. If it refuses, the app will have to ask for `SCHEDULE_EXACT_ALARM` on every version.

## Rules for future features

- Data stays on the device unless the user exports it.
- Usage history is sensitive. Store totals rather than detailed events when totals are enough.
- Never log domains, app names or notes, even in debug builds.
- `INTERNET` is for passing on the phone's own traffic only: lookups, and the rest while apps are cut. Any other use needs to be explained here and in the app first.
- Every kind of stored data needs a way to delete it.
