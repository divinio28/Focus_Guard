# Testing strategy

| Level | What it covers | Where |
| --- | --- | --- |
| Rust unit tests | Each rule and each error | `crates/*/src` |
| Rust property tests | Rules that hold for any input, and no panics on arbitrary data | `crates/*/src` |
| Kotlin–Rust tests | Real calls through UniFFI and JNA, without mocks | `platforms/android/engine/src/test` |
| App logic tests | Session flow, restart, history, alarm, language choice, time formats, back button | `apps/android/app/src/test` |
| Database tests | Double recording, deletion, opening the committed schema | `apps/android/app/src/test` |
| Screen tests | Introduction and daily goal | `apps/android/app/src/test` |
| Layout tests | Large text, small and landscape screens, simulated with Robolectric | `apps/android/app/src/test` |
| Translation check | Same strings, placeholders and document sections | `scripts/check_i18n.py` |
| Script tests | Release checks, APK checks, device test | `scripts/tests` |
| Protection on emulators | Sites blocked and allowed, strict private DNS, network loss, turning off, restarting. Android 8, 10, 13, 14 and 16. App cutting, which is put off, has its own job that does not block | `scripts/protection_test.py`, `scripts/reboot_test.py`, `scripts/apps_cut_test.py`, CI |
| Features on emulators | SOS starts, stops, keeps and erases a note, in portrait and in landscape with large text; a commitment is added, answered, kept after a stop and removed; a reminder is given for an app and the watch stops when turned off; then blocking, the history and the end-of-session notification still work. Android 8, 10, 13, 14 and 16 | `scripts/features_test.py`, CI |
| Restart on emulators | Protection left on with and without the agreement, and turned off; a running session paused. An unreachable starting state is inconclusive, not a success | `scripts/reboot_test.py`, CI |
| Fuzzing, by hand | Lookups and DNS streams, the engine, list files, the packet relay | `crates/focus-protection/fuzz` |
| Device smoke test | Install, introduction, session, history, language change, on emulators | `scripts/smoke_test.py`, release workflow |

The Kotlin tests run on a computer, so they check the interface between the languages but not the Android builds of the library.

## Missing

- Compose interface tests of the Progress list and its deletions.
- A migration test: there is only one database version so far.
- Automated tests for rotation, process death and TalkBack.

Until these exist, check a change to the interface by hand, in French and in English, with the largest text size.
