# Contributing to FOCUS GUARD

[Français](CONTRIBUTING.fr.md)

Thank you for your help. Issues, pull requests and reviews are welcome in English or French.

## Before you start

- For anything larger than a small fix, open an issue first so we can agree on the approach.
- Set up your computer with the [setup guide](docs/development/setup.md).
- Read the [architecture overview](docs/architecture/overview.md) to find where a change belongs.

## Rules for code

- Rust crates stay platform-independent. They never read the clock, use Android APIs or contain text meant for users.
- The interface never claims something the app doesn't do. A feature that isn't built is described as unavailable, without controls that do nothing.
- A new dependency or Android permission needs a reason in the pull request.
- Code that affects security or privacy needs tests.
- Prefer the simplest code that works. Add an abstraction when a second use needs it.
- No emoji anywhere: code, app texts, notifications, documents, commits, branches, tags, pull requests, issues and release notes. Use words, or the app's vector icons. The CI checks the files.

## Languages

Every text users see exists in French and English, in the same pull request. If you only speak one of the two, say so and someone will help with the other. The [translation guide](docs/development/translation.md) covers tone and vocabulary.

`README`, `CONTRIBUTING` and `SECURITY` also exist in both languages. Update both versions together. If users will notice your change, add it to `CHANGELOG.md` in both languages.

## Before you open a pull request

```sh
cargo fmt --all --check
cargo clippy --workspace --all-targets --all-features -- -D warnings
cargo test --workspace
python3 scripts/check_i18n.py
python3 scripts/check_no_emoji.py
cd apps/android && ./gradlew :engine:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

Report only the checks you really ran. If one couldn't run on your computer, say which.

## License of contributions

Contributions are published under the [GNU AGPL 3.0](LICENSE), like the rest of the project.
