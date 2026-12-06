package com.gamespace.app

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Short-lived raw touchscreen monitor for a single active Drag hold.
 * Coordinates are consumed in memory only; nothing is logged or persisted.
 */
internal object TouchscreenInputMonitor {

    data class Device(
        val binary: String,
        val path: String,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val initialX: Int?,
        val initialY: Int?,
        val hasTrackingId: Boolean,
        val hasTouchButton: Boolean
    )

    data class BubbleBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val displayWidth: Int,
        val displayHeight: Int,
        val rotation: Int
    ) {
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
        val radius: Float get() = (minOf(right - left, bottom - top) / 2f - 6f).coerceAtLeast(1f)

        fun isValid(): Boolean =
            right > left && bottom > top && displayWidth > 0 && displayHeight > 0

        fun containsScreenPoint(x: Float, y: Float): Boolean {
            val dx = x - centerX
            val dy = y - centerY
            return dx * dx + dy * dy <= radius * radius
        }
    }

    data class ParsedEvent(
        val x: Int? = null,
        val y: Int? = null,
        val trackingId: Int? = null,
        val touchButton: Boolean? = null,
        val slot: Int? = null,
        val syncReport: Boolean = false
    )

    /** Tracks the one physical contact that began the Drag hold. */
    class PhysicalTouchTracker(private val device: Device) {
        private var currentSlot = 0
        private var selectedSlot: Int? = null
        private var sawActiveContact = false
        private var sawSelectedSlotCoordinates = false

        /** Returns a release reason only for a credible end-of-contact event. */
        fun onEvent(event: ParsedEvent): String? {
            if (event.slot != null) currentSlot = event.slot

            // Prefer a live tracking ID. If getevent attached after DOWN, the first
            // coordinate report is a fallback for selecting the active slot.
            if (event.trackingId != null && event.trackingId >= 0) {
                if (selectedSlot == null) selectedSlot = currentSlot
                if (selectedSlot == currentSlot) sawActiveContact = true
            }
            if (event.x != null || event.y != null) {
                if (selectedSlot == null) selectedSlot = currentSlot
                if (selectedSlot == currentSlot) sawSelectedSlotCoordinates = true
            }

            // BTN_TOUCH is a device-wide contact signal and is safer than an
            // MT slot when the reader attaches mid-gesture. If the device exposes
            // BTN_TOUCH, do not let an idle/secondary slot's TRACKING_ID=-1 end
            // the primary hold. Fall back to tracking IDs only on devices without
            // the global contact key.
            if (device.hasTouchButton) {
                return if (event.touchButton == false) "BTN_TOUCH_UP" else null
            }

            val selectedContactReleased = event.trackingId != null && event.trackingId < 0 &&
                selectedSlot != null && currentSlot == selectedSlot &&
                (sawActiveContact || sawSelectedSlotCoordinates)
            return if (selectedContactReleased) "TRACKING_ID_UP(slot=$currentSlot)" else null
        }
    }

    private val deviceStart = Regex("add device\\s+\\d+:\\s*(/dev/input/event\\d+)")
    private val axisPattern = Regex(
        "(ABS_MT_POSITION_X|ABS_MT_POSITION_Y|ABS_X|ABS_Y)(?:\\s+\\([^)]*\\))?\\s*:\\s*value\\s+(-?\\d+),\\s*min\\s+(-?\\d+),\\s*max\\s+(-?\\d+)"
    )

    fun discover(): Pair<String, Device?> {
        lastDenied = null
        val binary = listOf("/system/bin/getevent", "/system/xbin/getevent")
            .firstOrNull { File(it).canExecute() }
            ?: return "ERROR: getevent tidak tersedia pada Android ini." to null

        val process = try {
            ProcessBuilder(binary, "-lp").redirectErrorStream(true).start()
        } catch (e: Exception) {
            return "ERROR: getevent tidak bisa dijalankan: ${message(e)}" to null
        }

        val output = try {
            val text = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            if (!process.waitFor(4, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return "ERROR: pemeriksaan perangkat touchscreen timeout." to null
            }
            if (process.exitValue() != 0) {
                return "ERROR: getevent gagal membaca daftar input: ${text.take(180).trim()}" to null
            }
            text
        } catch (e: Exception) {
            process.destroyForcibly()
            return "ERROR: pemindaian touchscreen gagal: ${message(e)}" to null
        }

        val candidates = output.split(Regex("(?=add device\\s+\\d+:)"))
            .mapNotNull { block -> parseDeviceBlock(binary, block) }
            .sortedByDescending { candidate ->
                // Prefer direct multi-touch devices with explicit tracking IDs.
                (if (candidate.hasTrackingId) 4 else 0) +
                    (if (candidate.hasTouchButton) 2 else 0)
            }

        for (candidate in candidates) {
            try {
                FileInputStream(candidate.path).use { /* permission/SELinux probe only */ }
                return "OK" to candidate
            } catch (e: Exception) {
                // Continue checking other touchscreen nodes before reporting denial.
                lastDenied = "${candidate.path}: ${message(e)}"
            }
        }

        val denied = lastDenied
        return if (denied != null) {
            "ERROR: Shizuku shell tidak bisa membaca touchscreen ($denied). Perangkat/OEM menolak akses input." to null
        } else {
            "ERROR: tidak ditemukan touchscreen langsung dengan X/Y dan event pelepas (BTN_TOUCH/TRACKING_ID)." to null
        }
    }

    @Volatile private var lastDenied: String? = null
    @Volatile private var cachedDevice: Device? = null

    /** Reuses the device validated when Drag is enabled; refresh only if its node goes stale. */
    fun discoverCached(forceRefresh: Boolean = false): Pair<String, Device?> {
        if (!forceRefresh) cachedDevice?.let { return "OK" to it }
        synchronized(this) {
            if (!forceRefresh) cachedDevice?.let { return "OK" to it }
            val result = discover()
            if (result.second != null) cachedDevice = result.second
            else if (forceRefresh) cachedDevice = null
            return result
        }
    }

    private fun parseDeviceBlock(binary: String, block: String): Device? {
        val path = deviceStart.find(block)?.groupValues?.getOrNull(1) ?: return null
        val axisMatches = axisPattern.findAll(block).associateBy { it.groupValues[1] }
        val xMatch = axisMatches["ABS_MT_POSITION_X"] ?: axisMatches["ABS_X"] ?: return null
        val yMatch = axisMatches["ABS_MT_POSITION_Y"] ?: axisMatches["ABS_Y"] ?: return null
        if (!block.contains("INPUT_PROP_DIRECT") && !block.contains("ABS_MT_POSITION_X")) return null

        val x = xMatch.groupValues
        val y = yMatch.groupValues
        val minX = x[3].toIntOrNull() ?: return null
        val maxX = x[4].toIntOrNull() ?: return null
        val minY = y[3].toIntOrNull() ?: return null
        val maxY = y[4].toIntOrNull() ?: return null
        if (maxX <= minX || maxY <= minY) return null

        val hasTracking = block.contains("ABS_MT_TRACKING_ID")
        val hasButton = block.contains("BTN_TOUCH")
        if (!hasTracking && !hasButton) return null

        return Device(
            binary = binary,
            path = path,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            initialX = x[2].toIntOrNull(),
            initialY = y[2].toIntOrNull(),
            hasTrackingId = hasTracking,
            hasTouchButton = hasButton
        )
    }


    /** Converts the known MotionEvent screen-down coordinates to the raw evdev range. */
    fun screenToRaw(device: Device, bounds: BubbleBounds, screenX: Float, screenY: Float): Pair<Int, Int> {
        val width = bounds.displayWidth.toFloat().coerceAtLeast(1f)
        val height = bounds.displayHeight.toFloat().coerceAtLeast(1f)
        val xRange = (device.maxX - device.minX).toFloat()
        val yRange = (device.maxY - device.minY).toFloat()
        val nx: Float
        val ny: Float
        when (bounds.rotation) {
            1 -> {
                nx = (screenY / height).coerceIn(0f, 1f)
                ny = (1f - screenX / width).coerceIn(0f, 1f)
            }
            2 -> {
                nx = (1f - screenX / width).coerceIn(0f, 1f)
                ny = (1f - screenY / height).coerceIn(0f, 1f)
            }
            3 -> {
                nx = (1f - screenY / height).coerceIn(0f, 1f)
                ny = (screenX / width).coerceIn(0f, 1f)
            }
            else -> {
                nx = (screenX / width).coerceIn(0f, 1f)
                ny = (screenY / height).coerceIn(0f, 1f)
            }
        }
        return (device.minX + nx * xRange).toInt() to
            (device.minY + ny * yRange).toInt()
    }

    fun startReader(device: Device): Process =
        ProcessBuilder(device.binary, "-lt", device.path).redirectErrorStream(true).start()

    fun parseLine(line: String): ParsedEvent {
        fun tokenAfter(name: String): String? {
            val index = line.indexOf(name)
            if (index < 0) return null
            return line.substring(index + name.length).trim().split(Regex("\\s+"))
                .lastOrNull()?.trim()
        }

        fun parseHexOrDecimal(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            if (raw.equals("UP", true)) return 0
            if (raw.equals("DOWN", true)) return 1
            return try {
                if (raw.startsWith("-")) raw.toInt()
                else java.lang.Long.parseUnsignedLong(raw.removePrefix("0x"), 16).toInt()
            } catch (_: Exception) {
                raw.toIntOrNull()
            }
        }

        return ParsedEvent(
            x = parseHexOrDecimal(tokenAfter("ABS_MT_POSITION_X") ?: tokenAfter("ABS_X")),
            y = parseHexOrDecimal(tokenAfter("ABS_MT_POSITION_Y") ?: tokenAfter("ABS_Y")),
            trackingId = parseHexOrDecimal(tokenAfter("ABS_MT_TRACKING_ID")),
            touchButton = parseHexOrDecimal(tokenAfter("BTN_TOUCH"))?.let { it != 0 },
            slot = parseHexOrDecimal(tokenAfter("ABS_MT_SLOT")),
            syncReport = line.contains("SYN_REPORT")
        )
    }

    /** Maps current raw coordinates back to the screen and tests the actual circle. */
    fun hasMovedOutside(
        device: Device,
        bounds: BubbleBounds,
        startScreenX: Float,
        startScreenY: Float,
        startRawX: Int,
        startRawY: Int,
        currentRawX: Int,
        currentRawY: Int
    ): Boolean {
        if (!bounds.isValid()) return true
        val xRange = (device.maxX - device.minX).toFloat().coerceAtLeast(1f)
        val yRange = (device.maxY - device.minY).toFloat().coerceAtLeast(1f)
        val dxRaw = (currentRawX - startRawX).toFloat()
        val dyRaw = (currentRawY - startRawY).toFloat()
        val dx: Float
        val dy: Float
        when (bounds.rotation) {
            1 -> {
                dx = -dyRaw * bounds.displayWidth / yRange
                dy = dxRaw * bounds.displayHeight / xRange
            }
            2 -> {
                dx = -dxRaw * bounds.displayWidth / xRange
                dy = -dyRaw * bounds.displayHeight / yRange
            }
            3 -> {
                dx = dyRaw * bounds.displayWidth / yRange
                dy = -dxRaw * bounds.displayHeight / xRange
            }
            else -> {
                dx = dxRaw * bounds.displayWidth / xRange
                dy = dyRaw * bounds.displayHeight / yRange
            }
        }
        val screenX = startScreenX + dx
        val screenY = startScreenY + dy
        return !bounds.containsScreenPoint(screenX, screenY)
    }

    private fun message(error: Throwable): String =
        error.message ?: error.javaClass.simpleName
}
