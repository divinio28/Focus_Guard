package org.focusguard.app

import org.focusguard.app.ui.screens.IntroStore
import org.robolectric.RuntimeEnvironment

/** The introduction and the question about notifications would cover the screens under test. */
fun pastFirstLaunch() {
    val context = RuntimeEnvironment.getApplication()
    IntroStore(context).seen = true
    context.getSharedPreferences("notifications", 0).edit().putBoolean("asked", true).apply()
}
