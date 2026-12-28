# Data and privacy

## What the current version stores

| Data | Where | Until |
| --- | --- | --- |
| Current session: duration, time focused, running or not, start day and time | The app's private preferences | The session is dismissed, or the app is uninstalled or its data is cleared |
| History: for each finished session, its day, start time, planned and focused time | A database private to the app | You delete it in Progress, or the app is uninstalled or its data is cleared |
| Chosen language | The app's private preferences | The app is uninstalled or its data is cleared |

Nothing else is stored, and nothing is sent. The manifest requests no permissions, including `INTERNET`. Android backup and device transfer are turned off.

## Rules for future features

- Data stays on the device unless the user exports it.
- Usage history is sensitive. Store totals rather than detailed events when totals are enough.
- Never log domains, app names or notes, even in debug builds.
- Domain filtering will need the `INTERNET` permission to forward allowed lookups. Explain it in the app when it arrives.
- Every kind of stored data needs a way to delete it.
