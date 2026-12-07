#!/usr/bin/env python3
"""Regression checks for the dedicated Shizuku Drag native engine."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
CPP_DIR = ROOT / "app/src/main/cpp"
CPP = CPP_DIR / "drag_engine.cpp"
SENS_CPP = CPP_DIR / "sensitivity_engine.cpp"
CMAKE = CPP_DIR / "CMakeLists.txt"

checks: list[tuple[str, bool]] = []
def check(name: str, ok: bool) -> None:
    checks.append((name, bool(ok)))

def read(path: Path) -> str:
    return path.read_text(encoding="utf-8") if path.is_file() else ""

settings = read(JAVA / "DragSettings.kt")
client = read(JAVA / "DragShizukuClient.kt")
shell = read(JAVA / "DragShellMain.kt")
bridge = read(JAVA / "DragNative.kt")
overlay = read(JAVA / "DragZoneOverlay.kt")
editor = read(JAVA / "DragEditOverlay.kt")
service = read(JAVA / "OverlayService.kt")
manager = read(JAVA / "ShizukuManager.kt")
gate = read(JAVA / "PermissionGateActivity.kt")
sensitivity_client = read(JAVA / "SensitivityShizukuClient.kt")
sensitivity_shell = read(JAVA / "SensitivityShellMain.kt")
sens_cpp = read(SENS_CPP)
cpp = read(CPP)
cmake = read(CMAKE)
bubble = read(JAVA / "FloatingControlBubble.kt")
session = read(JAVA / "GameSessionManager.kt")

# Model and persistence.
check("Drag profile model stores enabled, strength, size, opacity and center", all(k in settings for k in ["enabled", "strength", "sizeDp", "opacityPercent", "centerX", "centerY"]))
check("Drag settings persist independently per game profile", "gamesuite_drag_zone" in settings and "profileKey(profileId)" in settings)
check("Retired Trigger/Target stores are cleared without migration", all(k in settings for k in ["gamesuite_drag_mapping_v1", "gamesuite_drag", ".edit().clear().commit()", "LEGACY_CLEANUP_KEY"]))
check("Runtime config exports physical bubble diameter and screen transform", all(k in settings for k in ['put("sizePx"', 'put("screenW"', 'put("screenH"', 'put("rotation"']))

# Editor and overlay.
check("Dedicated Drag editor exists", "class DragEditOverlay" in editor and "DRAG ENGINE" in editor and "EDIT MODE" in editor)
check("Editor contains Strength, Size, Opacity, Save and Cancel", all(k in editor for k in ["STRENGTH · UPWARD SPEED", "ZONE SIZE", "VISUAL OPACITY", 'actionButton("CANCEL"', 'actionButton("SAVE CONFIG"']))
check("Editor bubble can be moved without pointer jump", "offsetX = centerX() - event.x" in editor and "event.x + offsetX" in editor)
check("Editor persists normalized bubble center", "centerX = x, centerY = y" in editor and "onMoved((cx / width).coerceIn(.02f" in editor)
check("Floating Panel hides all windows while Drag editor is active", "fun hideForDragEdit()" in bubble and "removeAllWindows()" in bubble)
check("Floating Panel restores previous state after Drag editor", "fun restoreAfterDragEdit()" in bubble and "dragEditRestoreExpandedPanel" in bubble)
check("Advanced Tools opens Drag editor rather than old X/Y controls", 'onEditDrag()' in bubble and "OPEN DARK SPACE EDITOR" in bubble)
check("Quick Toggle exposes Drag as a simple ON/OFF switch", 'addToggle(content, "Drag"' in bubble)
check("Runtime bubble is visual touch-through only", all(k in overlay for k in ["FLAG_NOT_TOUCHABLE", "FLAG_NOT_FOCUSABLE", "FLAG_LAYOUT_IN_SCREEN"]) and "onTouchEvent" not in overlay)
check("Bubble drawing reflects the configured visual opacity and size", "drawCircle" in overlay and "opacityPercent * 255f / 100f" in overlay)

# Gate + Reflection process.
ordered = [manager.find("MacroShizukuClient.prewarmNow(context)"), manager.find("SensitivityShizukuClient.prewarmNow(context)"), manager.find("DragShizukuClient.prewarmNow(context)")]
check("Initial Gate prewarms Macro, Sensitivity and dedicated Drag hosts", all(i >= 0 for i in ordered) and ordered == sorted(ordered))
check("Gate waits for all runtime hosts before entering Library", "areRuntimeProcessesReady()" in gate and "areRuntimeProcessesReady()" in read(JAVA / "SplashActivity.kt"))
check("Gate text explicitly says NewProcess Reflection", "NewProcess Reflection" in gate and "NewProcess Reflection" in manager)
check("Drag client launches app_process with reflected Shizuku.newProcess", 'getDeclaredMethod(\n            "newProcess"' in client and "newProcessMethod.invoke" in client and "app_process" in client)
check("Drag process receives installed APK path for native extraction", "applicationInfo.sourceDir" in client and "DragShellMain" in client and "shellQuote(apkPath)" in client)
check("Gate prewarm validates InputDevice Reflection and native library loading", "fun prewarmNow(context: Context)" in client and 'probe?.optString("reflection") != "OK"' in client and '"nativeLoaded"' in client and '"nativeLoaded") != true' in client)
check("Dedicated Drag shell process accepts Shizuku shell or root UID", "SHELL_UID = 2000" in shell and "ROOT_UID = 0" in shell and "callerUid != SHELL_UID && callerUid != ROOT_UID" in shell)
check("Drag shell host extracts its own ABI-matched native library", "libgamesuite_drag.so" in shell and "ZipFile(apk)" in shell and "System.load(extracted.absolutePath)" in shell)
check("Drag shell loads and runs its own DragNative bridge", "DragNative.nativePrepare()" in shell and "DragNative.nativeRun(CONFIG)" in shell and "libgamesuite_drag.so" in shell)
check("Dedicated JNI bridge exposes Drag run, stop and status", all(k in bridge for k in ["nativeRun", "nativeStop", "nativeStatus", "nativeStatusCode", "nativePrepare"]))
check("CMake builds separate Sensitivity and Drag native libraries", "add_library(gamesuite_sensitivity SHARED sensitivity_engine.cpp)" in cmake and "add_library(gamesuite_drag SHARED drag_engine.cpp)" in cmake)
check("Drag RPC configure starts or stops its own engine", '"configure"' in shell and '"start"' in shell and '"stop"' in shell and "DragNative.nativeStop()" in shell)
check("Drag client applies configuration then controls dedicated engine", "request(context.applicationContext, \"configure\"" in client and 'if (settings.enabled) "start" else "stop"' in client)

# Native Drag engine and trigger semantics.
check("Dedicated C++ Drag engine has its own JNI entry point", "Java_com_gamespace_app_DragNative_nativeRun" in cpp and "Java_com_gamespace_app_DragNative_nativeStop" in cpp)
check("Drag native stop exposes a stopping state before releasing EVIOCGRAB", 'setStatus("stopping · melepas touchscreen", 3)' in cpp and "EVIOCGRAB, 0" in cpp)
check("Drag native engine validates its independent versioned config fields", '\\"version\\"' in cpp and '\\"enabled\\"' in cpp and '\\"sizePx\\"' in cpp and '"sens.json"' not in cpp)
check("Drag finds direct MT-B touchscreen and creates uinput before grabbing", "INPUT_PROP_DIRECT" in cpp and "ABS_MT_SLOT" in cpp and cpp.index("createVirtualTouch(touch.fd, syntheticSlot)") < cpp.index("EVIOCGRAB, 1"))
check("Drag preserves the touchscreen's currently selected initial MT slot", "int currentSlot = 0" in cpp and "result.currentSlot = std::clamp(slot.value" in cpp and "touch.currentSlot - touch.minSlot" in cpp)
check("Drag validates spare slot and essential uinput axes", all(k in cpp for k in ["xConfigured", "yConfigured", "slotConfigured", "trackingConfigured", "UI_ABS_SETUP"]))
check("Drag config radius is derived from bubble diameter", "diameter * .5" in cpp and "config.radiusPx * config.radiusPx" in cpp)
check("Touch activation is checked against the current bubble circle and rotation", "bool inDragZone" in cpp and "config.centerX" in cpp and "config.centerY" in cpp and "config.rotation" in cpp)
check("Touch is detected on the first complete DOWN without a hold timer", "triggerStartedThisPacket" in cpp and "startDrag(virtualFd" in cpp and "kMoveIntervalUs" not in cpp[cpp.find("triggerStartedThisPacket") : cpp.find("triggerStartedThisPacket") + 1600])
check("Trigger contact is converted to one synthetic pointer rather than duplicated", "contact.suppressed = true" in cpp and "triggerSuppressed" in cpp and "mtContactAxis" in cpp and "startDrag" in cpp)
check("Original physical trigger position events are withheld from the game", "if ((triggerSuppressed || initialBuffered) && mtContactAxis) continue" in cpp)
check("Second and subsequent non-trigger fingers are forwarded unchanged", "forwardEvent(virtualFd, outgoing)" in cpp and "triggerSuppressed" in cpp)
check("Synthetic pointer uses one reserved multitouch slot and unique tracking ID", "syntheticSlot = touch.maxSlot + 1" in cpp and "chooseTrackingId" in cpp and "trackingCursor = touch.maxTracking" in cpp)
check("Drag strength controls upward speed", "pixelsPerSecond = 100.0 + config.strength * 17.0" in cpp and "advanceDrag" in cpp)
check("Drag trajectory advances continuously at approximately 120 Hz", "kMoveIntervalUs = 8333" in cpp and "advanceDrag(virtualFd" in cpp and "poll(&descriptor, 1, activeTick ? 3 : 24)" in cpp)
check("Drag direction follows device rotation", "case 1: drag.x += delta" in cpp and "case 2: drag.y += delta" in cpp and "case 3: drag.x -= delta" in cpp and "default: drag.y -= delta" in cpp)
check("Drag stops at screen boundary and does not wrap or restart", "std::clamp(drag.x" in cpp and "std::clamp(drag.y" in cpp and "needRestart" not in cpp and "kWrapDragAtEdge" not in cpp)
check("Synthetic pointer remains active at the edge until physical release", "if (std::abs(drag.x - oldX) < .5 && std::abs(drag.y - oldY) < .5) return true" in cpp and "releaseDrag" in cpp)
check("Physical trigger UP immediately releases the synthetic Drag contact", "releasedThisPacket[activeTriggerSlot]" in cpp and "releaseDrag(virtualFd, drag" in cpp)
check("Disabling Drag and stopping its process both release the pointer", "if (!config.enabled && drag.active)" in cpp and "DragNative.nativeStop()" in shell and "cleanupEngine" in cpp)
check("Virtual device current slot is restored after synthetic writes", "ABS_MT_SLOT, restoreSlotValue" in cpp and "forwardedCurrentSlotValue" in cpp)
check("Split physical DOWN packets retain X/Y until complete", "pendingHasX" in cpp and "pendingHasY" in cpp and "readyThisPacket" in cpp)
check("Configuration writes are atomic and capped at 4 KB", "renameTo(target)" in shell and "size <= 4096" in shell)
check("Native diagnostics distinguish EVIOCGRAB failure", "EVIOCGRAB" in cpp and "dedicated Drag native engine" in cpp)
check("Drag and Sensitivity have isolated native code and process entry points", "drag.json" not in sens_cpp and "DragNative" not in sens_cpp and "SensitivityNative" not in cpp and "SensitivityShellMain" not in shell)
check("Exactly one EVIOCGRAB owner exists in each dedicated engine", sens_cpp.count("EVIOCGRAB, 1") == 1 and cpp.count("EVIOCGRAB, 1") == 1)
check("Both native hosts wait for their engine thread to exit before ownership handoff", "thread.join(2_500L)" in shell and "thread.isAlive" in shell and "thread.join(2_500L)" in sensitivity_shell and "thread.isAlive" in sensitivity_shell)
check("Each native start refuses to overlap a process that is still stopping", 'nativeStatusCode() == 2' in shell and 'nativeStatusCode() == 2' in sensitivity_shell)
check("OverlayService hands exclusive touchscreen ownership to Drag and restores Sensitivity after OFF", "applyIndependentTouchRuntime" in service and "SensitivityShizukuClient.stop(this)" in service and "DragShizukuClient.apply(this, drag)" in service and "SensitivityShizukuClient.apply(this, sensitivity)" in service)
check("Sensitivity preferences remain saved while its engine is paused by Drag", "engine dijeda sementara selama Drag ON" in service and "SensitivitySettingsStore.save(this, settings)" in service)
check("Drag editor opens with both engines stopped/parked and restores the prior owner", "applyIndependentTouchRuntime(original.copy(enabled = false), sensitivity)" in service and "applyIndependentTouchRuntime(original, sensitivity)" in service)
check("Profile transitions refresh the dedicated Drag runtime", "ACTION_DRAG_REFRESH" in session and "refreshDragForCurrentProfile()" in service)
check("Service shutdown explicitly stops dedicated Drag and Sensitivity runtimes", "DragShizukuClient.disable(this)" in service and "SensitivityShizukuClient.stop(this)" in service)

# Retired active implementation references.
legacy_names = ["DragBubbleOverlay.kt", "DragEditorOverlay.kt", "DragInputController.kt", "DragShellEngine.kt", "TouchscreenInputMonitor.kt", "MacroDragEngine.kt", "DRAG_MAPPER_REBUILD_NOTES.md", "validate_drag_mapper.py"]
ACTIVE_SOURCE = ROOT / "app/src/main"
for name in legacy_names:
    check(f"Retired Drag implementation absent: {name}", not any(ACTIVE_SOURCE.rglob(name)))
legacy_tokens = ["DragInputController", "DragShellEngine", "TouchscreenInputMonitor", "MacroDragEngine", "DragMapper", "DragStudio"]
active_refs = []
for path in ACTIVE_SOURCE.rglob("*"):
    if path.is_file() and path.suffix in {".kt", ".java", ".xml"}:
        content = path.read_text(errors="ignore")
        for token in legacy_tokens:
            if token in content:
                active_refs.append((path, token))
check("No active reference to retired Drag engines or mappers", not active_refs)

# Thermal Filter removal and Monitor control relocation are preserved.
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
check("Thermal Filter manager, validator and obsolete guide remain deleted", not thermal_manager_path.exists() and not thermal_validator_path.exists() and not thermal_readme_path.exists() and "renderThermalFilterPanel" not in bubble and "Thermal Filter" not in bubble)
check("Legacy Thermal Filter matrix is compare-before-restored and old prefs are cleared", "restoreLegacyThermalMatrixIfNeeded" in color_manager and "sameMatrix(current, LEGACY_THERMAL_MATRIX)" in color_manager and "prefs.edit().clear().commit()" in color_manager)
check("Monitor Advanced Tools owns all seven metric ON/OFF controls", all(f'addMetricToggle(content, "{name}"' in monitor_panel for name in ["FPS", "CPU USAGE", "GPU CLOCK", "RAM USAGE", "TEMPERATURE", "BATTERY", "CLOCK"]) and "onMonitorMetricsChanged" in monitor_panel)
check("Quick Toggles retains only the global Monitor HUD switch", 'addToggle(content, "Monitor HUD"' in quick_panel and "addMetricToggle" not in quick_panel and "LIVE METRICS" not in quick_panel and "Thermal Filter" not in quick_panel)
check("Deprecated Monitor metric availability store is removed", not monitor_availability_path.exists() and "MonitorMetricAvailabilityStore" not in bubble + service)
check("Legacy Monitor Settings activity and layout are removed", not (JAVA / "MonitorSettingsActivity.kt").exists() and not (ROOT / "app/src/main/res/layout/activity_monitor_settings.xml").exists() and ".MonitorSettingsActivity" not in read(ROOT / "app/src/main/AndroidManifest.xml"))

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(f"{'PASS' if ok else 'FAIL'}: {name}")
print(f"\nResult: {len(checks)-len(failed)}/{len(checks)} checks passed")
if active_refs:
    for path, token in active_refs:
        print(f"DETAIL: {path.relative_to(ROOT)} contains {token}")
if failed:
    raise SystemExit(1)
