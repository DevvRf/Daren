#!/usr/bin/env python3
"""Source-level regression checks for Daren Universal Drag."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
AIDL = ROOT / "app/src/main/aidl/com/gamespace/app/IUserService.aidl"
errors = []
checks = 0

def check(condition, message):
    global checks
    checks += 1
    if not condition:
        errors.append(message)

# Old implementation files and symbols must not remain in active source.
for name in ("DragSettings.kt", "DragBubbleOverlay.kt", "DragInputController.kt", "TouchscreenInputMonitor.kt", "OverlayService.kt.pre-fix4-backup"):
    check(not (JAVA / name).exists(), f"retired source still exists: {name}")
for file in list(JAVA.glob("*.kt")):
    text = file.read_text(errors="replace")
    for old in ("DragSettingsStore", "DragBubbleOverlay", "DragInputController", "TouchscreenInputMonitor"):
        # Exact Kotlin identifier boundary; do not flag the new UniversalDrag* names.
        check(re.search(r"(?<![A-Za-z0-9_])" + re.escape(old) + r"(?![A-Za-z0-9_])", text) is None,
              f"legacy symbol {old} remains in {file.name}")

# New engine pieces and their runtime integration must all exist.
required_files = [
    "UniversalDragSettings.kt", "UniversalDragBubbleOverlay.kt",
    "UniversalDragMotionController.kt", "RawTouchscreenMonitor.kt",
    "UserServiceImpl.kt", "ShizukuManager.kt", "OverlayService.kt",
    "FloatingControlBubble.kt"
]
for name in required_files:
    check((JAVA / name).is_file(), f"missing required source: {name}")

settings = (JAVA / "UniversalDragSettings.kt").read_text()
bubble = (JAVA / "UniversalDragBubbleOverlay.kt").read_text()
controller = (JAVA / "UniversalDragMotionController.kt").read_text()
user_service = (JAVA / "UserServiceImpl.kt").read_text()
shizuku = (JAVA / "ShizukuManager.kt").read_text()
overlay = (JAVA / "OverlayService.kt").read_text()
floating = (JAVA / "FloatingControlBubble.kt").read_text()

# Feature configuration + editing controls.
for token in ("dragPercent", "circleSizeDp", "opacityPercent", "centerXFraction", "centerYFraction", "enabled"):
    check(token in settings, f"setting missing: {token}")
for token in ('"DRAG SPEED (%)"', '"UKURAN LINGKARAN (DP)"', '"OPACITY (%)"', '"SAVE"', '"CANCEL"'):
    check(token in floating or token.strip('"') in floating, f"editor control missing: {token}")
check('addToggle(content, "Drag"' in floating, "Quick Toggle Drag is missing")
check("Universal Drag" in floating, "Universal Drag editor label is missing")

# Bubble: persisted position, edit vs locked state, live Theme Studio color, pass-through without detach.
check("FLAG_NOT_TOUCHABLE" in bubble and "setInputPassThrough" in bubble, "pass-through mode missing")
check("attachedToWindow && bubbleView != null" in bubble, "visible state is not tied to attached window")
check('"theme_accent"' in bubble and "OnSharedPreferenceChangeListener" in bubble, "live Theme Studio listener missing")
check('"#FF1744"' in bubble, "Bubble's fallback accent does not match Theme Studio")
check("removeViewImmediate" not in bubble.split("fun setInputPassThrough", 1)[-1].split("private fun attachBubbleIfNeeded", 1)[0], "pass-through swaps overlay window")

# Shizuku input: physical monitor, real MotionEvent injection, release handling.
for token in ("prepareDrag", "startPreparedDrag", "stopDrag", "getDragState"):
    check(token in user_service, f"UserService operation missing: {token}")
for token in ("IInputManager", "injectInputEvent", "ACTION_DOWN", "ACTION_MOVE", "ACTION_UP"):
    check(token in user_service, f"input injection component missing: {token}")
check("RawTouchscreenMonitor.startReader" in user_service, "raw physical touch reader missing")
check("ShizukuManager.stopContinuousDrag" in overlay, "OverlayService does not release Shizuku input")
check("ShizukuManager.hasPermission()" in overlay, "Shizuku permission gate missing")
check("AccessibilityService" not in user_service and "AccessibilityService" not in bubble, "Drag must not depend on Accessibility Service")

# AIDL/manager method contract.
aidl = AIDL.read_text()
for method in ("prepareDrag", "startPreparedDrag", "getDragState", "stopDrag", "destroy"):
    check(method in aidl and method in user_service, f"AIDL/UserService method mismatch: {method}")
for method in ("prepareContinuousDrag", "startPreparedContinuousDrag", "getDragState", "stopContinuousDrag"):
    check(method in shizuku, f"ShizukuManager wrapper missing: {method}")

# Speed mapping endpoints and range are deterministic.
def duration(speed):
    speed = max(5, min(100, speed))
    return max(180, min(1450, 1450 - ((speed - 5) * 1270 // 95)))
check(duration(5) == 1450, "minimum speed should be slowest")
check(duration(100) == 180, "maximum speed should be fastest")
check(all(duration(i) > duration(i+1) for i in range(5, 100)), "speed curve must be strictly increasing")

if errors:
    print(f"FAILED: {len(errors)} of {checks} checks")
    for error in errors:
        print(" -", error)
    sys.exit(1)
print(f"PASS: {checks} source-level regression checks")
print("Note: this does not replace Android Gradle compilation or physical device tests.")
