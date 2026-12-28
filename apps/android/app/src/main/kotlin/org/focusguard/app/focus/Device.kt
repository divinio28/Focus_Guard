package org.focusguard.app.focus

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.time.LocalDate
import java.util.UUID

/** What a session needs to know about the phone. Tests set each value by hand. */
class Device(
    /** Monotonic: keeps counting during sleep and ignores wall-clock changes. */
    val clock: () -> Long,
    val wallClock: () -> Long,
    /** Days since 1970-01-01 in the local calendar. */
    val today: () -> Int,
    /** Changes at every restart, when [clock] starts again from zero. */
    val bootCount: () -> Int,
    val newId: () -> String = { UUID.randomUUID().toString() },
)

fun androidDevice(context: Context): Device {
    val resolver = context.applicationContext.contentResolver
    return Device(
        clock = SystemClock::elapsedRealtime,
        wallClock = System::currentTimeMillis,
        today = { LocalDate.now().toEpochDay().toInt() },
        bootCount = { Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0) },
    )
}
