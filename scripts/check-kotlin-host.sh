#!/usr/bin/env bash
# Runs the Kotlin unit tests against the real Rust library without the Android SDK.
#
# Gradle runs the same tests (see docs/development/setup.md). This is for machines
# where the SDK is missing. It covers the engine adapter and the plain Kotlin part
# of the app. It does not compile the Compose UI.
#
# Needs: cargo, java, and these variables:
#   KOTLIN_HOME  unpacked kotlin-compiler release
#   TEST_JARS    colon-separated jna, junit 4 and hamcrest jars
set -euo pipefail
cd "$(dirname "$0")/.."
: "${KOTLIN_HOME:?set KOTLIN_HOME}" "${TEST_JARS:?set TEST_JARS}"

out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
app=apps/android/app/src
engine=platforms/android/engine/src
pkg=kotlin/org/focusguard

case "$(uname -s)" in
    Darwin) lib=libfocus_ffi.dylib ;;
    *) lib=libfocus_ffi.so ;;
esac

cargo build --locked --quiet -p focus-ffi
cargo run --locked --quiet -p focus-ffi --features bindgen --bin uniffi-bindgen -- \
    generate "target/debug/$lib" --language kotlin --no-format --out-dir "$out/bindings"

classpath="$TEST_JARS:$KOTLIN_HOME/lib/kotlinx-coroutines-core-jvm.jar"
sources=(
    "$out/bindings"
    "$engine/main/kotlin" "$engine/test/kotlin"
    "$app/main/$pkg/app/focus/FocusSessionController.kt"
    "$app/main/$pkg/app/focus/TimeFormat.kt"
    "$app/main/$pkg/app/language/AppLanguage.kt"
    # Tests of the activity need Android and only run with Gradle.
    "$app/test/$pkg/app/focus"
    "$app/test/$pkg/app/language"
)
"$KOTLIN_HOME/bin/kotlinc" -nowarn -jvm-target 17 -module-name focus-guard \
    -cp "$classpath" -d "$out/classes" "${sources[@]}"

tests=$(cd "$out/classes" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
# shellcheck disable=SC2086 # One argument per test class.
java -Djna.library.path=target/debug \
    -cp "$out/classes:$classpath:$KOTLIN_HOME/lib/kotlin-stdlib.jar" \
    org.junit.runner.JUnitCore $tests
