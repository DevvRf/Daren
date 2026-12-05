package com.gamespace.app;

/** Binder contract used only by Shizuku's privileged Macro UserService. */
interface IMacroRemote {
    /** Reserved Shizuku UserService shutdown transaction. */
    void destroy() = 16777114;
    String getRuntimeInfo() = 1;
    String discoverTouchDevices() = 2;
    String startRecording(String devicePath, int minX, int maxX, int minY, int maxY) = 3;
    int consumeRecordingCommand() = 4;
    String stopRecording() = 5;
    String startPlayback(String macroJson, int screenWidth, int screenHeight,
                         float speed, int repeatCount, long loopDelayMs) = 6;
    void pausePlayback() = 7;
    void resumePlayback() = 8;
    void stopPlayback() = 9;
    boolean isRecording() = 10;
    boolean isPlaying() = 11;
    boolean isPaused() = 12;
    String getLastPlaybackError() = 13;
}
