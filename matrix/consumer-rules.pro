# The Matrix SDK's Kotlin bindings call the native library through JNA, which finds classes, fields and methods by
# name: never rename or remove them, whatever the app's -repackageclasses says. Neither AAR ships rules of its own.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class org.matrix.rustcomponents.sdk.** { *; }
-keep class uniffi.** { *; }
# JNA's desktop helpers (Native$AWT) name java.awt, which Android does not have; nothing on Android calls them.
-dontwarn java.awt.**
