from pathlib import Path

ROOT = Path(__file__).resolve().parent
base = ROOT / "app/src/main/java/com/gamespace/app"
models = (base / "MacroModels.kt").read_text()
client = (base / "MacroShizukuClient.kt").read_text()
engine = (base / "MacroShellEngine.kt").read_text()
overlay = (base / "MacroTriggerOverlay.kt").read_text()
service = (base / "OverlayService.kt").read_text()
bubble = (base / "FloatingControlBubble.kt").read_text()

assert "enum class MacroTriggerMode { TAP, REPEAT, DOUBLE }" in models
assert "MacroTriggerMode.RELEASE" not in models + client + overlay + bubble
assert "releaseDelayMs" not in models + client + engine + overlay
assert "delayedTap" not in client + engine
assert 'getDeclaredMethod(\n            "newProcess"' in client
assert "newProcessMethod.invoke(" in client
assert 'catch (_: Exception) { MacroTriggerMode.TAP }' in models

repeat_start = engine.index("private fun startRepeat(")
repeat_end = engine.index("private fun validateTarget(", repeat_start)
repeat_block = engine[repeat_start:repeat_end]
assert "private fun tap(" in engine
tap_start = engine.index("private fun tap(")
tap_end = engine.index("private fun tapRepeatWhileHeld(", tap_start)
tap_block = engine[tap_start:tap_end]
assert "MotionEvent.ACTION_DOWN" in tap_block
assert "MotionEvent.ACTION_UP" in tap_block
assert "finally" in tap_block
assert "tapRepeatWhileHeld" in repeat_block
assert "task.running.set(false)" in repeat_block
assert "task.thread.interrupt()" in repeat_block
assert "task.thread.join(1_200L)" in repeat_block

pulse_start = engine.index("private fun tapRepeatWhileHeld(")
pulse_end = engine.index("private fun validateTarget(", pulse_start)
pulse_block = engine[pulse_start:pulse_end]
assert "if (!running.get()) return false" in pulse_block
assert "MotionEvent.ACTION_DOWN" in pulse_block
assert "MotionEvent.ACTION_UP" in pulse_block
assert "finally" in pulse_block

touch_start = overlay.index("private fun createBubbleTouch(")
touch_end = overlay.index("private fun triggerBubble(", touch_start)
touch_block = overlay[touch_start:touch_end]
assert "MotionEvent.ACTION_DOWN" in touch_block
assert "MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL" in touch_block
assert "heldRepeatTriggers.remove" in touch_block
assert "onTriggerEvent(held, false)" in touch_block
clear_start = overlay.index("private fun clearBubbles()")
clear_end = overlay.index("private fun addViewSafe(", clear_start)
assert "stopHeldRepeats()" in overlay[clear_start:clear_end]
assert "private fun panelSurface(selected: Boolean)" in overlay
assert "Executors.newSingleThreadExecutor" in service

print("PASS: Macro hold/repeat/cancel lifecycle, legacy-profile fallback and Shizuku.newProcess Reflection")
