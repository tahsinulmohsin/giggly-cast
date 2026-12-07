# --- JNI bridge -------------------------------------------------------------
# Native code looks these classes/methods up by name (RegisterNatives + callbacks
# from the AirPlay engine thread). R8 must not rename or remove them.
-keep class io.github.gigglycast.nativebridge.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Strip verbose/debug logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# The native engine calls AirPlayEngine.Listener methods by name on whatever object
# implements it (AirPlaySession), so implementations keep their method names too.
-keep class * implements io.github.gigglycast.nativebridge.AirPlayEngine$Listener { *; }
