#!/usr/bin/env python3
"""Source-level checks for Drag multitouch and hold lifecycle corrections."""
from pathlib import Path
import sys

ROOT = Path(__file__).parent
SRC = ROOT / "app/src/main/java/com/gamespace/app"
engine = (SRC / "DragShellEngine.kt").read_text()
tracker = (SRC / "TouchscreenInputMonitor.kt").read_text()
bubble = (SRC / "DragBubbleOverlay.kt").read_text()
macro_engine = (SRC / "MacroShellEngine.kt").read_text()
macro_client = (SRC / "MacroShizukuClient.kt").read_text()
checks = []

def check(name: str, ok: bool) -> None:
    checks.append((name, bool(ok)))
    print(("  PASS " if ok else "  FAIL ") + name)

check("Bubble overlay is not touch-modal", "FLAG_NOT_TOUCH_MODAL" in bubble)
check("Bubble overlay supports split multi-touch", "FLAG_SPLIT_TOUCH" in bubble)
check("Multitouch devices use per-slot tracking before global BTN_TOUCH", "if (device.hasTrackingId)" in tracker and "currentSlot == triggerSlot" in tracker)
check("Trigger contact is pinned to the first active slot", "private val triggerSlot = 0" in tracker)
check("Secondary slot tracking IDs cannot stop the primary Drag session", "currentSlot == triggerSlot" in tracker and "BTN_TOUCH_UP_FALLBACK" in tracker)
check("Legacy devices retain BTN_TOUCH release fallback", "device.hasTouchButton && event.touchButton == false" in tracker)
check("Drag MOVE uses asynchronous injection", "private const val MODE_ASYNC = 0" in engine and "MODE_ASYNC" in engine)
check("Post-endpoint contact uses periodic keepalive MOVE events", "HOLD_KEEPALIVE_INTERVAL_MS" in engine and "Drag hold keepalive failed" in engine)
check("Synthetic UP remains serialized through eventLock", "private fun releasePointer" in engine and "synchronized(session.eventLock)" in engine)
check("Macro engine and client remain untouched by Drag dispatch", "prepareDrag" not in macro_engine and all(name not in macro_client for name in ("prepareDrag", "startDrag", "dragState", "stopDrag")))

failed = [name for name, ok in checks if not ok]
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    print("Failed:", "; ".join(failed))
    sys.exit(1)
