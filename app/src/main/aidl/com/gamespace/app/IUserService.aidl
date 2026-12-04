package com.gamespace.app;

/** Shizuku shell-side operations used by Game Suite. */
interface IUserService {
    // Shizuku memanggil transaksi 16777115 (= 16777114 + FIRST_CALL_TRANSACTION)
    // untuk mematikan proses UserService. Wajib persis begini, dan kalau satu
    // method diberi id, SEMUA method harus diberi id.
    void destroy() = 16777114;

    String exec(String command) = 1;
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
    ) = 2;
    String startPreparedDrag(long sessionId, float endY, int durationMs) = 3;
    String getDragState(long sessionId) = 4;
    String stopDrag(long sessionId) = 5;
}
