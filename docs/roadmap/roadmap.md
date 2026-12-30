# Roadmap

There are no dates. A milestone is finished when its features work, are tested and exist in French and English.

## 1. Foundation (in progress)

- [x] Rust workspace, domain models, structured errors, tests
- [x] UniFFI interface, called from Kotlin in tests
- [x] Focus session logic: start, pause, resume, end, restore
- [x] French and English interface texts and documents
- [x] CI configuration
- [x] Release workflow and process, not yet run on GitHub
- [x] First full Android build with the SDK
- [ ] First run on a device: session, rotation, language change, TalkBack, large text
- [ ] Signing key, protected environment and first test release

## 2. Useful focus sessions

- [x] Focus history stored locally with Room, and a way to delete it
- [x] Daily focus time and weekly summary (`focus-analytics`)
- [x] Notification at the end of a session
- [x] Short introduction on first launch
- [x] Keep the current session after the app is swiped away or the phone restarts, detecting a restart with `Settings.Global.BOOT_COUNT`
- [ ] Test this milestone on a real phone. **Required before any beta.**

## First trial on a real phone

The owner installed the debug APK built from `main` on their phone and reports that protection turns on and really blocks sites, adult ones included, and that the rest works. They are keeping it in normal use. **How long it holds and what it costs in battery are still to be confirmed**, so the two tests marked "required before any beta" stay open.

## 3. SOS and habits

- [x] SOS on the home screen: guided pause, breathing, supportive messages, activity ideas, optional private note
- [x] Commitments and progress without streaks (`focus-habits`), with an optional daily reminder

## 4. Domain protection

- [x] Local DNS filter with `VpnService` (`focus-protection`)
- [x] User's own block and allow lists
- [x] Import of a personal list from a file, without network
- [x] Adult-domain lists with a compatible license
- [x] Honest status and diagnostics

## 5. Usage awareness

- [ ] Usage access, explained before it is requested
- [ ] User-defined rules and reminders (`focus-rules`)
- [ ] Network cut for chosen apps (from Android 10). **Put off:** written, but not in the app. In two emulator runs, the relay it needs stopped answering and cut the whole device off the Internet, without falling back on its own. Offered again only once the cause is proven, a test fails without the fix, and 200 cycles pass on each Android version.
- [ ] Test protection on a real phone. **Required before any beta.**

### Next batch: a pause when an app opens, and usage reminders

Not started: study first, then code.

- A pause screen when a chosen app opens, during a session, during a time range or after a time limit.
- Permissions: usage access and display over other apps. Each is explained before it is requested, only if the user turns the feature on, and can be refused without losing anything else.
- The screen always offers: go back to the home screen, breathe for a minute, open anyway.
- Never on the phone, text messages, emergencies, settings or FOCUS GUARD.
- No `AccessibilityService`. No screen content is read. Nothing is sent.
- Watching runs only while the feature is on, with a visible notification.
- Reminders based on the time spent, with `focus-rules`.

To study before any code: reliability from Android 8 to 16, manufacturer layers such as Xiaomi's, battery use and Google Play rules.

## Public versions

- **`v0.1.0-beta.2`** (`versionCode` 2): the first public version, a trial one.
- **`v0.1.0`**, once:
  - [ ] at least one week of public use with no loss of the Internet and no loss of data;
  - [ ] no critical defect is open.
- **`v1.0.0`**, once:
  - [ ] trials succeeded on at least five phones of three makers, Samsung and Xiaomi among them;
  - [ ] on Android 10 to 16;
  - [ ] with TalkBack;
  - [ ] an update was tested without loss of data.

## Later

- Malagasy
- Windows, Linux and macOS, each with its own adapter
