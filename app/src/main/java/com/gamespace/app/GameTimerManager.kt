package com.gamespace.app

/**
 * Counts total real play time for the current session, same mechanism as
 * StopwatchManager but semantically separate (auto-starts with the
 * overlay session, meant to answer "how long have I been playing").
 */
class GameTimerManager {
    private val stopwatch = StopwatchManager()

    fun startSession() = stopwatch.start()
    fun endSession() = stopwatch.pause()
    fun resetSession() = stopwatch.reset()
    fun elapsedMs(): Long = stopwatch.elapsedMs()
    fun formatted(): String = stopwatch.formatted()
}
