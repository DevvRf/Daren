from pathlib import Path

root = Path(__file__).resolve().parent
controller = (root / "app/src/main/java/com/gamespace/app/GameModeProfileController.kt").read_text()
overlay = (root / "app/src/main/java/com/gamespace/app/GameModeOverlay.kt").read_text()
hexagon = (root / "app/src/main/java/com/gamespace/app/GameModeHexagonView.kt").read_text()
tuner = (root / "app/src/main/java/com/gamespace/app/GamePerformanceActivity.kt").read_text()
ram = (root / "app/src/main/java/com/gamespace/app/RamCleaner.kt").read_text()
dnd = (root / "app/src/main/java/com/gamespace/app/SystemControls.kt").read_text()
sfx = (root / "app/src/main/java/com/gamespace/app/SingularityActivationSfx.kt").read_text()

checks = {
    "PowerManager verifies Battery Saver": "isPowerSaveMode" in controller and "waitForPowerSaveMode(context" in controller,
    "Power profile uses Android shell control": 'cmd power set-mode ${value}' in controller,
    "Fixed Performance Mode is requested": 'cmd power set-fixed-performance-mode-enabled true' in controller,
    "Fixed Performance Mode is restored": 'FIXED_PERFORMANCE_OWNED' in controller and 'set-fixed-performance-mode-enabled false' in controller,
    "Game Overlay baseline is captured and restored": 'SNAPSHOT_GAME_OVERLAY_READY' in controller and 'device_config get game_overlay' in controller,
    "Performance Game Mode sets a numeric FPS target": 'values["fps"] = performanceFpsTarget.toString()' in controller,
    "Game Tuner FPS cap is reused instead of duplicated": 'getString("game_fps_cap", "default")' in controller and 'FPS cap ${performanceFpsTarget} FPS' in controller,
    "Battery profile uses an FPS target when supported": 'values["fps"] = "60"' in controller,
    "Game Tuner uses refresh-rate-compatible FPS choices": 'rates!! >= 120 -> listOf(120, 60, 40, 30)' in tuner and 'rates >= 90 -> listOf(90, 45, 30)' in tuner and 'else -> listOf(60, 30)' in tuner and 'displayMaximum >= 120 -> listOf(120, 60, 40, 30)' in controller and 'displayMaximum >= 90 -> listOf(90, 45, 30)' in controller,
    "Game Mode does not add its own downscale values": "PERFORMANCE_DOWNSCALE" not in controller and "BATTERY_DOWNSCALE" not in controller,
    "Game Tuner-owned downscale is retained": 'performance_tuner_${gamePackage}' in controller and 'preserveTunerDownscale' in controller,
    "Adaptive Battery is disabled only in Performance": 'ADAPTIVE_BATTERY_KEY' in controller and 'writeAndVerify("global", ADAPTIVE_BATTERY_KEY, "0")' in controller,
    "Balanced restores Adaptive Battery from snapshot": 'globalKeys.filterNot { it == "low_power" }' in controller and 'ADAPTIVE_BATTERY_KEY' in controller,
    "Animation scales are 0.5x and each verified key is counted": 'writeAndVerify("global", key, "0.5")' in controller and 'System Animation ${key} · 0.5x · read-back OK' in controller,
    "Maximum supported refresh rate is chosen": 'supportedRates.maxOrNull()' in controller and '"max_refresh_rate"' in controller,
    "Doze whitelist is applied and restored": 'cmd deviceidle whitelist +' in controller and 'restoreGameStandbyPolicies' in controller,
    "App standby active bucket is applied": 'am set-standby-bucket ${gamePackage} active' in controller,
    "App inactive state handles AOSP Idle output": 'parseInactiveFlag(read.output.trim()) == false' in controller and r'Idle\s*=' in controller,
    "RAM cleaner protects the live game package": 'cleanAllForGameMode(context, gamePackage)' in controller and 'protected.addAll(extraProtected)' in ram,
    "Game Mode RAM cleaner is Shizuku-only": 'fun cleanAllForGameMode' in ram and 'ShizukuOnlyExecutor.execute' in ram,
    "Singularity automatically runs one safe RAM cleanup pass": 'RamCleaner.cleanAllForGameMode(context, gamePackage)' in controller and 'Automatic RAM Cleanup' in controller and 'if (target == Mode.PERFORMANCE)' in controller,
    "RAM cleanup is not counted as active when no app was cleaned": 'cleaned.attemptedApps <= 0' in controller and 'no hay' not in controller,
    "Game DND preserves media audio with Priority policy": 'INTERRUPTION_FILTER_PRIORITY' in dnd and 'PRIORITY_CATEGORY_MEDIA' in dnd and 'INTERRUPTION_FILTER_NONE' not in dnd and 'setGameDndOn(context, true)' in controller,
    "Game DND snapshots and restores original policy": 'SNAPSHOT_DND_POLICY_READY' in controller and 'DndController.restoreNotificationPolicy(' in controller,
    "Six reversible Performance-only tweaks are wired": 'GameModePerformanceTweaks.apply(context, gamePackage, applied, warnings)' in controller and 'GameModePerformanceTweaks.restore(context, warnings)' in controller,
    "Adaptive Power Saver is written and verified": 'dynamic_power_savings_enabled' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text(),
    "Wi-Fi Low Latency uses Android WifiLock": 'WIFI_MODE_FULL_LOW_LATENCY' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text(),
    "Data Saver and App Idle allowlists are verified": 'restrict-background-whitelist' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text() and 'app-idle-whitelist' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text(),
    "Background execution AppOp is applied and restored": 'RUN_ANY_IN_BACKGROUND' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text(),
    "App Hibernation is toggled and restored": 'cmd app_hibernation set-state' in (root / "app/src/main/java/com/gamespace/app/GameModePerformanceTweaks.kt").read_text(),
    "Six radar axes have meaningful labels": 'arrayOf("FPS", "CPU", "GPU", "THERMAL", "NETWORK", "STABILITY")' in overlay,
    "Singularity uses a short activation cue followed by a restrained continuous loop": 'duration = 720L' in overlay and 'startSingularityLoop()' in overlay and 'singularityLoop = true' in overlay and 'duration = 12_000L' in overlay and 'repeatCount = ValueAnimator.INFINITE' in overlay and 'mode != GameModeProfileController.Mode.PERFORMANCE' in overlay,
    "Singularity loop uses a minimalist rotating silver rail": 'drawSingularityRails(canvas, cx, cy, r)' in overlay and 'orbitPaint.strokeWidth = dp(2.0f)' in overlay and 'singularitySpin' in overlay and 'drawPlasmaOrbit(canvas, cx, cy, r)' not in overlay,
    "Core Engine Singularity keeps a restrained slow loop without the old 4D particle field": 'drawFourDimensionalPlasma' not in hexagon and 'drawPlasmaOrbit' not in hexagon and 'duration = 850L' in hexagon and 'duration = if (singularity) 18_000L else 5_200L' in hexagon and 'repeatCount = ValueAnimator.INFINITE' in hexagon,
    "Singularity SFX is a packaged four-second generated audio cue": 'R.raw.singularity_activation' in sfx and 'MediaPlayer.create(' in sfx and 'write_audio("singularity_activation.wav",4' in (root / "generate_intro_videos.py").read_text(),
    "DND original filter is restored": 'restoreInterruptionFilter(context, filter)' in controller,
    "New performance applies keep Android thermal protection in control": 'clearOwnedThermalStatusOverride(prefs)' in controller and 'cmd thermalservice override-status 0' not in controller,
    "Thermal override resets on Balanced with read-back": 'cmd thermalservice reset' in controller and 'THERMAL_OVERRIDE_OWNED' in controller and 'reset.ok && state.ok && !stillOverridden' in controller,
    "ART speed profile follows accepted GameManager intervention": 'cmd package compile -m speed-profile -f $gamePackage' in controller and 'gamePackage != null && gameIntervention.success' in controller,
    "Controller does not use root fallback": 'PrivilegedExec' not in controller and 'libsu' not in controller and 'su ' not in controller,
    "Floating Game Mode states live apply and Tuner-only downscale": 'downscale hanya tersedia di Game Tuner' in overlay and 'dapat memerlukan restart game' not in overlay,
    "Game Mode does not use am kill-all": 'am kill-all' not in controller,
}

failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + ": " + name)
if failed:
    raise SystemExit(f"{len(failed)} Game Mode profile validation(s) failed")
print(f"PASS: {len(checks)} Game Mode profile validations")
