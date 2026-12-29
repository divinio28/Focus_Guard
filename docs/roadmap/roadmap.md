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

## 3. SOS and habits

- [ ] SOS on the home screen: guided pause, breathing, supportive messages
- [ ] Commitments and progress without streaks (`focus-habits`)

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

## Later

- Malagasy
- Windows, Linux and macOS, each with its own adapter
