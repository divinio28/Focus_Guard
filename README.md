# FOCUS GUARD

[Français](README.fr.md)

> Take back control. One decision at a time.

FOCUS GUARD is a free and open-source app that helps you take back control of your attention and digital habits. It needs no account, has no server, and keeps your data on your device.

It is not a medical treatment and doesn't replace professional support.

<table>
<tr>
<td><img src="docs/images/en/home.png" width="200" alt="Home screen with a running session"></td>
<td><img src="docs/images/en/session.png" width="200" alt="A running focus session"></td>
<td><img src="docs/images/en/progress.png" width="200" alt="Progress over the last 7 days"></td>
<td><img src="docs/images/en/protection.png" width="200" alt="Protection active"></td>
</tr>
</table>

## How to use it

Start a session from “Focus”, follow your time in “Progress”, and turn on “Protection” to refuse the sites you list. The [user guide](docs/user-guide.md) explains every step, with pictures.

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
| Commitments: daily answer, 7 and 30 days, optional reminder, no streaks | Written, not yet tested on a real phone |
| App reminders: time spent per app, chosen hours, one calm reminder a day | Written, not yet tested on a real phone |
| SOS: guided breathing pause, messages, ideas, optional notes kept on the device | Written, not yet tested on a real phone |

**No site filter is complete.**

### Limits

- After a restart, a running session comes back paused. The time since the last save, at most about a minute on screen, is lost.
- Some manufacturers stop background apps, which can delay or prevent the end-of-session notification.
- Without permission to send notifications, or to set exact alarms on Android 12, the end of a session is not announced, or announced late. The app says so.
- The history stays on this device only: there is no backup or export, and uninstalling the app erases it.
- Site blocking only refuses the addresses of sites. An app or browser with its own encrypted DNS, an address already known (a site visited just before you block it, for instance) or another VPN gets around it.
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
| Usage access, granted in Android's settings | App reminders only, if you turn them on: how long the apps you chose are used |
| Internet and network state | Protection only: to pass the lookups you haven't blocked to your network's usual DNS servers |
| Start at boot | Only to take up protection you had left on, and to pause a session that was running |
| Foreground service | To keep the filter running, with a visible notification |
| VPN, asked by Android when you turn protection on | To see the requests for site addresses, on the phone |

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
