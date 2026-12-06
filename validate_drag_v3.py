#!/usr/bin/env python3
"""Regression checks for Game Suite Drag V3 release and UI reliability patch."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).parent
SRC = ROOT / "app/src/main/java/com/gamespace/app"
LAYOUT = ROOT / "app/src/main/res/layout/activity_game_customize.xml"
STRINGS = ROOT / "app/src/main/res/values/strings.xml"
checks = []

def check(name: str, condition: bool) -> None:
    checks.append((name, bool(condition)))
    print(("  PASS " if condition else "  FAIL ") + name)

engine = (SRC / "DragShellEngine.kt").read_text()
overlay = (SRC / "OverlayService.kt").read_text()
drag_client = (SRC / "DragShizukuClient.kt").read_text()
bubble = (SRC / "DragBubbleOverlay.kt").read_text()
macro_engine = (SRC / "MacroShellEngine.kt").read_text()
macro_client = (SRC / "MacroShizukuClient.kt").read_text()
layout_text = LAYOUT.read_text()
strings_text = STRINGS.read_text()

check("Drag remains isolated in its own Shizuku newProcess", "newProcess" in drag_client and "DragShellMain" in drag_client)
check("Macro does not own or dispatch Drag", "prepareDrag" not in macro_engine and all(x not in macro_client for x in ("prepareDrag", "startDrag", "dragState", "stopDrag")))
check("Drag MOVE uses non-blocking ASYNC injection so physical UP is not queued behind a 1s wait", "MotionEvent.ACTION_MOVE" in engine and "MODE_ASYNC" in engine and "MODE_WAIT_FOR_RESULT\n                    ).also" not in engine)
check("Injector prefers the same two-argument overload as Macro", engine.index("twoArg != null ->") < engine.index("threeArg != null ->"))
check("Injection events are recycled", "event.recycle()" in engine)
check("A pointer-down release recovery remains active until release succeeds", "while (session.pointerDown)" in engine and "release retries exhausted" not in engine)
check("Backoff retries are rate-limited rather than busy-looping", "2_000L" in engine and "Thread.sleep(delay)" in engine)
check("Worker-start failure enters release recovery if UP/CANCEL is rejected", "scheduleReleaseRetry(session, \"ERROR: $message\")" in engine)
check("RELEASING state is preserved while pointer is down", '"RELEASING: recovery attempt' in engine and "session.releasePending = true" in engine)
check("New session can map to the prior session while awaiting release", "waitingSessionAliases[sessionId] = previous.sessionId" in engine and "waitingSessionAliases[sessionId] ?: sessionId" in engine)
check("Stopping a waiting session targets the old live pointer", "user-release-waiting-session" in engine)
check("Overlay does not clear busy/session ID before stop result", "getAndSet(0L)" not in overlay[overlay.index("private fun stopContinuousDrag"):overlay.index("private fun openMacroTriggerEditor")])
check("Overlay keeps RELEASING sessions in the poll loop", 'state.startsWith("RELEASING:")' in overlay)
check("Overlay treats RPC transport errors separately from engine terminal errors", "RPC_ERROR:" in overlay and 'state.startsWith("ERROR:")' in overlay)
check("Overlay unlocks only through finishDragSession after confirmed terminal state", "finishDragSession(sessionId, null)" in overlay and "dragInputBusy.set(false)" in overlay)
move_block = bubble.split("MotionEvent.ACTION_MOVE ->", 1)[1].split("MotionEvent.ACTION_UP ->", 1)[0]
check("Finger drift does not stop the hold", "onTriggerStop" not in move_block)
tracker_text = (SRC / "TouchscreenInputMonitor.kt").read_text()
check("Per-pointer tracking releases only the original slot 0 contact", "private val triggerSlot = 0" in tracker_text and "currentSlot == triggerSlot" in tracker_text)
check("Secondary finger release does not end Drag; BTN_TOUCH is only a fallback", "BTN_TOUCH_UP_FALLBACK" in tracker_text and "if (device.hasTrackingId)" in tracker_text)
check("Held Drag sends periodic non-blocking MOVE keepalives", "HOLD_KEEPALIVE_INTERVAL_MS" in engine and "Drag hold keepalive failed" in engine)
check("Bubble window allows touches outside its bounds to reach the game", "FLAG_NOT_TOUCH_MODAL" in bubble and "FLAG_SPLIT_TOUCH" in bubble)
check("Graphic preset label is localized", "Preset warna layar" in strings_text and "Graphic preset" not in strings_text)
check("Color preset values use string resources", all(f'@string/color_preset_{n}' in layout_text for n in ("off", "vivid", "ocean", "warm", "grayscale")))
check("Help markers are laid out in horizontal rows, not separate vertical rows", layout_text.count('android:id="@+id/txtHelp') == 5 and layout_text.count('android:orientation="horizontal"') >= 5)
check("Original IDs needed by GameCustomizeActivity are retained", all(f'@+id/{n}' in layout_text for n in ("switchCrosshair", "txtHelpCrosshair", "btnEditCrosshair", "txtHelpCrosshairStyle", "btnEditPosition", "txtHelpCrosshairPosition", "txtHelpColor", "switchAutoApply", "txtHelpAutoApply")))
check("Advanced Tools speed control remains wired", "settings.dragSpeedPercent" in (SRC / "DragEditorOverlay.kt").read_text() and "createPlan(this, startY, settings.dragSpeedPercent)" in overlay)

try:
    ET.parse(LAYOUT)
    ET.parse(STRINGS)
    xml_ok = True
except Exception as exc:
    print("  XML parse error:", exc)
    xml_ok = False
check("Modified Android XML parses correctly", xml_ok)

failed = [name for name, ok in checks if not ok]
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    print("Failed:", "; ".join(failed))
    sys.exit(1)
