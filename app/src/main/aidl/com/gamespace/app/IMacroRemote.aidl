package com.gamespace.app;

/** Binder contract used only by Shizuku's privileged Macro UserService. */
interface IMacroRemote {
    /** Reserved Shizuku UserService shutdown transaction. */
    void destroy() = 16777114;
    String getRuntimeInfo();
    String discoverTouchDevices();
    String startRecording(String devicePath, int minX, int maxX, int minY, int maxY);
    int consumeRecordingCommand();
    String stopRecording();
    String startPlayback(String macroJson, int screenWidth, int screenHeight,
                         float speed, int repeatCount, long loopDelayMs);
    void pausePlayback();
    void resumePlayback();
    void stopPlayback();
    boolean isRecording();
    boolean isPlaying();
    boolean isPaused();
    String getLastPlaybackError();
}
