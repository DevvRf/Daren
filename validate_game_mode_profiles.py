from pathlib import Path

root = Path(__file__).resolve().parent
controller = (root / "app/src/main/java/com/gamespace/app/GameModeProfileController.kt").read_text()
overlay = (root / "app/src/main/java/com/gamespace/app/GameModeOverlay.kt").read_text()

checks = {
    "PowerManager is the Battery Saver source of truth": "isPowerSaveMode" in controller and "waitForPowerSaveMode(context" in controller,
    "Battery Saver uses Android PowerManager shell control": 'cmd power set-mode ${value}' in controller,
    "Performance requests Power HAL fixed performance mode": 'cmd power set-fixed-performance-mode-enabled true' in controller,
    "Fixed performance is restored when Game Suite owns it": 'FIXED_PERFORMANCE_OWNED' in controller and 'set-fixed-performance-mode-enabled false' in controller,
    "Per-game intervention snapshots and restores device config": 'SNAPSHOT_GAME_OVERLAY_READY' in controller and 'device_config get game_overlay' in controller and 'device_config delete game_overlay' in controller,
    "Performance GameManager mode is applied": 'cmd game mode ${modeName}' in controller,
    "Performance mode uses 0.85 downscale": 'PERFORMANCE_DOWNSCALE = "0.85"' in controller,
    "Performance disables GameManager FPS throttling": 'values["fps"] = "disable"' in controller,
    "ANGLE is conditional on the system driver package": 'pm path com.android.angle' in controller and 'values["useAngle"] = angleAvailable.toString()' in controller,
    "ART speed-profile compilation is actually invoked only after GameManager accepts the game": 'cmd package compile -m speed-profile -f $gamePackage' in controller and 'ART Speed Profile' in controller and 'gamePackage != null && gameIntervention.success' in controller,
    "Foreground package parser uses Kotlin raw-regex escapes": r"(?:u\\d+\\s+)" not in controller and r"(?:u\d+\s+)" in controller,
    "Battery GameManager mode has a 0.70 downscale": 'BATTERY_DOWNSCALE = "0.70"' in controller,
    "No misleading cached-process kill tweak": "am kill-all" not in controller,
    "No root or su fallback in profile controller": "PrivilegedExec" not in controller and "su " not in controller and "libsu" not in controller,
    "UI explains game restart requirement": "dapat memerlukan restart game" in overlay,
}

failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + ": " + name)
if failed:
    raise SystemExit(f"{len(failed)} Game Mode profile validation(s) failed")
print(f"PASS: {len(checks)} Game Mode profile validations")
