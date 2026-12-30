# Release process

A successful build is not a validated release. An APK is official only once it has passed every check below and a maintainer has published it on GitHub Releases.

## Build variants

| Variant | Purpose | Signed with |
| --- | --- | --- |
| Debug | Development and testing. Installs separately as `io.github.divinio28.focusguard.debug` | Local debug key |
| Release | Public distribution. Optimized with R8 | Project key, by the release workflow only |

## One-time setup

1. **Keep the application ID.** It is `io.github.divinio28.focusguard` and can never change after the first release. The Kotlin packages stay `org.focusguard.app`.
2. **Create the signing key** on a trusted computer, outside the repository:

   ```sh
   keytool -genkeypair -keystore focus-guard-release.p12 -storetype PKCS12 \
     -alias focus-guard -keyalg RSA -keysize 4096 -validity 10000
   ```

   A PKCS12 keystore uses the same password for the store and the key.
3. **Back it up** in two separate, encrypted places, with the password stored apart. Sign every update with this same key: Android refuses an update signed with another one. If the key is lost, nobody can update the app they installed.
4. **Publish the certificate fingerprint.** Copy the SHA-256 shown by the command below into `releases/signing-certificate.sha256` and commit it. It is public information. Releases fail until this file exists.

   ```sh
   keytool -list -v -keystore focus-guard-release.p12 -alias focus-guard
   ```

5. **Create the `release-signing` environment** in the repository's settings. Require a reviewer, allow only `v*` tags, and add these environment secrets:

   | Secret | Value |
   | --- | --- |
   | `RELEASE_KEYSTORE_BASE64` | Output of `base64 -w0 focus-guard-release.p12` |
   | `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
   | `RELEASE_KEY_ALIAS` | `focus-guard` |
   | `RELEASE_KEY_PASSWORD` | Same as the keystore password |

   Set the secrets with `gh secret set`. On Windows, `keytool` is in the JDK's `bin` folder, and this stores the keystore without printing it. Run it in PowerShell from the keystore's folder, and replace `OWNER/REPOSITORY`:

   ```powershell
   gh secret set RELEASE_KEYSTORE_BASE64 --env release-signing --repo OWNER/REPOSITORY `
     --body ([Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\focus-guard-release.p12")))
   ```

   Pass the value with `--body`: a PowerShell pipe (`|`) adds a CRLF line ending to it. Do not copy the value through Notepad or a file opened in it, which can add line endings or cut the text. For the three other secrets, leave out `--body` and type the value when `gh` asks.

6. **Protect `v*` tags** with a ruleset, so that only maintainers can create them.

If you create the environment without a reviewer, the signing job runs without asking. The release still stays a draft.

## Version numbers

`MAJOR.MINOR.PATCH`, following [Semantic Versioning](https://semver.org): incompatible changes, new compatible features, bug fixes. Test versions look like `1.2.0-beta.1`.

`versionCode` increases by at least one with every release, including test versions. Android uses it to order updates.

## What each version has to prove

The first public version is `v0.1.0-beta.2`, with `versionCode` 2. These come later, and only once their conditions are met:

| Version | Conditions |
| --- | --- |
| `v0.1.0` | At least one week of public use with no loss of the Internet and no loss of data, and no open critical defect |
| `v1.0.0` | Successful trials on at least five phones of three makers, Samsung and Xiaomi among them, on Android 10 to 16, with TalkBack, and an update tested without loss of data |

## The first public releases

No telemetry: the number of downloads comes from GitHub alone.

1. **`v0.1.0-beta.2`** (`versionCode` 2) is prepared once the features are finished, the network diagnosis seen on a real phone is settled, and the maintainer's own trial has succeeded. The maintainer approves the signature and clicks "Publish release".
2. **For at least one week after publication:**
   - a "Report a problem" page is linked from the README and the user guide, in French and in English, with a link to the GitHub forms and to the "Copy this summary" button of the diagnosis;
   - each defect is classed as critical, major or minor. A loss of the Internet, a loss of data, or protection shown as active when it is not, is **always critical**;
   - each critical defect leads to a new beta (`beta.3` with `versionCode` 3, and so on), and the week starts again.
3. **`v0.1.0`**, with a higher `versionCode`, is prepared only if:
   - a full week has passed with no loss of the Internet and no loss of data;
   - no critical defect is open;
   - an update from the last beta keeps the history, the lists and the settings;
   - the maintainer has tried it again on their phone.

   The maintainer then gets a summary: downloads, problems reported, fixed and remaining. They approve and publish it themselves.

## Release steps

1. In a pull request, update `versionName` and `versionCode` in `apps/android/app/build.gradle.kts` and `version` in `Cargo.toml`. Run `cargo check` to update `Cargo.lock`.
2. In `CHANGELOG.md`, rename `[Unreleased]` to `[X.Y.Z] - YYYY-MM-DD`, with entries in both languages, and add a new empty `[Unreleased]`.
3. After the merge, tag the commit and push the tag: `git tag -a vX.Y.Z -m "vX.Y.Z" && git push origin vX.Y.Z`.
4. Approve the signing job when GitHub asks.
5. The workflow tests, builds, signs and verifies the APK, tries it on two emulators, and prepares a **draft** release.
6. Download the APK from the draft and complete the manual checks below.
7. Fill in the validation section of the draft with the device, Android version and tester. Publish only if every box is checked.
8. Update `releases/README.md` for the first release, then announce it with the [bilingual template](community/announcement-template.md).

If a check fails, delete the draft, fix the problem and release a new version number. Never move a tag that was used for a build.

## Validation

| Requirement | How it is checked |
| --- | --- |
| Android project compiles | Workflow |
| Rust compiles for every architecture | Workflow, then confirmed inside the APK |
| Rust and Kotlin tests pass | Workflow |
| APK installs and the app launches | Workflow on API 26 and 35, then manual |
| Core functions work | Workflow for a session and a language change, then manual |
| Permissions and privacy | Workflow compares permissions with an allowlist, then manual |
| No critical defect | Workflow looks for crashes. The maintainer decides |
| Signature | Workflow compares the certificate with the published fingerprint |
| Version and changelog | Workflow |

### Manual checks on a real device

- [ ] Install over the previous official version. The language choice is kept.
- [ ] Complete a one-minute session, with the screen off for part of it.
- [ ] Pause, resume and end a session early.
- [ ] Rotate the screen and change the language during a session. The session continues.
- [ ] Read every screen in French and in English, with the largest text size.
- [ ] Use the app with TalkBack.
- [ ] In Android's settings, the app requests only the permissions documented in [data and privacy](privacy/data.md).
- [ ] The app describes accurately what it does and doesn't do.

## If the signing key is exposed

Delete the secrets, stop releasing, and tell users publicly in both languages. Someone holding the key can sign an APK that Android accepts as an update. Prepare the move to a new key with APK key rotation before the next release.
