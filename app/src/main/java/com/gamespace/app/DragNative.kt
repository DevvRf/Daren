package com.gamespace.app

/** JNI bridge loaded only inside the dedicated Shizuku Drag app_process. */
object DragNative {
    @JvmStatic external fun nativeRun(configPath: String): Int
    @JvmStatic external fun nativeStop()
    @JvmStatic external fun nativeStatus(): String
    @JvmStatic external fun nativeStatusCode(): Int
    @JvmStatic external fun nativePrepare()
}
