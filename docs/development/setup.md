# Development setup

## Requirements

| Tool | Version |
| --- | --- |
| Rust | Latest stable, through [rustup](https://rustup.rs) |
| JDK | 17 |
| Android SDK platform | 36 |
| Android NDK | 28.2.13676358 |
| `cargo-ndk` | 4.1.2 |

Android and library versions are set in `apps/android/gradle/libs.versions.toml`.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
sdkmanager "platforms;android-36" "ndk;28.2.13676358"
```

Gradle finds the SDK through `ANDROID_HOME`, or through `sdk.dir` in `apps/android/local.properties`.

## Rust

```sh
cargo test --workspace
cargo clippy --workspace --all-targets --all-features -- -D warnings
```

## Android

Open `apps/android` in Android Studio, or run:

```sh
cd apps/android
./gradlew :engine:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:installDebug
```

Gradle builds the Rust library and generates the Kotlin bindings by itself. If Android Studio can't find `cargo`, start it from a terminal.

## Without the Android SDK

`scripts/check-kotlin-host.sh` runs the same Kotlin tests against the real Rust library on Linux or macOS. It doesn't compile the interface. Its header lists what it needs.
