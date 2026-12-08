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
    "Game Mode Performance disables throttling without owning downscale": 'values["fps"] = "disable"' in controller and 'values.remove("downscaleFactor")' in controller and "PERFORMANCE_DOWNSCALE" not in controller,
    "Battery profile caps FPS but does not own downscale": 'values["fps"] = "60"' in controller and "BATTERY_DOWNSCALE" not in controller,
    "Game Tuner downscale is preserved only when configured": 'performance_tuner_${gamePackage}' in controller and 'preserveTunerDownscale' in controller,
    "Adaptive Battery is disabled for Performance and restored": 'ADAPTIVE_BATTERY_KEY' in controller and 'writeAndVerify("global", ADAPTIVE_BATTERY_KEY, "0")' in controller,
    "Animations are disabled at 0x": 'writeAndVerify("global", key, "0")' in controller and 'Animasi sistem OFF' in controller,
    "Maximum supported refresh rate is selected": 'supportedRates.maxOrNull()' in controller and '"max_refresh_rate"' in controller,
    "Game Doze whitelist and standby active are applied": 'cmd deviceidle whitelist +' in controller and 'am set-inactive ${gamePackage} false' in controller and 'am set-standby-bucket ${gamePackage} active' in controller,
    "Doze and standby baselines are restored": 'restoreGameStandbyPolicies(prefs, gamePackage, warnings)' in controller and 'SNAPSHOT_STANDBY_BUCKET' in controller,
    "RAM cleaner protects the active package and measures memory": 'cleanAllForGameMode(context, gamePackage)' in controller and 'freedMb' in controller,
    "Game DND uses full silence and restores the original filter": 'setGameDndOn(context, true)' in controller and 'restoreInterruptionFilter(context, filter)' in controller,
    "Thermal override requests 0 and resets on Balanced": 'cmd thermalservice override-status 0' in controller and 'cmd thermalservice reset' in controller,
    "Thermal override ownership is tracked": 'THERMAL_OVERRIDE_OWNED' in controller,
    "ART speed-profile is invoked only after GameManager accepts the game": 'cmd package compile -m speed-profile -f $gamePackage' in controller and 'gamePackage != null && gameIntervention.success' in controller,
    "Foreground package parser uses Kotlin raw-regex escapes": r"(?:u\\\\d+\\\\s+)" not in controller and r"(?:u\\d+\\s+)" in controller,
    "No misleading cached-process kill tweak": "am kill-all" not in controller,
    "No root fallback in profile controller": "PrivilegedExec" not in controller and "su " not in controller and "libsu" not in controller,
    "Game Mode UI says downscale belongs to Game Tuner": "downscale hanya tersedia di Game Tuner" in overlay and "dapat memerlukan restart game" not in overlay,
    "Game Mode RAM cleaning uses Shizuku only on restricted Android": "cleanAllForGameMode" in ram and "ShizukuOnlyExecutor.execute" in ram,
    "Strict DND filter is INTERRUPTION_FILTER_NONE": "INTERRUPTION_FILTER_NONE" in dnd,
}

}

failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + ": " + name)
if failed:
    raise SystemExit(f"{len(failed)} Game Mode profile validation(s) failed")
print(f"PASS: {len(checks)} Game Mode profile validations")
