# FOCUS GUARD

[Français](README.fr.md)

> Take back control. One decision at a time.

FOCUS GUARD is a free and open-source app that helps you take back control of your attention and digital habits. It works offline, needs no account, and keeps your data on your device.

It is not a medical treatment and doesn't replace professional support.

## Status

**There is no official release yet.** The app is being tested and isn't ready for everyday use.

| Feature | State |
| --- | --- |
| Focus sessions: choose a duration, start, pause, resume, end | Written, calculated by the Rust core |
| History on the device, deletion, today's focus time and the last 7 days | Written |
| Optional daily goal, without streaks | Written |
| Notification when a session ends, even with the app closed | Written |
| Short introduction on first launch, French and English | Written |
| Domain filtering, usage rules, habits | Rust logic only, not connected to the app |
| Blocking sites or apps, SOS | Not started |

**This version doesn't block anything.**

### Limits

- After a restart, a running session comes back paused. The time since the last save, at most about a minute on screen, is lost.
- Some manufacturers stop background apps, which can delay or prevent the end-of-session notification.
- Without permission to send notifications, or to set exact alarms on Android 12, the end of a session is not announced, or announced late. The app says so.
- The history stays on this device only: there is no backup or export, and uninstalling the app erases it.
- Screen reader use has not been checked yet.

See the [roadmap](docs/roadmap/roadmap.md) for what comes next.

## Principles

- **Private.** No account, ads, telemetry or internet access. The only permissions serve the end-of-session alert.
- **Honest.** The app says what it can't do. No filter catches everything.
- **Kind.** It encourages people and never shames or punishes them. There are no streaks to lose.
- **Yours.** It never tries to stop you from controlling your own device.

## Permissions

| Permission | Why |
| --- | --- |
| Notifications (Android 13 and later) | To say that a session has ended. Asked at the first session; the app works without it |
| Exact alarms (Android 12 and later) | To say it on time. Granted by Android; on Android 12 you can remove it |

The app does not request internet access. Details in [data and privacy](docs/privacy/data.md).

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
