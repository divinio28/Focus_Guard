# Technical decisions

**Stateless FFI.** Kotlin holds a session value and passes it to each function. There is no Rust object to keep alive or release, and saving a session is just encoding it. Every call validates the value again.

**Except the DNS filter.** It is an object, because it keeps the rules, the unanswered queries and the TCP connections from one packet to the next.

**`smoltcp` for DNS over TCP.** Writing a TCP stack for untrusted packets ourselves would be the larger risk. It is used for port 53 only, and does not decide whether apps will later be cut through a packet forwarder.

**Bindings generated at build time.** They aren't committed, so they can't drift from the Rust code.

**JNA.** UniFFI's Kotlin bindings need it. It adds native code for each ABI.

**Three ABIs.** `arm64-v8a` for current phones, `armeabi-v7a` for older or low-cost ones, `x86_64` for emulators.

**NDK 28.** It aligns libraries for the 16 KB memory pages used by newer devices.

**Android Gradle Plugin 8.13 and Kotlin 2.2.** This is a conservative set of versions intended to work together with API 36. AGP 9 changes how Kotlin is configured, so moving to it should be a separate change.

**SharedPreferences for the language.** It is read synchronously, before the first resource is loaded. DataStore is asynchronous.

**SharedPreferences rather than DataStore for the rest too.** The current session, the daily goal and the two first-time flags are a few values that the alarm receiver and the save on leaving the app must read and write at once. The maintainer agreed to this instead of DataStore.

**Own locale handling instead of AppCompat.** AppCompat can't express "French when the system language is unsupported" without also freezing the choice. The cost is that Android 13's per-app language page doesn't list FOCUS GUARD.

**No language splits in app bundles.** Google Play would otherwise deliver only the device's languages, and switching inside the app would silently fail.

**Current session in SharedPreferences.** It survives swiping the app away and a restart. SharedPreferences reads and writes immediately, which the end-of-session receiver and the save on leaving the app both need.

**A restart pauses the session.** The monotonic clock starts again at zero and nobody knows when the phone went off, so only the time saved until then counts: on leaving the app, and every minute on screen. `Settings.Global.BOOT_COUNT` detects the restart.

**A session belongs to the day it started on.** Midnight or a change of time zone does not move it.

**Room 2.8 for the history.** Room 3 changes the artifacts and APIs for multiplatform use, which this app doesn't need yet. Every schema is committed in `apps/android/app/schemas`. Changes need a migration: the history is never dropped to upgrade.

**An exact alarm announces the end.** A foreground service would need to keep the processor awake for hours and no service type fits a timer. The alarm is cancelled or set again at each pause, resume and end. Its receiver writes the history itself, so nothing waits for the app to be opened.

**Libraries left out for now.** DataStore, WorkManager, `tracing` and Tokio have no use yet. Each will come with the feature that needs it.

**Shipped blocklist as fingerprints.** Sorted 64-bit FNV-1a values take 8 bytes per entry, about an eighth of the memory of a set of strings, and need no parsing at start. The names cannot be read back, so a release must record which source version it compiled.

**Signing outside Gradle.** The release build produces an unsigned APK. A separate job signs it with `apksigner`, so build scripts and dependencies never run next to the signing key.

**Releases end as drafts.** GitHub creates an environment without protection if someone forgets to configure it. A draft stays private whatever the settings, so publishing is always a person's decision.
