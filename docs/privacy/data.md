# Data and privacy

## What the current version stores

| Data | Where | Until |
| --- | --- | --- |
| Current session: duration, time focused, running or not, start day and time | The app's private preferences | The session is dismissed, or the app is uninstalled or its data is cleared |
| History: for each finished session, its day, start time, planned and focused time | A database private to the app | You delete it in Progress, or the app is uninstalled or its data is cleared |
| Chosen language | The app's private preferences | The app is uninstalled or its data is cleared |

Nothing else is stored, and nothing is sent. Android backup and device transfer are turned off.

## Permissions

The manifest does not request `INTERNET`. It requests these, all to say that a session has ended:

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
- Domain filtering will need the `INTERNET` permission to forward allowed lookups. Explain it in the app when it arrives.
- Every kind of stored data needs a way to delete it.
