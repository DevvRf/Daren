from pathlib import Path

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"

HOME = (JAVA / "HomeActivity.kt").read_text()
ICONS = (JAVA / "HudBComponents.kt").read_text()
GAUGE = (JAVA / "HudCpuGaugeView.kt").read_text()
PANEL = (JAVA / "FloatingControlBubble.kt").read_text()
SERVICE = (JAVA / "OverlayService.kt").read_text()
NETWORK = (JAVA / "NetworkMonitor.kt").read_text()
STATS = (JAVA / "SystemStatsReader.kt").read_text()
CORE = (JAVA / "GameModeProfileController.kt").read_text()
WATCHDOG = (JAVA / "GameMonitorService.kt").read_text()

def check(name: str, condition: bool) -> None:
    print(("PASS " if condition else "FAIL ") + name)
    if not condition:
        failures.append(name)

failures = []
check("Home Core & Support uses the flagship compact system hero",
      all(x in HOME for x in ['"SYSTEM AUTHORITY"', '"CORE & SUPPORT"', '"CORE 01"', 'GradientDrawable.Orientation.TL_BR']))
check("Home Support card is prominent and opens the project support destination",
      all(x in HOME for x in ['"SUPPORT THE DEVELOPER"', '"https://sociabuzz.com/cubereactor/tribe"', '"support"']))
check("Developer Edition uses the centered CubeReactor identity panel",
      'if (BuildConfig.IS_DEVELOPER_EDITION)' in HOME
      and "developerVerifiedCard()" in HOME
      and "private fun developerVerifiedCard()" in HOME
      and "R.drawable.cube_reactor_profile" in HOME
      and '"DEVELOPER VERIFIED"' in HOME
      and "Gravity.CENTER" in HOME)
check("Public Edition retains the support card in the non-developer branch",
      'if (BuildConfig.IS_DEVELOPER_EDITION)' in HOME
      and '"SUPPORT THE DEVELOPER"' in HOME
      and 'else {' in HOME[HOME.index("if (BuildConfig.IS_DEVELOPER_EDITION)"):HOME.index("val shizuku = LinearLayout")])
check("Home access matrix contains five compact permission cards",
      all(x in HOME for x in ['"ACCESS MATRIX"', '"05 SYSTEM GATES"', 'permissionRow(permissionGrid,'])
      and "private fun permissionRow(parent: GridLayout" in HOME
      and "private fun permissionRow(parent: LinearLayout" not in HOME)

check("Floating utilities share the machined energy icon plate and halo",
      all(x in ICONS for x in ["platePath", "haloPaint", "glowPaint", "canvas.drawPath(path, glowPaint)"]))
check("Utility glyph set contains the required Home and Floating Panel system icons",
      all(('"' + name + '" ->') in ICONS for name in ["layers", "activity", "bell", "sliders", "support", "stopwatch"]))
check("Core Engine CPU gauge renders an animated energy dial with true CPU load",
      all(x in GAUGE for x in ["CPU CORE LOAD", "ENERGY TELEMETRY  /  LIVE", "cometAngle",
                                "RadialGradient", "LinearGradient", "onAttachedToWindow", "onDetachedFromWindow"])
      and "coreEngineGaugeView?.setUsage(snap.cpuUsagePercent)" in PANEL)

check("Floating Panel monitoring starts only after successful panel expansion",
      "setPanelMonitoringActive(true)" in PANEL
      and "onPanelMonitoringChanged: (Boolean) -> Unit" in PANEL)
check("Collapse and overlay editor hide paths stop telemetry",
      "private fun setPanelMonitoringActive(active: Boolean)" in PANEL
      and "if (!active)" in PANEL
      and "setPanelMonitoringActive(false)" in PANEL
      and "setPanelMonitoringActive(false)" in PANEL[PANEL.index("private fun collapsePanel"):PANEL.index("private fun buildLeftDeck")])
check("CPU and FPS reads reject stale samples while the panel is closed",
      all(x in PANEL for x in ["telemetryGeneration", "metricsReadToken", "fpsReadToken",
                                "!panelMonitoringActive", "generation != telemetryGeneration"]))
check("CPU delta baseline is reset between monitoring sessions",
      "fun resetCpuBaseline()" in STATS and "statsReader.resetCpuBaseline()" in PANEL)

on_create = SERVICE[SERVICE.index("override fun onCreate()"):SERVICE.index("override fun onStartCommand")]
monitor_helper = SERVICE[SERVICE.index("private fun setPanelMonitoringState"):SERVICE.index("private fun toggleCrosshairFromBubble")]
check("Network monitoring is no longer started in service onCreate",
      "networkMonitor.start()" not in on_create
      and "networkMonitor.start()" in monitor_helper
      and "networkMonitor.stop()" in monitor_helper)
check("Battery telemetry receiver is registered and unregistered with panel visibility",
      "registerPanelBatteryReceiver()" in monitor_helper
      and "unregisterPanelBatteryReceiver()" in monitor_helper
      and "batteryReceiverRegistered" in SERVICE)
check("Monitor HUD preference is preserved while hidden and resumed on panel reopen",
      all(x in SERVICE for x in ["statsRequested", "panelMonitoringActive", "statsOverlay.show()"])
      and "isStatsOn = { statsRequested }" in SERVICE)
check("Network monitor stops probes, closes in-flight socket and clears telemetry history",
      all(x in NETWORK for x in ["generation++", "activeSocket?.close()", "history.clear()",
                                  "latestReading = NetworkReading(null, null, 0, PingMonitor.PingQuality.UNKNOWN)"]))

check("Core Engine marks incomplete transitions with a pending destination",
      all(x in CORE for x in ["PENDING_MODE", "fun pendingMode(context: Context)", "putString(PENDING_MODE, target.name)"]))
balanced_failure_start = CORE.index("Balanced menunggu pemulihan penuh")
balanced_failure_block = CORE[max(0, balanced_failure_start - 360):balanced_failure_start + 260]
check("Balanced cannot report success when its baseline is only partially restored",
      "Balanced menunggu pemulihan penuh" in balanced_failure_block
      and "success = false" in balanced_failure_block
      and "return restored.copy(" in balanced_failure_block)
check("Singularity and Saver verify PowerManager state and restore baseline on mismatch",
      "applyLowPowerMode(context, lowPowerValue)" in CORE
      and "PowerManager.isPowerSaveMode tidak cocok" in CORE
      and "Snapshot berhasil dikembalikan" in CORE)
check("Core Engine watchdog retries a pending mode even when the recorded mode is Balanced",
      "pendingMode(this) != null" in WATCHDOG
      and "verifyAndRepairActiveMode(this)" in WATCHDOG)
check("Core Engine recovery is independent of panel telemetry visibility",
      "GameModeProfileController.verifyAndRepairActiveMode" in WATCHDOG
      and "setPanelMonitoringState" not in WATCHDOG
      and "GameModeProfileController.apply" not in SERVICE[SERVICE.index("private fun setPanelMonitoringState"):SERVICE.index("private fun toggleCrosshairFromBubble")])

if failures:
    raise SystemExit(f"{len(failures)} Core/Support flagship regression checks failed")
print(f"PASS: all {21} Core/Support flagship regression checks")
