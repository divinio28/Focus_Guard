import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val workspaceDir = rootDir.resolve("../..").canonicalFile
val bindingsDir = layout.buildDirectory.dir("generated/uniffi/kotlin")
val nativeLibsDir = layout.buildDirectory.dir("generated/rustJniLibs")
val hostLibName: String = System.mapLibraryName("focus_ffi")
val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")

android {
    namespace = "org.focusguard.engine"
    compileSdk = libs.versions.compileSdk.get().toInt()
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("main") {
        kotlin.srcDir(bindingsDir.get().asFile)
        jniLibs.srcDir(nativeLibsDir.get().asFile)
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// Cargo tracks its own inputs, so these tasks always run and let it decide.

val buildHostRust by tasks.registering(Exec::class) {
    description = "Builds focus-ffi for this computer, for binding generation and unit tests."
    workingDir = workspaceDir
    commandLine("cargo", "build", "--locked", "-p", "focus-ffi")
}

val generateBindings by tasks.registering(Exec::class) {
    description = "Generates the Kotlin bindings from the compiled library."
    dependsOn(buildHostRust)
    workingDir = workspaceDir
    commandLine(
        "cargo", "run", "--locked", "--quiet", "-p", "focus-ffi", "--features", "bindgen",
        "--bin", "uniffi-bindgen", "--", "generate", "target/debug/$hostLibName",
        "--language", "kotlin", "--no-format",
        "--out-dir", bindingsDir.get().asFile.path,
    )
}

val buildAndroidRust by tasks.registering(Exec::class) {
    description = "Cross-compiles focus-ffi for Android with cargo-ndk."
    workingDir = workspaceDir
    // AGP knows where the pinned NDK is, so cargo-ndk does not have to guess.
    environment(
        "ANDROID_NDK_HOME",
        androidComponents.sdkComponents.ndkDirectory.get().asFile.path,
    )
    commandLine(
        listOf("cargo", "ndk") +
            abis.flatMap { listOf("-t", it) } +
            listOf(
                "-P", libs.versions.minSdk.get(),
                "-o", nativeLibsDir.get().asFile.path,
                "build", "--release", "--locked", "-p", "focus-ffi",
            ),
    )
}

tasks.named("preBuild") { dependsOn(generateBindings) }

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }
    .configureEach { dependsOn(buildAndroidRust) }

tasks.withType<Test>().configureEach {
    dependsOn(buildHostRust)
    systemProperty("jna.library.path", workspaceDir.resolve("target/debug").path)
}

dependencies {
    // The AAR carries JNA's native code for Android, the JAR the one for this computer.
    implementation(libs.jna) { artifact { type = "aar" } }
    testImplementation(libs.jna)
    testImplementation(libs.junit)
}
