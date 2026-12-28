# JNA and the UniFFI bindings find classes, fields and methods by name at run time.
-dontwarn java.awt.**
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.focusguard.ffi.** { *; }
