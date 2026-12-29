# Architecture

## The path of a focus session

```text
FocusScreen (Compose)
  → FocusSessionController        apps/android/app, plain Kotlin
    → FocusSessionEngine          platforms/android/engine, Kotlin types
      → generated bindings        UniFFI and JNA
        → focus-ffi               validates input, maps errors
          → focus-core            FocusSession
```

The result comes back the same way as a `FocusSnapshot`, and Compose draws it.

## Who does what

| Part | Responsibility | Must not |
| --- | --- | --- |
| `focus-core` | Sessions, goals, usage events, protection states | Read a clock, store data, contain user-facing text |
| `focus-rules` | Evaluate rules the user wrote | Claim to predict behavior |
| `focus-protection` | Decide whether to block a domain, read and answer DNS packets | Touch the network |
| `focus-habits` | Progress without streaks | Treat a missing day as a failure |
| `focus-analytics` | Daily and weekly focus totals | Know which apps or sites were used |
| `focus-ffi` | Stable, validated interface for platforms | Contain domain logic |
| `platforms/android/engine` | Turn bindings into ordinary Kotlin types | Expose generated types to the app |
| `apps/android/app` | Screens, translations, Android lifecycle | Reimplement core logic |

`focus-core`, `focus-analytics`, `focus-protection` and `focus-ffi` are connected to the app. The other crates are tested but not used yet.

## Time

The core never reads a clock. The caller passes milliseconds from one monotonic clock, `SystemClock.elapsedRealtime()` on Android. It keeps counting during sleep and ignores changes to the date.

Elapsed time is computed from timestamps, not counted by a timer. If Android freezes the app, the next refresh is still right.

That clock restarts at zero after a reboot, so a session doesn't survive one. The core reports `ClockWentBackwards`, and the app offers to start again.

## Errors

Rust returns structured codes such as `DurationOutOfRange { min_ms, max_ms }`. The engine turns them into `FocusFailure`. `failureMessage` in `FocusScreen.kt` is the only place that turns them into French or English text.

## Languages

`values/` holds English and `values-fr/` holds French. Android falls back to `values/` for unsupported languages, but the project wants French there. So `resolveLocale` always picks the locale explicitly:

1. the user's choice in the settings, if there is one;
2. otherwise, the first system language that is French or English;
3. otherwise, French.

A matching system locale keeps its region, so `fr-MG` or `en-GB` formats stay in place.

To add Malagasy: create `values-mg/strings.xml`, add `mg` to `AppLanguage` and `supportedLanguages`, and extend `scripts/check_i18n.py`.

## Other platforms

The crates don't depend on Android. A desktop version would add its own adapter in `platforms/` and its own app in `apps/`. None exists today.

See also: [decisions](decisions.md), [Android limits](android-limits.md), [design system](design-system.md).
