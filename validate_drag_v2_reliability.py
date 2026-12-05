#!/usr/bin/env python3
"""Static regression checks for Game Suite Drag V2 reliability patch."""
from pathlib import Path
import sys

ROOT = Path(__file__).parent
SRC = ROOT / "app/src/main/java/com/gamespace/app"
checks = []

def check(name: str, condition: bool) -> None:
    checks.append((name, bool(condition)))
    print(("  PASS " if condition else "  FAIL ") + name)

engine = (SRC / "DragShellEngine.kt").read_text()
monitor = (SRC / "TouchscreenInputMonitor.kt").read_text()
bubble = (SRC / "DragBubbleOverlay.kt").read_text()
overlay = (SRC / "OverlayService.kt").read_text()
macro_client = (SRC / "MacroShizukuClient.kt").read_text()
macro_engine = (SRC / "MacroShellEngine.kt").read_text()
drag_client = (SRC / "DragShizukuClient.kt").read_text()
drag_entry = (SRC / "DragShellMain.kt").read_text()
drag_editor = (SRC / "DragEditorOverlay.kt").read_text()

check("Drag still uses its dedicated Shizuku.newProcess client", "newProcess" in drag_client and "DragShellMain" in drag_client)
check("Drag still has a dedicated app_process entry point", "DragShellEngine()" in drag_entry)
check("Macro engine does not dispatch Drag", "prepareDrag" not in macro_engine and "dragEngine" not in macro_engine)
check("Macro RPC client has no Drag commands", all(key not in macro_client for key in ("prepareDrag", "startDrag", "dragState", "stopDrag")))
check("Initial bubble DOWN still must land in the configured circle", "touchStreamActive = isInsideBubbleCircle(view, event.x, event.y)" in bubble)
move_block = bubble.split("MotionEvent.ACTION_MOVE ->", 1)[1].split("MotionEvent.ACTION_UP ->", 1)[0]
check("Finger movement no longer terminates a held Drag", "onTriggerStop" not in move_block)
check("Raw monitor no longer stops when coordinates leave the bubble", "TouchscreenInputMonitor.hasMovedOutside" not in engine)
check("Idle multitouch slots are not selected by ABS_MT_SLOT alone", "if (event.slot != null) currentSlot = event.slot" in monitor and "if (selectedSlot == null) selectedSlot = currentSlot" in monitor)
check("Tracking-ID release requires a previously selected slot", "selectedSlot != null && currentSlot == selectedSlot" in monitor)
check("BTN_TOUCH release is used only for a device that advertises BTN_TOUCH", "device.hasTouchButton && event.touchButton == false" in monitor)
check("Engine uses the release tracker rather than coordinate-exit checks", "PhysicalTouchTracker(session.device)" in engine and "hasMovedOutside" not in engine)
check("Release rejection is represented as a pending RELEASING state", '"RELEASING:' in engine and "releasePending = true" in engine)
check("UI keeps polling while release retries are pending", 'state.startsWith("RELEASING:")' in overlay)
check("A new DOWN is blocked while previous pointer remains down", "if (previous.pointerDown)" in engine)
check("Release retry exhaustion preserves stop cause and last error", "release retries exhausted" in engine and "stop=${session.stopReason" in engine)
check("Timeout-bearing injectInputEvent overload is preferred", engine.index("threeArg != null ->") < engine.index("twoArg != null ->"))
check("MotionEvent is recycled after every injection", "event.recycle()" in engine)
check("Advanced Tools speed remains wired", "settings.dragSpeedPercent" in drag_editor and "createPlan(this, startY, settings.dragSpeedPercent)" in overlay)
check("Drag and Macro remain separate from UserService", "newProcess" in drag_client and "UserService" not in drag_client and "UserService" not in drag_entry)

failed = [name for name, ok in checks if not ok]
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
