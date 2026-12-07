package io.github.gigglycast.nativebridge

import android.util.Log

/**
 * Loads `libgigglycast.so` and reports what was built. The AirPlay engine's own entry points
 * live in [AirPlayEngine]. Kept in its own package so the ProGuard keep rule stays narrow.
 */
object NativeBridge {
    private const val TAG = "NativeBridge"

    @Volatile
    private var loaded = false

    /** Loads the native library once. Returns the engine description on success. */
    @Synchronized
    fun load(): Result<String> = runCatching {
        if (!loaded) {
            System.loadLibrary("gigglycast")
            loaded = true
            Log.i(TAG, "Native library loaded: ${nativeVersion()} (${nativeAbi()})")
        }
        "${nativeVersion()} (${nativeAbi()})"
    }

    /** Library version string baked in at compile time. */
    @JvmStatic
    private external fun nativeVersion(): String

    /** ABI the .so was compiled for, as seen by the compiler (should be "armeabi-v7a+neon"). */
    @JvmStatic
    private external fun nativeAbi(): String
}
