import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Cutting apps off the Internet is put off: its relay once stopped answering, which cut the
// whole device off. Without -Pfocusguard.appCut=true, nothing in the app can start it.
val appCut = providers.gradleProperty("focusguard.appCut").orNull == "true"

android {
    namespace = "org.focusguard.app"
    compileSdk = libs.versions.compileSdk.get().toInt()
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        // Never change this: Android would treat a new one as a different app.
        applicationId = "io.github.divinio28.focusguard"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // docs/release-process.md explains when to change these two.
        versionCode = 1
        versionName = "0.1.0-beta.1"
        buildConfigField("boolean", "APP_CUT", "$appCut")
        ndk {
            // JNA's AAR contains more ABIs than the Rust library is built for.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        debug {
            // Lets testers keep the official app installed next to a debug build.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Left unsigned on purpose: the release workflow signs the finished APK in a
            // separate job, so signing keys never share a machine with build code.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    bundle {
        // Users can pick a language their device does not use, so ship both to everyone.
        language { enableSplit = false }
    }

    // The migration test reads the exported database schemas. Debug builds only.
    sourceSets.getByName("debug").assets.srcDir("$projectDir/schemas")

    // Only a build that can cut apps asks to see which apps are installed.
    if (appCut) sourceSets.getByName("debug").manifest.srcFile("src/appCut/AndroidManifest.xml")

    // Robolectric reads the manifest and resources to start the activity on the JVM.
    testOptions {
        unitTests { isIncludeAndroidResources = true }
    }

    lint {
        abortOnError = true
        error += listOf("MissingTranslation", "ExtraTranslation", "HardcodedText")
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// Each database version is written here and committed, to test migrations from it.
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

tasks.withType<Test>().configureEach {
    dependsOn(":engine:buildHostRust")
    systemProperty("jna.library.path", rootDir.resolve("../../target/debug").canonicalPath)
}

dependencies {
    implementation(project(":engine"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.jna)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.androidx.room.testing)
}
