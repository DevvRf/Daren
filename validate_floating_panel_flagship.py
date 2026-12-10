#!/usr/bin/env python3
"""Regression checks for the reference-matched crimson/neon Floating Panel."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
BUBBLE = (JAVA / "FloatingControlBubble.kt").read_text()
SLIDER = (JAVA / "NeonVerticalSliderView.kt").read_text()
SERVICE = (JAVA / "OverlayService.kt").read_text()
SESSION = (JAVA / "GameSessionManager.kt").read_text()
MANAGER = (JAVA / "ShizukuManager.kt").read_text()
WORKFLOW = (ROOT / ".github/workflows/build-apk.yml").read_text()
CMAKE = (ROOT / "app/src/main/cpp/CMakeLists.txt").read_text()
README = (ROOT / "README.md").read_text()

checks = []
def check(label, ok):
    checks.append((label, bool(ok)))

# Drag and Stable Aim must exist as independent tools, not as retired Gesture/Touch helpers.
TOUCH_PROFILES = (JAVA / "TouchFeatureSettings.kt").read_text()
TOUCH_EDITOR = (JAVA / "TouchFeatureAdvancedOverlay.kt").read_text()
SENSITIVITY_UI = (JAVA / "SensitivityAdvancedOverlay.kt").read_text()
check("Drag and Stable Aim are separate profile tools with independent stores", all(t in TOUCH_PROFILES for t in [
    "data class DragSettings", "object DragSettingsStore", '"gamesuite_drag"',
    "data class StableAimSettings", "object StableAimSettingsStore", '"gamesuite_stable_aim"']))
check("Drag and Stable Aim have separate flagship editors and Quick Toggles", all(t in BUBBLE for t in [
    "renderDragPanel()", "renderStableAimPanel()", 'addToggle(content, "Drag"',
    'addToggle(content, "Stable Aim"']) and "TouchFeatureAdvancedOverlay" in BUBBLE)
check("Sensitivity editor stays free of Drag and Stable Aim controls", all(t not in SENSITIVITY_UI for t in [
    "GS DRAG", "GS STABLE AIM", "dragEnabled", "stableAimEnabled"]))
retired_tokens = ["DragShizukuClient", "DragZoneOverlay", "DragEditOverlay",
                  "ACTION_DRAG_REFRESH", "drag_engine", "HoldToDragService"]
active_runtime = "\n".join(p.read_text(errors="ignore") for p in JAVA.glob("*.kt")) + CMAKE
check("No legacy retired Drag gesture runtime or native engine is reintroduced", not any(t in active_runtime for t in retired_tokens))

# Layout: top horizontal bar, twin central decks, side controls on both sides.
check("Expanded overlay creates the reference top bar and two equal deck windows", all(t in BUBBLE for t in [
    'buildHeader()', 'buildSidePanel(left = true)', 'buildSidePanel(left = false)',
    'addWindow("header"', 'addWindow("left"', 'addWindow("right"']))
check("Left brightness and right volume vertical controls are separate overlay windows", all(t in BUBBLE for t in [
    'buildVerticalControl(brightness = true)', 'buildVerticalControl(brightness = false)',
    'addWindow("brightness_side"', 'addWindow("volume_side"']))
check("Layout adapts between safe-area landscape decks and stacked compact layouts", all(t in BUBBLE for t in [
    'val sideBySide = physicalLandscape && safeWidthDp >= 620', 'if (sideBySide)', 'safeDisplayBounds()',
    'panelHeightDp', 'panelWidthDp']))
check("Overlay geometry no longer forces minimum panel sizes that can exceed narrow displays", all(t not in BUBBLE for t in [
    'coerceAtLeast(300)', 'coerceAtLeast(190)', 'coerceAtLeast(150)']) and 'WindowInsets.Type.displayCutout()' in BUBBLE)
check("Window reveal animates once after attach and avoids competing long animators", all(t in BUBBLE for t in [
    'One coordinated reveal', '.setDuration(360L)', 'view.alpha = 0f']) and 'setDuration(1300L)' not in BUBBLE)
check("Floating Panel decorative header loops are removed and polling is bounded", 'ValueAnimator.INFINITE' not in BUBBLE and 'handler.postDelayed(this, 1500L)' in BUBBLE)

check("Header identity follows the GS / Game Suite / Flagship Live Session reference", all(t in BUBBLE for t in [
    'text = "GS"', 'SpannableString("Game Suite")', 'Flagship  ·  Live Session']))
check("Header contains actual CPU, temperature, FPS and local-time segments", all(t in BUBBLE for t in [
    'telemetrySegment("▦", "CPU"', 'telemetrySegment("♨", "TEMP"',
    'telemetrySegment("▮", "FPS"', 'telemetrySegment("◷", "LOCAL TIME"']))
check("Header provides working Theme Studio, minimize and close actions", all(t in BUBBLE for t in [
    'headerButton("⚙") { renderThemePanel() }', 'headerButton("—") { collapsePanel() }',
    'OverlayRecoveryStore.dismissForCurrentGame(context)']))

# Real monitoring, no fabricated metric values.
check("CPU value comes from the live SystemStatsReader snapshot", "cpuValueText?.text = snap.cpuUsagePercent" in BUBBLE)
check("Temperature uses a real CPU/battery reading or n/a", "snap.cpuTempC ?: snap.batteryTempC" in BUBBLE and '?: "n/a"' in BUBBLE)
check("FPS uses the existing privileged foreground framestats reader and n/a fallback", all(t in BUBBLE for t in [
    'PrivilegedExec.isAvailable()', 'PrivilegedExec.foregroundPackage()', 'PrivilegedExec.estimateFps(it)', '?: "n/a"']))
check("FPS sampling is asynchronous and throttled", "ioExecutor.execute" in BUBBLE and "now - lastFpsReadAt < 2500L" in BUBBLE)
check("Local clock uses the actual device-local time", 'SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())' in BUBBLE)

# Functional system controls in both orientations.
check("Vertical slider draws illuminated track and white thumb with live touch handling", all(t in SLIDER for t in [
    'canvas.drawRoundRect(progress', 'canvas.drawCircle(centerX, progressTop', 'MotionEvent.ACTION_MOVE', 'onValueChanged(currentValue)']))
check("Vertical brightness slider writes the real Android screen brightness", all(t in BUBBLE for t in [
    'BrightnessController.setCurrent(context, value)', 'BrightnessController.getCurrent(context)',
    'BrightnessController.isGranted(context)']))
check("Vertical volume slider writes the Android media stream", all(t in BUBBLE for t in [
    'VolumeController.setVolume(context, VolumeController.Stream.MEDIA, value)',
    'VolumeController.getCurrent(context, VolumeController.Stream.MEDIA)']))
check("Horizontal volume and brightness controls remain functional and synchronized", all(t in BUBBLE for t in [
    'buildVolumeControl()', 'buildBrightnessControl()', 'verticalVolumeSlider?.setValue(progress, false)',
    'verticalBrightnessSlider?.setValue(progress, false)']))
check("Both horizontal sliders show the actual current percentage", all(t in BUBBLE for t in [
    'volumePercentText', 'brightnessPercentText', '100f / 255f']))
check("Brightness permission uses the existing Android WRITE_SETTINGS access flow", "BrightnessController.requestAccessIntent(context)" in BUBBLE)

# Reference appearance and preserved feature destinations.
check("Panel surfaces use translucent graphite fill and static selective theme-colored neon line accents", all(t in BUBBLE for t in [
    'private fun panelBackground(', 'GameSuiteLineDrawable(', 'fillColor = Color.parseColor("#E0090B11")',
    'private class NeonGlowDrawable(', 'Two fixed accent cuts']) and 'scheduleSelf({ invalidateSelf() }' not in BUBBLE)
check("Game/app backdrop stays sharp; no per-window blur-behind slices are applied", all(t not in BUBBLE for t in [
    'FLAG_BLUR_BEHIND', 'setBlurBehindRadius(', 'setBackgroundBlurRadius(']))
check("Floating panels retain their translucent dark-glass surface without blurring the backdrop", all(t in BUBBLE for t in [
    'private fun panelBackground(', 'Color.parseColor("#E0090B11")', 'private fun cardBackground()']))
check("Panel rows are restrained glass surfaces instead of glowing red cards", "glassRowBackground()" in BUBBLE and "#D91A1D25" in BUBBLE)
check("Quick Switches expose independent ON/OFF for Sensitivity, Drag, Stable Aim, Nexus, Macro, Crosshair and Monitor HUD", all(t in BUBBLE for t in [
    'addToggle(content, "Sensitivity"', 'addToggle(content, "Drag"', 'addToggle(content, "Stable Aim"',
    'addToggle(content, "Nexus"', 'addToggle(content, "Macro"', 'addToggle(content, "Crosshair"', 'addToggle(content, "Monitor HUD"']))
quick_builder = BUBBLE.split("private fun buildQuickToggles(content: LinearLayout)", 1)[1].split("private fun addToggle(", 1)[0]
check("DND and display switches stay in Quick System, separate from Quick Toggles", all(t in BUBBLE for t in [
    '"Do Not Disturb"', '"Auto Brightness"', '"Keep Screen On"', '"Auto Rotate"']) and
    all(t not in quick_builder for t in ['"Do Not Disturb"', '"Auto Brightness"', '"Keep Screen On"', '"Auto Rotate"']) and
    all(t in quick_builder for t in ['"Crosshair"', '"Monitor HUD"']))
check("Quick System contains only system controls and screenshot, with Apps Shortcut removed", all(t in BUBBLE for t in [
    'addQuickSystemSwitchCard(content, "Wi-Fi", "wifi")',
    'addQuickSystemSwitchCard(content, "Bluetooth", "bluetooth")',
    'addQuickSystemSwitchCard(content, "Do Not Disturb", "dnd")',
    'addQuickSystemSwitchCard(content, "Auto Rotate", "auto_rotate")',
    'addQuickSystemSwitchCard(content, "Auto Brightness", "auto_brightness")',
    'addQuickSystemSwitchCard(content, "Keep Screen On", "keep_screen")',
    'takeScreenshot()']) and 'APP SHORTCUTS' not in BUBBLE)
check("Monitor Settings retains HUD metric controls and global HUD toggle", all(t in BUBBLE for t in [
    'renderMonitorPanel()', 'addToggle(content, "Monitor HUD"', '"TEMPERATURE"', '"CLOCK"']))
check("Advanced Tools keeps Crosshair and Monitor in their own tools; editor hides the panel", all(t in BUBBLE for t in [
    '"Crosshair Live Editor"', '"Nexus"', '"Macro Trigger"', '"Sensitivity"', '"Drag Control"', '"Stable Aim"', '"Device Info"', '"Theme Studio"',
    'crosshairEditRestoreExpandedPanel', 'removeAllWindows()', '"crosshair_editor"']))
check("Theme Studio accent changes also recolor the vertical sliders", "view is NeonVerticalSliderView" in BUBBLE and "view.setAccent(NEON)" in BUBBLE)

# Architecture protection: service, session, and privileged engines remain in place.
check("Overlay service keeps the current Sensitivity callbacks and lifecycle", all(t in SERVICE for t in [
    'onToggleSensitivity', 'onSensitivityChanged', 'onToggleDrag', 'onToggleStableAim', 'refreshTouchRuntime()']))
check("Macro Shizuku runtime and session refresh are preserved", "MacroShizukuClient" in SERVICE and "ACTION_MACRO_REFRESH_TRIGGERS" in SESSION)
check("Nexus has its own model, store, shell entry point, transport and overlay", all((JAVA / name).exists() for name in ["NexusModels.kt", "NexusShellEngine.kt", "NexusShellMain.kt", "NexusShizukuClient.kt", "NexusOverlay.kt"]) and "nexus_independent_store_v1" in (JAVA / "NexusModels.kt").read_text())
check("Nexus sequence is explicitly ordered and cancellable", all(t in (JAVA / "NexusShellEngine.kt").read_text() for t in ["ordered.forEachIndexed", "waitBeforeTarget", "cancelRequested", "\"status\"", "\"cancel\""]))
check("Nexus Quick Toggle and template library are independently stored", all(t in BUBBLE for t in ['addToggle(content, "Nexus"', "nexusStore.isEnabled", "nexusStore.templatesForTrigger"]) and "nexus_independent_store_v1" in (JAVA / "NexusModels.kt").read_text())
check("Nexus does not register an Accessibility Service", "AccessibilityService" not in (ROOT / "app/src/main/AndroidManifest.xml").read_text())
check("Shizuku Gate prewarms only the retained Macro and Sensitivity hosts", all(t in MANAGER for t in [
    "MacroShizukuClient.prewarmNow(context)", "SensitivityShizukuClient.prewarmNow(context)"]))
check("Native build still packages only the Sensitivity engine", CMAKE.count("add_library(") == 1 and "gscore_touch" in CMAKE)
check("GitHub Actions runs the Floating Panel and core regression suites", all(t in WORKFLOW for t in [
    "validate_floating_panel_flagship.py", "validate_sensitivity_module.py", "validate_shizuku_integration.py",
    "validate_gamesuite_flagship_update.py", "gradle assembleDebug --no-daemon"]))
check("README documents the reference-matched live telemetry", "live CPU, temperature" in README and "local-time segments" in README)

failed = 0
for i, (label, ok) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks)} {label}")
    failed += not ok
print(f"RESULT: {len(checks) - failed}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
