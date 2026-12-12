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
    private var thread: Thread? = null

    private val history = ArrayDeque<Long?>() // null = failed sample
    private val windowSize = 10

    @Volatile
    private var latestReading = NetworkReading(null, null, 0, PingMonitor.PingQuality.UNKNOWN)

    fun start(intervalMs: Long = 2000L) {
        if (running.get()) return
        running.set(true)
        thread = Thread {
            while (running.get()) {
                val sample = measureOnce()
                synchronized(history) {
                    if (history.size >= windowSize) history.removeFirst()
                    history.addLast(sample)
                }
                latestReading = computeReading()
                try {
                    Thread.sleep(intervalMs)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }

    fun latest(): NetworkReading = latestReading

    /** Recent successful TCP connect-time samples; failures remain reflected in packet loss. */
    fun history(): List<Long> = synchronized(history) { history.filterNotNull() }

    private fun measureOnce(): Long? {
        return try {
            val start = System.currentTimeMillis()
            Socket().use { it.connect(InetSocketAddress("8.8.8.8", 53), 1500) }
            System.currentTimeMillis() - start
        } catch (e: Exception) {
            null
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
