# Study: a pause when an app opens

Can FOCUS GUARD show a pause screen when a chosen app opens, on Android 8 to 16, without an `AccessibilityService` and without reading the screen?

**Answer: yes, well enough to build it, with limits that the app has to say.** It is a pause, not a lock.

## How

| Need | Choice | Permission |
| --- | --- | --- |
| Know which app was just opened | `UsageStatsManager.queryEvents` over the last few seconds, about once a second while the screen is on | Usage access, granted in Android's settings |
| Keep looking | A foreground service with a visible notification, of type `specialUse` from Android 14 | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` |
| Show the pause | An ordinary full-screen activity, started from the service | `SYSTEM_ALERT_WINDOW` ("display over other apps"), which lets an app start a screen from the background |

**An activity rather than a floating window.** A window of type `TYPE_APPLICATION_OVERLAY` is drawn above every activity, the incoming call screen included. An activity is not: a call screen opens above it. It also behaves as users and TalkBack expect, with the back button. The overlay permission is only used to be allowed to start it.

## Versions of Android

| Version | What matters |
| --- | --- |
| 8 to 9 | Usage events and the permission work the same. The service needs a notification |
| 10 to 11 | Starting a screen from the background is restricted; the overlay permission is one of the listed exemptions. From 11, usage events are empty until the phone is unlocked after a start |
| 12 to 13 | A foreground service cannot be started from the background in general; it is started from the app's screen, or after an update |
| 14 | A service type is required: `specialUse`, whose reason Google Play reviews |
| 15 to 16 | With the overlay permission, a service started from the background also needs a visible window. It is not needed here: the service starts from the app's screen |

## Manufacturer layers

Xiaomi's MIUI and HyperOS add their own switches, which Android does not let an app read:

- "Display pop-up windows while running in the background", in the app's other permissions. Without it, the pause screen may not appear.
- "Autostart", and the battery saver set to "No restrictions". Without them, the watch may be stopped.

The app explains them on these phones and opens its own settings page. Other manufacturers have similar battery savers. See [dontkillmyapp.com](https://dontkillmyapp.com). None of this has been tried on such a phone.

## What it cannot do

- The app is seen for a moment, usually under two seconds, before the pause covers it.
- It does not hold back: the recent apps list, split screen or a small floating video get around it, and so does turning it off.
- After a phone restart, it resumes the next time FOCUS GUARD is opened.
- A battery saver can stop it without telling.

## Never paused

The phone and dialer apps, text messages, emergency apps, Android's settings, the home screen and FOCUS GUARD itself. No pause is started while a call rings or is under way.

## Battery

One small query a second while the screen is on and a pause can apply, nothing with the screen off. The cost has not been measured on a real phone.

## Google Play

`PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW` and a `specialUse` service are each reviewed. Digital wellbeing apps commonly use the first two. Acceptance is not guaranteed.

## Sources

- [UsageStatsManager](https://developer.android.com/reference/android/app/usage/UsageStatsManager)
- [Restrictions on starting activities from the background](https://developer.android.com/guide/components/activities/background-starts)
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Changes to foreground services](https://developer.android.com/develop/background-work/services/fgs/changes)
