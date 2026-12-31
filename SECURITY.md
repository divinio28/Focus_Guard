# Security policy

[Français](SECURITY.fr.md)

## Report a vulnerability

Please don't open a public issue. On the GitHub repository, go to **Security**, then **Report a vulnerability**. Only the maintainers can see the report. You can write in English or French.

Describe what an attacker could do, the steps to reproduce it, and the version concerned. Leave out personal data.

## Supported versions

The only public version is 0.1.0-beta.2, a trial version. Fixes are made on the latest code and ship in the next version.

## What counts as a vulnerability

- Data leaving the device, or becoming readable by another app.
- The app showing that protection is active when it isn't.
- A stored or received value that crashes the app or corrupts data.
- A permission used for something other than its stated purpose.

## What does not

FOCUS GUARD doesn't try to resist the person who owns the device. Being able to turn off protection, uninstall the app or clear its data is intended. A site missing from a blocklist is a normal issue, not a vulnerability.

The [threat model](docs/security/threat-model.md) explains these choices.
