package com.gamespace.app

/** JNI bridge loaded only inside the Shizuku shell app_process. */
object SensitivityNative {
    @JvmStatic external fun nativeRun(configPath: String): Int
    @JvmStatic external fun nativeStop()
    @JvmStatic external fun nativeStatus(): String
    @JvmStatic external fun nativeStatusCode(): Int
    @JvmStatic external fun nativePrepare()
}
