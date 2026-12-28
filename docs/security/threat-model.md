# Threat model

## What we protect

Focus habits, and later usage history, blocklists and SOS notes. They can reveal a lot about someone.

## From whom

| Threat | Answer |
| --- | --- |
| Another app on the device | Private app storage. Only the launcher activity is exported. |
| A cloud backup | Backup and transfer are turned off. |
| Damaged or modified stored data | The core validates it on every read and returns an error. Property tests cover arbitrary values. |
| A compromised dependency | Few dependencies, locked Rust versions, Gradle wrapper verified in CI. |
| Someone holding the unlocked phone | Not covered yet. An app lock may be added with history. |

## What we don't do

We don't resist the device's owner. Protection is a tool people choose. Any mechanism that hides, blocks uninstallation or prevents settings changes is rejected, even if requested as "strict mode".

## Before domain filtering ships

- Tests for the DNS parser with malformed packets.
- A decision on whether to allow or block when the filter fails, shown clearly to the user.
- Blocklists with a compatible license and a verified origin.
- A review of the "active" state in every failure case.
