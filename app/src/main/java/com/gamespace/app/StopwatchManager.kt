package com.gamespace.app

import android.os.SystemClock

/**
 * A real elapsed-time stopwatch — backed by SystemClock.elapsedRealtime(),
 * survives pause/resume correctly by tracking accumulated time, not a
 * static/fake counter.
 */
class StopwatchManager {
    private var startedAt: Long? = null
    private var accumulatedMs: Long = 0L

    fun isRunning(): Boolean = startedAt != null

    fun start() {
        if (startedAt == null) startedAt = SystemClock.elapsedRealtime()
    }

    fun pause() {
        startedAt?.let {
            accumulatedMs += SystemClock.elapsedRealtime() - it
            startedAt = null
        }
    }

    fun reset() {
        startedAt = null
        accumulatedMs = 0L
    }

    fun elapsedMs(): Long {
        val running = startedAt
        return if (running != null) accumulatedMs + (SystemClock.elapsedRealtime() - running) else accumulatedMs
    }

    fun formatted(): String {
        val totalSeconds = elapsedMs() / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
