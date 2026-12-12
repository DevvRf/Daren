package com.gamespace.app

import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HONEST SCOPE: "Ping/Jitter/Packet Loss" here are all derived from real
 * TCP connect-time samples to a reliable host (8.8.8.8:53) — the same
 * technique PingMonitor uses. This is NOT a true ICMP ping (ICMP sockets
 * need root/raw-socket permission Android apps don't get), but it is a
 * genuine, repeated, real network round-trip measurement, not a
 * simulated number. The UI must always show these as approximations
 * ("~"), never claim ICMP-grade precision.
 *
 *  - ping: latest TCP connect time, ms
 *  - jitter: average absolute difference between consecutive samples
 *    over the last window — a real statistical measure of latency
 *    variance, computed from genuine samples
 *  - packetLoss: percentage of the last N connect attempts that
 *    timed out/failed — a real failure rate, not fabricated
 */
data class NetworkReading(
    val pingMs: Long?,
    val jitterMs: Long?,
    val packetLossPercent: Int,
    val quality: PingMonitor.PingQuality
)

class NetworkMonitor {

    private val running = AtomicBoolean(false)
    @Volatile private var generation = 0L
    @Volatile private var activeSocket: Socket? = null
    private var thread: Thread? = null

    private val history = ArrayDeque<Long?>() // null = failed sample
    private val windowSize = 10

    @Volatile
    private var latestReading = NetworkReading(null, null, 0, PingMonitor.PingQuality.UNKNOWN)

    @Synchronized
    fun start(intervalMs: Long = 2000L) {
        if (running.get() && thread?.isAlive == true) return
        val token = ++generation
        running.set(true)
        thread = Thread({
            try {
                while (running.get() && token == generation) {
                    val sample = measureOnce()
                    if (!running.get() || token != generation) break
                    synchronized(history) {
                        if (!running.get() || token != generation) return@synchronized
                        if (history.size >= windowSize) history.removeFirst()
                        history.addLast(sample)
                    }
                    if (running.get() && token == generation) latestReading = computeReading()
                    try {
                        Thread.sleep(intervalMs.coerceAtLeast(700L))
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                if (token == generation) {
                    running.set(false)
                    thread = null
                }
            }
        }, "GameSuite-NetworkTelemetry").apply {
            isDaemon = true
            thread = this
            start()
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        generation++
        val worker = thread
        thread = null
        try { activeSocket?.close() } catch (_: Exception) { }
        activeSocket = null
        worker?.interrupt()
        synchronized(history) { history.clear() }
        latestReading = NetworkReading(null, null, 0, PingMonitor.PingQuality.UNKNOWN)
    }

    fun latest(): NetworkReading = latestReading

    /** Recent successful TCP connect-time samples; failures remain reflected in packet loss. */
    fun history(): List<Long> = synchronized(history) { history.filterNotNull() }

    private fun measureOnce(): Long? {
        val socket = Socket()
        activeSocket = socket
        return try {
            val start = System.currentTimeMillis()
            socket.use { it.connect(InetSocketAddress("8.8.8.8", 53), 1500) }
            System.currentTimeMillis() - start
        } catch (_: Exception) {
            null
        } finally {
            if (activeSocket === socket) activeSocket = null
        }
    }

    private fun computeReading(): NetworkReading {
        val snapshot = synchronized(history) { history.toList() }
        if (snapshot.isEmpty()) return NetworkReading(null, null, 0, PingMonitor.PingQuality.UNKNOWN)

        val successes = snapshot.filterNotNull()
        val lossPercent = (((snapshot.size - successes.size).toDouble() / snapshot.size) * 100).toInt()

        val lastPing = successes.lastOrNull()

        val jitter = if (successes.size >= 2) {
            val diffs = successes.zipWithNext { a, b -> kotlin.math.abs(b - a) }
            diffs.average().toLong()
        } else null

        val quality = when {
            lastPing == null -> PingMonitor.PingQuality.UNKNOWN
            lastPing < 80 -> PingMonitor.PingQuality.GOOD
            lastPing < 180 -> PingMonitor.PingQuality.OK
            else -> PingMonitor.PingQuality.BAD
        }

        return NetworkReading(lastPing, jitter, lossPercent, quality)
    }
}
