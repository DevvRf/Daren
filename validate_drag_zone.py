#!/usr/bin/env python3
"""Regression checks for Game Suite Hold-to-Drag + editor + shared native touch owner."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
CPP = ROOT / "app/src/main/cpp/sensitivity_engine.cpp"

checks: list[tuple[str, bool]] = []
def check(name: str, ok: bool) -> None:
    checks.append((name, bool(ok)))

def read(path: Path) -> str:
    return path.read_text(encoding="utf-8") if path.is_file() else ""

settings = read(JAVA / "DragSettings.kt")
client = read(JAVA / "DragShizukuClient.kt")
shell = read(JAVA / "DragShellMain.kt")
overlay = read(JAVA / "DragZoneOverlay.kt")
editor = read(JAVA / "DragEditOverlay.kt")
service = read(JAVA / "OverlayService.kt")
manager = read(JAVA / "ShizukuManager.kt")
gate = read(JAVA / "PermissionGateActivity.kt")
sensitivity_client = read(JAVA / "SensitivityShizukuClient.kt")
session = read(JAVA / "GameSessionManager.kt")
bubble = read(JAVA / "FloatingControlBubble.kt")
cpp = read(CPP)

# Model and persistence
required_settings = ["strength", "sizeDp", "opacityPercent", "centerX", "centerY", "enabled"]
check("Drag profile model stores enable, strength, size, opacity and normalized position", all(x in settings for x in required_settings))
check("Drag settings are saved per active game profile", "gamesuite_drag_zone" in settings and "profileKey(profileId)" in settings)
check("Retired Trigger/Target mapper preferences are cleared once without migration", all(x in settings for x in ["gamesuite_drag_mapping_v1", "gamesuite_drag", ".edit().clear().commit()", "LEGACY_CLEANUP_KEY"]))
check("Drag runtime config exports display pixels, rotation and dimensions", all(x in settings for x in ['put("sizePx"', 'put("screenW"', 'put("screenH"', 'put("rotation"']))

# Edit Mode UX
check("Dedicated dark space Drag editor exists", "class DragEditOverlay" in editor and "DRAG ENGINE" in editor and "EDIT MODE" in editor)
check("Editor provides Strength, Size, Opacity, Save and Cancel", all(x in editor for x in ["STRENGTH · UPWARD SPEED", "ZONE SIZE", "VISUAL OPACITY", 'actionButton("CANCEL"', 'actionButton("SAVE CONFIG"', "speedForStrength"]))
check("Bubble is directly draggable in editor with preserved touch offset", "distance <= radius() + 22f * density" in editor and "offsetX = centerX() - event.x" in editor and "event.x + offsetX" in editor)
check("Editor updates the normalized saved center from the preview drag", "onMoved((cx / width).coerceIn(.02f, .98f)" in editor and "centerX = x, centerY = y" in editor)
check("Editor panel consumes its own background touches", "isClickable = true" in editor and "isFocusable = true" in editor)
check("Zero opacity also hides editor ring details", "Color.argb(alpha, 245, 248, 255)" in editor)
check("Floating Panel hides all its windows while editor is active", "fun hideForDragEdit()" in bubble and "removeAllWindows()" in bubble and "dragEditTemporarilyHidden" in bubble)
check("Floating Panel restores expanded/collapsed state after editor", "fun restoreAfterDragEdit()" in bubble and "dragEditRestoreExpandedPanel" in bubble)
check("Advanced Drag page opens editor instead of exposing X/Y sliders", 'onEditDrag()' in bubble and "OPEN DARK SPACE EDITOR" in bubble and "POSITION X" not in bubble[bubble.find("private fun renderDragPanel"):bubble.find("private fun renderSensitivityPanel")])
check("Library Quick Toggle keeps Drag as a simple ON/OFF toggle", 'addToggle(content, "Drag"' in bubble)

# Runtime indicator is an input-transparent visual only
check("Runtime Drag indicator uses Crosshair touch-through flags and a safe window alpha", all(x in overlay for x in ["FLAG_NOT_TOUCHABLE", "FLAG_NOT_FOCUSABLE", "FLAG_LAYOUT_IN_SCREEN"]) and "FLAG_NOT_TOUCH_MODAL" not in overlay and "alpha = 0.75f" in overlay)
check("Runtime indicator has no touch handler or input listener", "onTouchEvent" not in overlay and "setOnTouchListener" not in overlay)
check("Indicator draws a visual zone with true 0–100% opacity", "override fun onDraw" in overlay and "drawCircle" in overlay and "drawLine" in overlay and "opacityPercent * 255f / 100f" in overlay)

# Gate and Shizuku NewProcess reflection
ordered = [manager.find("MacroShizukuClient.prewarmNow(context)"), manager.find("SensitivityShizukuClient.prewarmNow(context)"), manager.find("DragShizukuClient.prewarmNow(context)")]
check("Initial Gate prewarms Macro, Sensitivity and Drag processes", all(i >= 0 for i in ordered) and ordered == sorted(ordered))
check("Gate waits for all Shizuku runtime processes before Library", "areRuntimeProcessesReady()" in gate and "areRuntimeProcessesReady()" in read(JAVA / "SplashActivity.kt"))
check("Gate status explicitly identifies NewProcess Reflection", "NewProcess Reflection" in gate and "NewProcess Reflection" in manager)
check("Drag client launches persistent app_process through reflected Shizuku newProcess", 'getDeclaredMethod(\n            "newProcess"' in client and "newProcessMethod.invoke" in client and "app_process" in client)
check("Gate Drag prewarm verifies reflected InputDevice probe", "fun prewarmNow(context: Context)" in client and 'probe?.optString("reflection") != "OK"' in client and 'Class.forName("android.view.InputDevice")' in shell)
check("Drag shell host validates Shizuku shell UID", "SHELL_UID = 2000" in shell and "Process.myUid() != SHELL_UID" in shell)
check("Drag config is atomically written to shell-accessible storage", '"/data/local/tmp/com.gamespace.app/drag.json"' in shell and "renameTo(target)" in shell)

# One shared touchscreen owner with independent additional pointer
check("Drag and Sensitivity are explicitly routed through one shared touch engine", "SensitivityShizukuClient.apply(this, sensitivity, engineRequired)" in service and "engineRequired: Boolean" in sensitivity_client)
check("Native engine reads sibling Drag configuration", '"drag.json"' in cpp and '"enabled"' in cpp and '"strength"' in cpp)
check("Native engine starts Drag from any live held contact using the latest config", "auto tryStartDragFromHeldContacts" in cpp and "inDragZone(config, slot.rawX, slot.rawY" in cpp and cpp.count("tryStartDragFromHeldContacts()") >= 2 and "slot.dragEligible = inDragZone" not in cpp)
check("Held Drag trigger is checked both after config reload and after physical touch packets", "if (!tryStartDragFromHeldContacts()) break;" in cpp and cpp.count("if (!tryStartDragFromHeldContacts()) break;") >= 2 and "latest" in cpp)
check("Native engine preserves both split touch-down axes across SYN packets", "pendingHasX" in cpp and "pendingHasY" in cpp and "slot.virtualX = slot.rawX" in cpp and "slot.virtualY = slot.rawY" in cpp)
check("Native engine allocates a separate virtual multitouch slot", "syntheticSlot = touch.maxSlot + 1" in cpp and "ABS_MT_SLOT" in cpp and "info.maximum = syntheticSlot" in cpp)
check("Native engine validates X/Y/slot/tracking axes before grabbing physical input", all(x in cpp for x in ["xConfigured", "yConfigured", "slotConfigured", "trackingConfigured"]) and "!xConfigured || !yConfigured || !slotConfigured || !trackingConfigured" in cpp)
check("Native uinput writes are non-blocking to avoid an indefinitely-held physical grab", "O_WRONLY | O_NONBLOCK | O_CLOEXEC" in cpp)
check("Native engine emits an independent pointer-down with unique tracking ID", "startSyntheticDrag" in cpp and "chooseTrackingId" in cpp and "ABS_MT_TRACKING_ID, trackingId" in cpp)
check("Strength controls an upward movement speed rather than scaling finger deltas", "speedPixelsPerSecond = 100.0 + config.dragStrength * 17.0" in cpp and "advanceSyntheticDrag" in cpp and "dragGain" not in cpp and "dragStrength/100" not in cpp)
check("Partial synthetic pointer-down writes trigger a best-effort pointer release", "if (!ok) {" in cpp and "releaseSyntheticDrag(virtualFd, drag, restoreSlotValue)" in cpp)
check("Synthetic pointer is released when trigger finger is lifted", "releasedTriggerInPacket" in cpp and "releaseSyntheticDrag(virtualFd, syntheticDrag, fwdSlotValue)" in cpp)
check("Synthetic pointer is released when Drag is disabled", "if (!config.dragEnabled && syntheticDrag.active)" in cpp and "releaseSyntheticDrag" in cpp)
check("Synthetic pointer is released before native engine ungrabs touchscreen", cpp.index("if (syntheticDrag.active) releaseSyntheticDrag") < cpp.index("EVIOCGRAB, 0"))
check("Original physical pointer events continue to be forwarded", "write(virtualFd, &outgoing, sizeof(outgoing))" in cpp and "EVIOCGRAB" in cpp)
check("Only one native EVIOCGRAB owner remains for Drag and Sensitivity", cpp.count("EVIOCGRAB, 1") == 1 and "drag.json" in cpp)
check("Drag-only mode can keep the shared engine alive", "engineRequired: Boolean = settings.enabled" in sensitivity_client and "engineRequired" in service)
check("Disabling Drag during edit restores Drag and Sensitivity state", "original.copy(enabled = false)" in service and "target.enabled || sensitivity.enabled" in service and "DragShizukuClient.apply(this, original)" in service)
check("Save failure and Cancel attempt to restore the original runtime config", "if (error != null)" in service and "if (saving) DragSettingsStore.save(this, profileId, original)" in service)
check("Edit flow has one SAVE/CANCEL finish path and Floating Panel restoration", "finishDragEditor(profileId, original, updated)" in service and "finishDragEditor(profileId, original, null)" in service and "restoreAfterDragEdit()" in service)
check("Profile transitions refresh Drag runtime", "ACTION_DRAG_REFRESH" in session and "refreshDragForCurrentProfile()" in service)
check("Native engine retains config polling/inotify fallback", "inotify_add_watch" in cpp and "500000" in cpp)
check("Native engine validates slot capacity before taking physical touch", "slot.maximum >= kMaxSlots - 1" in cpp and cpp.index("createVirtualTouch(touch.fd, syntheticSlot)") < cpp.index("EVIOCGRAB, 1"))
check("Native cleanup destroys virtual device and releases physical touch grab", "EVIOCGRAB, 0" in cpp and "UI_DEV_DESTROY" in cpp)

# Retired implementation references must not remain active.
legacy_names = ["DragBubbleOverlay.kt", "DragEditorOverlay.kt", "DragInputController.kt", "DragShellEngine.kt", "TouchscreenInputMonitor.kt", "MacroDragEngine.kt", "DRAG_MAPPER_REBUILD_NOTES.md", "validate_drag_mapper.py"]
ACTIVE_SOURCE = ROOT / "app/src/main"
for name in legacy_names:
    check(f"Retired Drag implementation removed from active source: {name}", not any(ACTIVE_SOURCE.rglob(name)))
legacy_tokens = ["DragInputController", "DragShellEngine", "TouchscreenInputMonitor", "MacroDragEngine", "DragMapper", "DragStudio"]
active_refs = []
for path in (ROOT / "app/src/main").rglob("*"):
    if path.is_file() and path.suffix in {".kt", ".java", ".xml"}:
        content = path.read_text(errors="ignore")
        for token in legacy_tokens:
            if token in content:
                active_refs.append((path, token))
check("No active reference to retired Drag engines or mappers", not active_refs)

# --- Drag slot-restore / smoothing regression checks (stuck-tap fix + Sensitivity smoothing) ---
sens_settings = read(JAVA / "SensitivitySettings.kt")
sens_overlay = read(JAVA / "SensitivityAdvancedOverlay.kt")
check("Synthetic frames restore the virtual device's current slot (no frozen finger / stuck tap)", cpp.count("ABS_MT_SLOT, restoreSlotValue") >= 4)
check("Forwarded slot is tracked from forwarded events, not read-ahead state", "fwdSlotValue = outgoing.value" in cpp and "int scanSlot = fwdSlotIndex;" in cpp)
check("Drag trigger is freed whenever its finger lifts", "releasedTriggerInPacket = true;" in cpp and "activeDragTriggerSlot = -1;\n                            }\n                            slots[scanSlot] = Slot{};" in cpp)
check("Synthetic tracking IDs are allocated from the top of the range", "const int candidate = cursor--;" in cpp and "int trackingCursor = touch.maxTracking;" in cpp)
check("Drag contact wraps at the top edge instead of freezing", "needRestart" in cpp and "kWrapDragAtEdge" in cpp)
check("Held physical contacts are rescanned after config arrival and each touch packet", cpp.count("tryStartDragFromHeldContacts()") >= 2 and "if (!config.dragEnabled || syntheticDrag.active || activeDragTriggerSlot >= 0)" in cpp)
check("Synthetic Drag advances on a timed tick and emits updated X/Y coordinates", "speedPixelsPerSecond = 100.0 + config.dragStrength * 17.0" in cpp and "advanceSyntheticDrag(virtualFd, syntheticDrag, config" in cpp and "ABS_MT_POSITION_X, static_cast<int32_t>(std::lround(drag.x))" in cpp and "ABS_MT_POSITION_Y, static_cast<int32_t>(std::lround(drag.y))" in cpp)
check("Drag client remains on Shizuku newProcess Reflection", 'getDeclaredMethod(\n            "newProcess"' in read(JAVA / "DragShizukuClient.kt") and "newProcessMethod.invoke" in read(JAVA / "DragShizukuClient.kt"))
check("Smoothing is parsed, low-pass filtered, ticked and flushed on release", all(k in cpp for k in ("next.smoothing", "stepSmoothing", "smoothingTick", "flushNeeded")))
check("Smoothing is persisted/exported and follows the Sensitivity Quick Toggle", "smoothing.coerceIn(0, 100)" in sens_settings and 'put("smoothing"' in sens_settings and 'getInt("smoothing"' in sens_settings and 'put("enabled", s.enabled)' in sens_settings and "slot.config.enabled" in cpp and "current.copy(enabled = !current.enabled)" in read(JAVA / "OverlayService.kt"))
check("Advanced Sensitivity UI has a Smoothing control", "addSmoothingControl" in sens_overlay)

# Thermal Filter removal and Monitor control relocation.
color_manager = read(JAVA / "ColorFilterManager.kt")
thermal_manager_path = JAVA / "ThermalFilterManager.kt"
monitor_availability_path = JAVA / "MonitorMetricAvailabilityStore.kt"
thermal_validator_path = ROOT / "validate_thermal_filter.py"
thermal_readme_path = ROOT / "THERMAL_FILTER_UPDATE_README.md"
quick_start = bubble.find("private fun buildQuickToggles")
quick_end = bubble.find("private fun addToggle", quick_start)
quick_panel = bubble[quick_start:quick_end] if quick_start >= 0 and quick_end > quick_start else ""
monitor_start = bubble.find("private fun renderMonitorPanel")
monitor_end = bubble.find("private fun rebuildQuickTogglesContent", monitor_start)
monitor_panel = bubble[monitor_start:monitor_end] if monitor_start >= 0 and monitor_end > monitor_start else ""
check("Thermal Filter manager, validator, and obsolete feature guide are deleted", not thermal_manager_path.exists() and not thermal_validator_path.exists() and not thermal_readme_path.exists() and "renderThermalFilterPanel" not in bubble and "Thermal Filter" not in bubble)
check("Legacy Thermal Filter display matrix is compare-before-restored then its old prefs are cleared", "restoreLegacyThermalMatrixIfNeeded" in color_manager and "sameMatrix(current, LEGACY_THERMAL_MATRIX)" in color_manager and "prefs.edit().clear().commit()" in color_manager)
check("Monitor Advanced Tools owns all seven metric ON/OFF controls", all(f'addMetricToggle(content, "{name}"' in monitor_panel for name in ["FPS", "CPU USAGE", "GPU CLOCK", "RAM USAGE", "TEMPERATURE", "BATTERY", "CLOCK"]) and "onMonitorMetricsChanged" in monitor_panel)
check("Quick Toggles retains only the global Monitor HUD switch", 'addToggle(content, "Monitor HUD"' in quick_panel and "addMetricToggle" not in quick_panel and "LIVE METRICS" not in quick_panel and "Thermal Filter" not in quick_panel)
check("Deprecated Monitor Add-to-Quick-Toggles availability store is removed", not monitor_availability_path.exists() and "MonitorMetricAvailabilityStore" not in bubble + service)
check("Legacy standalone Monitor Settings activity and layout are removed", not (JAVA / "MonitorSettingsActivity.kt").exists() and not (ROOT / "app/src/main/res/layout/activity_monitor_settings.xml").exists() and ".MonitorSettingsActivity" not in (ROOT / "app/src/main/AndroidManifest.xml").read_text())

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(f"{'PASS' if ok else 'FAIL'}: {name}")
print(f"\nResult: {len(checks)-len(failed)}/{len(checks)} checks passed")
if active_refs:
    for path, token in active_refs:
        print(f"DETAIL: {path.relative_to(ROOT)} contains {token}")
if failed:
    raise SystemExit(1)
