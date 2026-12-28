# FOCUS GUARD

[Français](README.fr.md)

> Take back control. One decision at a time.

FOCUS GUARD is a free and open-source app that helps you take back control of your attention and digital habits. It works offline, needs no account, and keeps your data on your device.

It is not a medical treatment and doesn't replace professional support.

## Status

The project is at its **first milestone**. It isn't ready for everyday use.

| Feature | State |
| --- | --- |
| Focus sessions: choose a duration, start, pause, resume, end | Written, calculated by the Rust core |
| French and English, with a choice in the settings | Written |
| Domain filtering, usage rules, habits, summaries | Rust logic only, not connected to the app |
| Blocking sites or apps, SOS, history, notifications | Not started |

**This version doesn't block anything.** The Android project still needs its first full build with the Android SDK. See the [roadmap](docs/roadmap/roadmap.md) for details.

## Principles

- **Private.** No account, ads or telemetry. The current version asks for no Android permissions.
- **Honest.** The app says what it can't do. No filter catches everything.
- **Kind.** It encourages people and never shames or punishes them. There are no streaks to lose.
- **Yours.** It never tries to stop you from controlling your own device.

## Build

You need Rust, JDK 17, the Android SDK and NDK, and `cargo-ndk`. The [setup guide](docs/development/setup.md) has the exact versions.

```sh
cargo test --workspace          # Rust core
cd apps/android
./gradlew :app:assembleDebug    # Android app
```

## How it fits together

```text
Compose UI → Kotlin → UniFFI → Rust core → Kotlin → Compose UI
```

| Path | Contents |
| --- | --- |
| `crates/` | Rust core, independent of any platform |
| `platforms/android/engine/` | Kotlin adapter around the Rust core |
| `apps/android/` | Android app |
| `docs/` | Architecture, privacy, security, development and roadmap |

Start with the [architecture overview](docs/architecture/overview.md).

## Contribute

Contributions are welcome in English and French. Read [CONTRIBUTING.md](CONTRIBUTING.md) first. For a security problem, read [SECURITY.md](SECURITY.md).

## License

[GNU AGPL 3.0](LICENSE)
