# Threat model

## What we protect

Focus habits, and later usage history, blocklists and SOS notes. They can reveal a lot about someone.

## From whom

| Threat | Answer |
| --- | --- |
| Another app on the device | Private app storage. The launcher activity is the only component we export. AndroidX adds a profile receiver that only system tools can call. |
| A cloud backup | Backup and transfer are turned off. |
| Damaged or modified stored data | The core validates it on every read and returns an error. Property tests cover arbitrary values. |
| A compromised dependency | Few dependencies, locked Rust versions, Gradle wrapper verified in CI. |
| A fake or altered APK | One signing key, a published certificate fingerprint and a SHA-256 checksum for each release. |
| Theft of the signing key | The key is only available to one approved job, which runs no build code. See the [release process](../release-process.md). |
| Someone holding the unlocked phone | Not covered yet. An app lock may be added with history. |

## What we don't do

We don't resist the device's owner. Protection is a tool people choose. Any mechanism that hides, blocks uninstallation or prevents settings changes is rejected, even if requested as "strict mode".

## Before domain filtering ships

- Tests for the DNS parser with malformed packets.
- A decision on whether to allow or block when the filter fails, shown clearly to the user.
- Blocklists with a compatible license and a verified origin.
- A review of the "active" state in every failure case.
