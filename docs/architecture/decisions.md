# Technical decisions

**Stateless FFI.** Kotlin holds a session value and passes it to each function. There is no Rust object to keep alive or release, and saving a session is just encoding it. Every call validates the value again.

**Bindings generated at build time.** They aren't committed, so they can't drift from the Rust code.

**JNA.** UniFFI's Kotlin bindings need it. It adds native code for each ABI.

**Three ABIs.** `arm64-v8a` for current phones, `armeabi-v7a` for older or low-cost ones, `x86_64` for emulators.

**NDK 28.** It aligns libraries for the 16 KB memory pages used by newer devices.

**Android Gradle Plugin 8.13 and Kotlin 2.2.** This is a conservative set of versions intended to work together with API 36. AGP 9 changes how Kotlin is configured, so moving to it should be a separate change.

**SharedPreferences for the language.** It is read synchronously, before the first resource is loaded. DataStore is asynchronous. Other settings should use DataStore.

**Own locale handling instead of AppCompat.** AppCompat can't express "French when the system language is unsupported" without also freezing the choice. The cost is that Android 13's per-app language page doesn't list FOCUS GUARD.

**No language splits in app bundles.** Google Play would otherwise deliver only the device's languages, and switching inside the app would silently fail.

**Session kept in saved state.** It survives rotation, a language change and process death. It doesn't survive swiping the app away or rebooting. History needs a database, which comes in the next milestone.

**Libraries left out for now.** Room, DataStore, WorkManager, `tracing` and Tokio have no use yet. Each will come with the feature that needs it.

**Shipped blocklist as fingerprints.** Sorted 64-bit FNV-1a values take 8 bytes per entry, about an eighth of the memory of a set of strings, and need no parsing at start. The names cannot be read back, so a release must record which source version it compiled.

**Signing outside Gradle.** The release build produces an unsigned APK. A separate job signs it with `apksigner`, so build scripts and dependencies never run next to the signing key.

**Releases end as drafts.** GitHub creates an environment without protection if someone forgets to configure it. A draft stays private whatever the settings, so publishing is always a person's decision.
