#!/usr/bin/env python3
"""Static regression checks for the isolated Game Suite Drag V2 pipeline."""
from pathlib import Path
import sys

ROOT = Path(__file__).parent
SRC = ROOT / "app/src/main/java/com/gamespace/app"
checks = []

def check(name: str, condition: bool) -> None:
    checks.append((name, condition))
    print(("  PASS " if condition else "  FAIL ") + name)

client = (SRC / "DragShizukuClient.kt").read_text()
entry = (SRC / "DragShellMain.kt").read_text()
engine = (SRC / "DragShellEngine.kt").read_text()
monitor = (SRC / "TouchscreenInputMonitor.kt").read_text()
macro_client = (SRC / "MacroShizukuClient.kt").read_text()
macro_engine = (SRC / "MacroShellEngine.kt").read_text()
overlay = (SRC / "OverlayService.kt").read_text()

check("Drag client starts its own app_process via Shizuku.newProcess", "newProcess" in client and "com.gamespace.app.DragShellMain" in client)
check("Drag has a dedicated app_process entry point", "DragShellEngine()" in entry and "engine.stopAll()" in entry)
check("Macro engine no longer owns or dispatches Drag", "dragEngine" not in macro_engine and "prepareDrag" not in macro_engine)
check("Macro RPC client contains no Drag endpoints", all(x not in macro_client for x in ("checkDragSupport", "prepareDrag", "startDrag", "dragState", "stopDrag")))
check("Overlay Drag endpoints route through the dedicated Drag client", "MacroShizukuClient.prepareDrag" not in overlay and "DragShizukuClient.prepareDrag" in overlay and "DragShizukuClient.stopDrag" in overlay)
check("Drag activation warms and validates the dedicated process", "DragShizukuClient.runtimeInfo" in overlay and "DragShizukuClient.checkDragSupport" in overlay)
check("Touchscreen device discovery is cached between activation and holds", "discoverCached" in monitor and "cachedDevice" in monitor)
check("Drag event uses explicit single-finger pointer metadata", "MotionEvent.PointerProperties" in engine and "MotionEvent.PointerCoords" in engine and "TOOL_TYPE_FINGER" in engine)
check("Failed ACTION_UP attempts ACTION_CANCEL recovery", "ACTION_CANCEL" in engine and "releasePointer" in engine)
check("Rejected releases receive bounded asynchronous retries", "scheduleReleaseRetry" in engine and "longArrayOf(45L, 90L, 180L, 320L, 500L)" in engine)
check("Failed release does not silently discard the active pointer", "activeDrag === session && !session.pointerDown" in engine)
check("Touch-monitor status preserves ACTION_UP release failures", "stopResult.startsWith(\"ERROR:\")" in engine)
check("Advanced Tools drag speed remains wired", "settings.dragSpeedPercent" in (SRC / "DragEditorOverlay.kt").read_text() and "createPlan(this, startY, settings.dragSpeedPercent)" in overlay)

failed = [name for name, ok in checks if not ok]
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
