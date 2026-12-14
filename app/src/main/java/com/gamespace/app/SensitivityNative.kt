package com.gamespace.app

/** JNI bridge loaded only inside the Shizuku shell app_process. */
object SensitivityNative {
    @JvmStatic external fun nativeRun(configPath: String): Int
    @JvmStatic external fun nativeStop()
    @JvmStatic external fun nativeStatus(): String
    @JvmStatic external fun nativeStatusCode(): Int
    @JvmStatic external fun nativePrepare()
    @JvmStatic external fun nativeMacroStart(
        triggerId: String, x: Int, y: Int, intervalMs: Int, durationMs: Int
    ): Boolean
    @JvmStatic external fun nativeMacroStop(triggerId: String): Boolean
    @JvmStatic external fun nativeMacroStopAll(): Boolean
}
