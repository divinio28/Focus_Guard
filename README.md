# FOCUS GUARD

[Français](README.fr.md)

> Take back control. One decision at a time.

FOCUS GUARD is a free and open-source app that helps you take back control of your attention and digital habits. It needs no account, has no server, and keeps your data on your device.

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
| Blocking the sites you list, with exceptions, through a local VPN | Written, not yet tested on a real phone |
| Adult-site list (off by default) and import of your own list | Written, not yet tested on a real phone |
| Checked protection state, warnings when it stops, diagnosis to copy | Written, not yet tested on a real phone |
| Cutting chosen apps off the Internet, during focus sessions or until you stop (Android 10 and later) | Written, not yet tested on a real phone |
| Usage rules, habits | Not connected to the app |
| SOS | Not started |

**No site filter or app cut is complete.** Cutting an app takes its Internet away; it doesn't close it.

### Limits

- After a restart, a running session comes back paused. The time since the last save, at most about a minute on screen, is lost.
- Some manufacturers stop background apps, which can delay or prevent the end-of-session notification.
- Without permission to send notifications, or to set exact alarms on Android 12, the end of a session is not announced, or announced late. The app says so.
- The history stays on this device only: there is no backup or export, and uninstalling the app erases it.
- Site blocking only refuses the addresses of sites. An app or browser with its own encrypted DNS, an address already known (a site visited just before you block it, for instance) or another VPN gets around it.
- While apps are cut, the Internet may be slower and the battery drain faster. A cut app can still look up names and be pinged from, and finding devices on your Wi-Fi may not work.
- Screen reader use has not been checked yet.

See the [roadmap](docs/roadmap/roadmap.md) for what comes next.

## Principles

- **Private.** No account, ads, telemetry or server of ours. Nothing you visit is logged.
- **Honest.** The app says what it can't do. No filter catches everything.
- **Kind.** It encourages people and never shames or punishes them. There are no streaks to lose.
- **Yours.** It never tries to stop you from controlling your own device.

## Permissions

| Permission | Why |
| --- | --- |
| Notifications (Android 13 and later) | To say that a session has ended, or that protection stopped. Asked at the first session or activation; the app works without it |
| Exact alarms (Android 12 and later) | To say it on time. Granted by Android; on Android 12 you can remove it |
| Internet and network state | Protection only: to pass what you haven't blocked. Sites: the lookups, to your network's usual DNS servers. While apps are cut: the traffic of the other apps, to where they send it |
| Start at boot | Only to take up protection you had left on, and to pause a session that was running |
| Foreground service | To keep the filter running, with a visible notification |
| VPN, asked by Android when you turn protection on | To see the requests for site addresses, and all traffic while apps are cut, on the phone |

Details in [data and privacy](docs/privacy/data.md).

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
