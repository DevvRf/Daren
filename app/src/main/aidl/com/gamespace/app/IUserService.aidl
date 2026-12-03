package com.gamespace.app;

/** Shizuku shell-side operations used by Game Suite. */
interface IUserService {
    /** Returns READY:<uid>:<pid> only when the remote privileged process is alive. */
    String getServiceStatus();
    String exec(String command);
    String prepareDrag(
        long sessionId,
        float startX,
        float startY,
        float bubbleLeft,
        float bubbleTop,
        float bubbleRight,
        float bubbleBottom,
        int displayWidth,
        int displayHeight,
        int displayRotation
    );
    String startPreparedDrag(long sessionId, float endY, int durationMs);
    String getDragState(long sessionId);
    String stopDrag(long sessionId);
    void destroy();
}
