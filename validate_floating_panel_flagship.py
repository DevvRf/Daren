#!/usr/bin/env python3
"""Regression checks for the premium dual-deck Floating Panel and clean runtime."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
BUBBLE = (JAVA / "FloatingControlBubble.kt").read_text()
SERVICE = (JAVA / "OverlayService.kt").read_text()
SESSION = (JAVA / "GameSessionManager.kt").read_text()
MANAGER = (JAVA / "ShizukuManager.kt").read_text()
WORKFLOW = (ROOT / ".github/workflows/build-apk.yml").read_text()
CMAKE = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text()
README = (ROOT / "README.md").read_text()

checks = []
def check(label, ok):
    checks.append((label, bool(ok)))

# Confirm no retired standalone feature source or engine survives in the project tree.
retired_paths = [p for base in [JAVA, ROOT / "app/src/main/cpp"] for p in base.rglob("*")
                 if p.is_file() and ("drag" in p.name.lower() or p.name.lower().startswith("retiredtouch"))]
check("No retired feature source files or native engine remain", not retired_paths)
retired_tokens = ["DragSettingsStore", "DragShizukuClient", "DragZoneOverlay", "DragEditOverlay",
                  "ACTION_DRAG_REFRESH", "renderDragPanel", "gamesuite_drag", "drag_engine"]
active_runtime = "\n".join(p.read_text(errors="ignore") for p in JAVA.glob("*.kt")) + CMAKE
check("No retired runtime, UI, action, or native-library references remain", not any(t in active_runtime for t in retired_tokens))
check("Old editor, quick toggle, and configuration labels are absent", all(t not in BUBBLE for t in ["Drag Zone", "DRAG ENGINE", "HOLD-TO-DRAG", "OPEN DARK SPACE EDITOR"]))

# Premium dual-deck UI layout and animated, truthful telemetry.
check("Floating Panel uses a top telemetry bridge and bottom dual-deck layout", all(t in BUBBLE for t in ["panelYDp", "groupStartDp", "Gravity.TOP or Gravity.START", "buildSidePanel(left = true)", "buildSidePanel(left = false)"]))
check("Header carries Game Suite identity and both telemetry cards", all(t in BUBBLE for t in ["GAME SUITE", "telemetryCard(", "THERMAL MONITOR", "LOCAL TIME"]))
check("Temperature uses actual CPU/battery readings and never invents values", "snap.cpuTempC ?: snap.batteryTempC" in BUBBLE and '?: "n/a"' in BUBBLE)
check("Clock displays the device local time", 'SimpleDateFormat("HH:mm", Locale.getDefault())' in BUBBLE)
check("Temperature and clock icons have lifecycle-managed animations", "startHeaderAnimations()" in BUBBLE and "stopHeaderAnimations()" in BUBBLE and "ValueAnimator.INFINITE" in BUBBLE)
check("Telemetry refreshes while the panel is expanded", "temperatureValueText?.text = temp" in BUBBLE and "clockValueText?.text" in BUBBLE and "handler.postDelayed(this, 1000L)" in BUBBLE)
check("Volume and brightness sliders remain on their control decks", "buildVolumeControl()" in BUBBLE and "buildBrightnessControl()" in BUBBLE)
check("Advanced Tools preserve the existing settings destinations", all(t in BUBBLE for t in ["Quick System", "Monitor Settings", "Refresh Rate", "Crosshair Live Editor", "Macro Trigger", "Sensitivity", "Device Info", "Voice Preview", "Theme Studio"]))
check("Quick Switches preserve core runtime toggles", all(t in BUBBLE for t in ['"Sensitivity"', '"Macro"', '"Crosshair"', '"Monitor HUD"', '"Do Not Disturb"', '"Auto Brightness"', '"Keep Screen On"', '"Auto Rotate"']))
check("The monitor settings still expose temperature and clock metrics", all(t in BUBBLE for t in ['"TEMPERATURE"', '"CLOCK"']))

# Preserve only the Macro and Sensitivity privileged processes.
check("Gate prewarms only the retained Macro and Sensitivity hosts", all(t in MANAGER for t in ["MacroShizukuClient.prewarmNow(context)", "SensitivityShizukuClient.prewarmNow(context)"]) and "runtimeProcessesReady = error == null" in MANAGER)
check("Overlay service no longer manages an additional touch runtime", all(t not in SERVICE for t in ["Drag", "drag", "ACTION_DRAG"]))
check("Session changes refresh only Macro and Sensitivity", "ACTION_SENSITIVITY_REFRESH" in SESSION and "ACTION_MACRO_REFRESH_TRIGGERS" in SESSION)
check("CMake builds only the retained native engine", CMAKE.count("add_library(") == 1 and "gamesuite_sensitivity" in CMAKE)
check("GitHub workflow runs current validators and does not call the retired test", "validate_floating_panel_flagship.py" in WORKFLOW and "validate_sensitivity_module.py" in WORKFLOW and "validate_shizuku_integration.py" in WORKFLOW and "validate_gamesuite_flagship_update.py" in WORKFLOW and "validate_drag_zone.py" not in WORKFLOW)
check("GitHub workflow packages only the Sensitivity native library", "libgamesuite_sensitivity.so" in WORKFLOW and "libgamesuite_drag.so" not in WORKFLOW)
check("README describes the redesigned panel without obsolete feature instructions", "THERMAL MONITOR" in README and "LOCAL TIME" in README and "Hold-to-Drag" not in README)

failed = 0
for i, (label, ok) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks)} {label}")
    failed += not ok
if retired_paths:
    for path in retired_paths:
        print(f"DETAIL: retired file remains: {path.relative_to(ROOT)}")
print(f"RESULT: {len(checks) - failed}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
