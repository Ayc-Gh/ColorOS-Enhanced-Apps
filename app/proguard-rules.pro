-keep class io.github.oshin.windowcapture.MainHook { *; }
-keep class io.github.oshin.windowcapture.AirGestureEntry { *; }
-keep class io.github.oshin.windowcapture.NetworkEntry { *; }
-keep class io.github.oshin.windowcapture.AimemoryEntry { *; }
-keep class io.github.oshin.windowcapture.GalleryEntry { *; }
-keep class io.github.oshin.windowcapture.CameraInspirationEntry { *; }
-keep class io.github.oshin.x7ucamera.CameraModule { *; }
-keep class io.github.oshin.windowcapture.SoundEntry { *; }
-keep class io.github.oshin.windowcapture.KeyboardBlurEntry { *; }
-keep class io.github.oshin.windowcapture.SoundPolicyRoot { *; }
-keep class io.github.oshin.windowcapture.Config { *; }
-keep class com.op.aod.enhance.ModuleEntry { *; }
# TrafficMonitor also packages Kotlin. R8 otherwise changes the host parameter
# name in NetworkPolicy.optionsQuery to the module's local obfuscated name.
-keepnames class kotlin.coroutines.jvm.internal.ContinuationImpl
-dontwarn io.github.libxposed.annotation.**
