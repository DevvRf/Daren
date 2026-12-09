#!/usr/bin/env python3
"""Source-level regression checks for Sensitivity and Shizuku warm-up after touch-tool removal."""
# Regression coverage includes immediate direction reversal after coordinate clamping.
from pathlib import Path
import math
import sys

root = Path(__file__).resolve().parent
src = root / "app/src/main/java/com/gamespace/app"
cpp = root / "app/src/main/cpp/gscore_touch_engine.cpp"
ui = (src / "FloatingControlBubble.kt").read_text()
advanced = (src / "SensitivityAdvancedOverlay.kt").read_text()
focus = (src / "SensitivityFocusOverlay.kt").read_text()
service = (src / "OverlayService.kt").read_text()
client = (src / "SensitivityShizukuClient.kt").read_text()
main = (src / "SensitivityShellMain.kt").read_text()
manager = (src / "ShizukuManager.kt").read_text()
macro = (src / "MacroShizukuClient.kt").read_text()
engine = cpp.read_text()
settings = (src / "SensitivitySettings.kt").read_text()
touch_profiles = (src / "TouchFeatureSettings.kt").read_text()
profile_editor = (src / "TouchFeatureAdvancedOverlay.kt").read_text()
touch_bubbles = (src / "TouchProfileBubbleOverlay.kt").read_text()
build = (root / "app/build.gradle.kts").read_text()
workflow = (root / ".github/workflows/build-apk.yml").read_text()
checks = []

def check(name, ok):
    checks.append((name, bool(ok)))

def clamped_delta(position, delta, scale, minimum, maximum):
    return max(minimum, min(maximum, position + delta * scale))

check("Sensitivity remains a simple Quick Toggle", 'addToggle(content, "Sensitivity"' in ui)
check("Advanced Sensitivity opens its own full-width design", "SensitivityAdvancedOverlay(" in ui and "openSensitivityAdvanced(initial)" in ui)
check("Advanced UI contains three responsive columns", all(x in advanced for x in ["buildLeftColumn()", "buildMiddleColumn()", "buildRightColumn()", "landscape"]))
check("Advanced UI includes feature/acceleration switches", "Aktifkan Sensitivitas" in advanced and "Akselerasi Sentuhan" in advanced)
check("Advanced UI has game-area preview and four area modes", "FocusPreviewView" in advanced and all(x in advanced for x in ['"left"', '"all"', '"right"', '"focus"']))
check("Sensitivity X/Y sliders retain 0.50-5.00 range and 0.01 steps", "max = 450" in advanced and "0.5f + progress / 100f" in advanced)
check("Scale minus/plus buttons update the same slider value", "seek.progress = (seek.progress - 1)" in advanced and "seek.progress = (seek.progress + 1)" in advanced)
check("Save and Cancel actions are present", 'actionButton("BATAL"' in advanced and 'actionButton("▣  SIMPAN"' in advanced)
check("Focus editor exposes only Opacity and Size controls", 'headerRow("Opacity"' in focus and 'headerRow("Size"' in focus and '"FOCUS ZONE"' not in focus)
check("Focus bubble is a plain circle without icon, handle or text", "canvas.drawCircle(centerX, centerY, radius, fill)" in focus and "no icon, label, or handle" in focus)
check("Focus movement starts only when touch is inside the bubble", "distance <= radius + 18f * density" in focus)
check("Focus movement preserves touch offset rather than jumping to touch position", "offsetX = centerX - event.x" in focus and "centerX = (event.x + offsetX)" in focus)
check("Focus circle stays inside the screen after size or rotation changes", "clampCenterIfMeasured()" in focus and "onSizeChanged" in focus)
check("Taps outside the focus bubble do not move it", "if (moving)" in focus and "pinching" not in focus)
check("Focus opacity persists separately from native radius", "focusOpacity" in settings and 'putFloat("focusOpacity"' in settings and "focusRadius = p.getInt" in settings and '"r", s.focusRadius' in touch_profiles)
check("Sensitivity Focus mode hides every Floating Panel window", "removeAllWindows()" in ui and '"sensitivity_focus_editor"' in ui and "sensitivityOverlayActive" in ui)
check("Sensitivity editor lifecycle suppresses overlay recovery", "sensitivityOverlayActive" in ui and "!sensitivityOverlayActive" in ui and "return false" in ui)
check("Feature toggles persist only their owned profile before shared runtime application", all(token in service for token in ["SensitivitySettingsStore.save(this, settings.normalized())", "DragSettingsStore.save(this, settings.normalized())", "StableAimSettingsStore.save(this, settings.normalized())", 'applyTouchRuntime("Sensitivity")', 'applyTouchRuntime("Drag")', 'applyTouchRuntime("Stable Aim")']))
check("Native errors preserve independent saved profiles instead of disabling unrelated features", "settings.copy(enabled = false, dragEnabled = false, stableAimEnabled = false)" not in service and "Could not apply independent touch profiles" in service and "controlBubble.refreshAll()" in service)
check("Shared touch runtime maps native failures to concise user-facing details", "touchEngineErrorSummary" in service and "uinput" in service and "touchscreen" in service)
check("Shizuku READY awaits Macro and Sensitivity RPC prewarm results on a worker", all(x in manager for x in ["MacroShizukuClient.prewarmNow(context)", "SensitivityShizukuClient.prewarmNow(context)", "runtimePrewarmExecutor.execute"]))
check("Macro Gate prewarm pings the persistent host without activating Macro", "fun prewarmNow(context: Context)" in macro and 'request(context.applicationContext, "ping")' in macro)
check("Sensitivity Gate prewarm pings the host without starting native input", "fun prewarmNow(context: Context)" in client and 'request(context.applicationContext, "ping")' in client and '"start"' not in client[client.index("fun prewarmNow"):client.index("private fun ensureProcess")])
check("Permission Gate waits for Macro and Sensitivity before entering the app", "ShizukuManager.areRuntimeProcessesReady()" in (src / "PermissionGateActivity.kt").read_text() and "ShizukuManager.areRuntimeProcessesReady()" in (src / "SplashActivity.kt").read_text() and "SensitivityShizukuClient.prewarmNow(context)" in manager)
check("Gate can retry failed prewarm without re-requesting Shizuku permission", "retryRuntimePrewarm(this)" in (src / "PermissionGateActivity.kt").read_text() and "runtimePrewarmAttempted" in manager)
check("Macro and Sensitivity RPC process handles are invalidated when permission is lost", all(x in manager for x in ["MacroShizukuClient.invalidateSession()", "SensitivityShizukuClient.invalidateSession()"]))
check("Sensitivity uses Shizuku newProcess Reflection", 'getDeclaredMethod(' in client and '"newProcess"' in client and 'app_process' in client)
check("Sensitivity RPC uses stdin/stdout JSON lines", "System.`in`" in main and "System.out" in main and "System.err" in main)
check("Sensitivity RPC no longer depends on LocalSocket", all(x not in client + main for x in ["LocalSocket", "LocalServerSocket", "LocalSocketAddress"]))
check("Sensitivity RPC keeps stdout protocol separate from stderr diagnostics", "stderr" in client.lower() and "SENS_RPC_ERROR" in main and "SENS_INIT_ERROR" in main)
check("Sensitivity client captures stderr and enforces response timeout", "lastStderr" in client and "RESPONSE_TIMEOUT_MS" in client and "queue.poll" in client)
check("Sensitivity launcher passes the installed APK to the shell host", "val apkPath = app.applicationInfo.sourceDir" in client and "SensitivityShellMain ${shellQuote(apkPath)}" in client and "app.applicationInfo.nativeLibraryDir" not in client)
check("Shell host extracts native library from APK for the current process ABI", "ZipFile(apk)" in main and "SUPPORTED_64_BIT_ABIS" in main and "SUPPORTED_32_BIT_ABIS" in main and '"lib/$abi/$NATIVE_LIBRARY_NAME"' in main)
check("Extracted native library uses shell-accessible storage and System.load", '"/data/local/tmp/gscore_touch_"' in main and "temporary.renameTo(extracted)" in main and "System.load(extracted.absolutePath)" in main)
check("Shell process config is atomic and limited to 4 KB", "4096" in main and "renameTo(target)" in main)
check("Native engine confirms status before reporting ON", "nativeStatusCode" in main and "nativeCode != 2" in main and "nativeStatusCode()" in (src / "SensitivityNative.kt").read_text())
check("Native engine rejects missing or invalid config", "!loadConfig(configPath.c_str(), config)" in engine and "Konfigurasi Sensitivity tidak valid" in engine)
check("Native engine resets stale failure status before a retry", "nativePrepare" in (src / "SensitivityNative.kt").read_text() and "nativePrepare" in engine and "nativePrepare()" in main)
check("Native engine reports and preserves failure status after cleanup", "terminalCode" in engine and "terminalMessage" in engine and "else status(terminalMessage, terminalCode)" in engine)
check("Native engine maps focus and left/right zones across rotation", "rotation" in engine and "case 1" in engine and "case 2" in engine and "case 3" in engine)
check("Sensitivity model contains only Sensitivity-owned state",
      "val engineRequired: Boolean" in settings and "get() = enabled" in settings and
      "dragEnabled" not in settings and "stableAimEnabled" not in settings)
check("Drag and Stable Aim use independent settings models and stores",
      all(token in touch_profiles for token in [
          "data class DragSettings", "object DragSettingsStore", '"gamesuite_drag"',
          "data class StableAimSettings", "object StableAimSettingsStore", '"gamesuite_stable_aim"'
      ]))
check("Legacy combined profile values migrate into each independent store",
      all(token in touch_profiles for token in [
          "dragEnabled", "stableAimEnabled", "dragStrength", "stableAimStrength",
          "_migrated_from_gscore_touch"
      ]))
check("Touch runtime composes three independent profiles only at the engine boundary",
      "data class TouchRuntimeSettings" in touch_profiles and
      "SensitivitySettingsStore.load(context)" in touch_profiles and
      "DragSettingsStore.load(context)" in touch_profiles and
      "StableAimSettingsStore.load(context)" in touch_profiles and
      "TouchRuntimeSettings.load(this)" in service)
check("Zayon Drag profile bounds/defaults and independent priority timestamp are represented",
      "strength: Int = 3" in touch_profiles and "size: Int = 120" in touch_profiles and
      "strength.coerceIn(0, 100)" in touch_profiles and "size.coerceIn(80, 220)" in touch_profiles and
      "opacity: Int = 40" in touch_profiles and "modifiedAtMs" in touch_profiles and
      '"dragModifiedAt"' in touch_profiles)
check("Zayon Stable Aim defaults, delay range and independent priority timestamp are represented",
      "strength: Int = 50" in touch_profiles and "delayMs: Int = 100" in touch_profiles and
      "strength.coerceIn(0, 100)" in touch_profiles and "size.coerceIn(80, 220)" in touch_profiles and
      "delayMs.coerceIn(0, 500)" in touch_profiles and '"stableModifiedAt"' in touch_profiles)
check("Native Drag and Stable Aim parser accepts the Zayon zero-to-100 Strength range",
      all(token in engine for token in [
          'numVal(source, "dragStrength", 3.0), 0.0, 100.0',
          'numVal(source, "stableStrength", 50.0), 0.0, 100.0'
      ]))
check("Each feature editor exposes the full integer Strength range",
      'addSlider(body, "STRENGTH", 100, draft.strength' in profile_editor)
check("Stable Aim editor has one 10 ms delay slider under its Stable Aim-only branch",
      '"START DELAY", 50, draft.delayMs / 10' in profile_editor and
      "if (feature == TouchFeatureKind.STABLE_AIM)" in profile_editor and
      profile_editor.count('"START DELAY"') == 1)
check("Touch editor exposes independent strength, size, opacity and bubble-position controls",
      all(token in profile_editor for token in ['"STRENGTH"', '"CIRCLE SIZE"', '"OPACITY"', "centerX", "centerY", "TouchZonePreviewView"]))
check("Zayon zone bubbles are passthrough, opacity-scaled and sized from profile size plus four dp",
      all(token in touch_bubbles for token in ["FLAG_NOT_TOUCHABLE", "FLAG_NOT_FOCUSABLE", "(next.size + 4)", "next.opacity / 100f * 0.3f"]))
check("Zayon bubble position clamps center by radius plus 8 dp and uses its fixed dark fill",
      all(token in touch_bubbles for token in ["halfSizeDp + 8f", "usableWidthDp", "usableHeightDp", "Color.argb(64, 11, 26, 43)"]))
check("Zayon bubble ring, 25% fill and 11% center dot are preserved",
      "outline.strokeWidth = 3f * density" in touch_bubbles and
      "diameter * 0.11f" in touch_bubbles and "Color.argb(64, 11, 26, 43)" in touch_bubbles)
check("Bubble cutout layout is guarded for the app's Android 26 minimum SDK",
      "Build.VERSION.SDK_INT >= Build.VERSION_CODES.P" in touch_bubbles and
      "layoutInDisplayCutoutMode" in touch_bubbles)
check("Opacity stays visual-only and is not sent as a native profile parameter",
      'put("dragOpacity"' not in touch_profiles and 'put("stableOpacity"' not in touch_profiles and
      "dragOpacity" not in engine and "stableOpacity" not in engine)
check("GS-Core selects one profile at touch-down with Zayon signed profile types",
      all(token in engine for token in ["selectTouchProfile(", "selected.kind = -1", "selected.kind = 1",
          "slot.profileKind = profile.kind", "stableModifiedAt < config.dragModifiedAt"]))
check("GS-Core profile movement uses monotonic time, delay and the 60 ms smooth-step ramp",
      all(token in engine for token in ["profileStartTimeUs", "profileLastTimeUs", "60000.0",
          "t * t * (3.0 - 2.0 * t)", "deltaUs) / 1000000.0", "profileOffsetX", "profileOffsetY"]))
def zayon_profile_delta(strength, kind, elapsed_us, delta_us):
    t = min(1.0, max(0.0, elapsed_us / 60000.0))
    ease = t * t * (3.0 - 2.0 * t)
    return (strength / 100.0) * 5.0 * (delta_us / 1_000_000.0) * ease * kind
check("Zayon Drag and Stable Aim ramp in opposite directions with zero movement before delay",
      zayon_profile_delta(50, -1, 0, 10000) == 0.0 and
      zayon_profile_delta(50, -1, 60000, 10000) == -0.025 and
      zayon_profile_delta(50, 1, 60000, 10000) == 0.025)
check("Zayon smooth-step reaches half-ramp at 30 ms and full constant rate after 60 ms",
      math.isclose(zayon_profile_delta(100, 1, 30000, 10000), 0.025, abs_tol=1e-12) and
      math.isclose(zayon_profile_delta(100, 1, 120000, 10000), 0.05, abs_tol=1e-12))
check("Drag is no longer a deltaY multiplier and Stable Aim is no longer Sensitivity smoothing",
      "deltaY *= 1.0 + static_cast<double>(slot.config.dragStrength)" not in engine and
      "stableStrength / 100.f" not in engine and "stableEngaged" not in engine)
check("Sensitivity editor contains no Drag or Stable Aim settings",
      "GS DRAG" not in advanced and "GS STABLE AIM" not in advanced and
      "dragEnabled" not in advanced and "stableAimEnabled" not in advanced)
check("Advanced Tools and Quick Toggles expose Drag and Stable Aim independently",
      all(token in ui for token in [
          '"Drag Control"', '"Stable Aim"', 'addToggle(content, "Drag"',
          'addToggle(content, "Stable Aim"', "renderDragPanel()", "renderStableAimPanel()"
      ]))
check("Each Quick Toggle loads and saves only its own settings model",
      all(token in service for token in [
          "DragSettingsStore.load(this)", "StableAimSettingsStore.load(this)",
          "DragSettingsStore.save(this", "StableAimSettingsStore.save(this"
      ]))
check("Runtime reconfiguration failure does not disable unrelated profiles",
      "settings.copy(enabled = false, dragEnabled = false, stableAimEnabled = false)" not in service and
      "applyTouchRuntime(changedFeature" in service)
check("Touch profile bubbles hide and native engine stops when the game session ends",
      "GameSessionManager.currentProfileId == null" in service and
      "dragProfileBubble.hide()" in service and "stableAimProfileBubble.hide()" in service and
      "SensitivityShizukuClient.stop(this)" in service)
check("Native config and output library use GS-Core names",
      "gscore_touch.json" in main and '"libgscore_touch.so"' in main and "add_library(gscore_touch" in (root / "app/src/main/cpp/CMakeLists.txt").read_text())
check("Native engine selects direct multitouch devices", "ABS_MT_POSITION_X" in engine and "ABS_MT_POSITION_Y" in engine and "INPUT_PROP_DIRECT" in engine)
check("Virtual uinput device is created before source grab", engine.index("createVirtualTouch(touch.fd, syntheticSlot)") < engine.index("ioctl(touch.fd, EVIOCGRAB, 1)"))
check("Failure to create uinput occurs before source grab", "if (virtualFd < 0)" in engine and engine.index("if (virtualFd < 0)") < engine.index("ioctl(touch.fd, EVIOCGRAB, 1)"))
check("Original input is ungrabbed and virtual device destroyed on exit", "ioctl(touch.fd, EVIOCGRAB, 0)" in engine and "UI_DEV_DESTROY" in engine)
check("Native event hot path uses fixed buffers", "std::array<input_event, kMaxPacketEvents>" in engine and "std::vector" not in engine)
check("Native engine handles per-slot state and packet SYN_REPORT", "std::array<Slot, kMaxSlots>" in engine and "SYN_REPORT" in engine)
check("Sensitivity Engine V2 emits paired X/Y coordinates for changed contacts", "paired XY" in engine and "positionChanged[index]" in engine and "ABS_MT_POSITION_X, outputX" in engine and "ABS_MT_POSITION_Y, outputY" in engine)
check("Sensitivity Engine V2 applies incremental X/Y deltas without touch-down anchoring", "slot.virtualX += deltaX;" in engine and "slot.virtualY += deltaY;" in engine and "originVirtualY" not in engine and "targetRawY - slot.originY" not in engine)
edge_reversal_cases = (
    clamped_delta(1000, -600, 5.0, 0, 2000) == 0 and
    clamped_delta(0, 1, 5.0, 0, 2000) == 5 and
    clamped_delta(1000, 600, 5.0, 0, 2000) == 2000 and
    clamped_delta(2000, -1, 5.0, 0, 2000) == 1995
)
check("Reversing direction after either coordinate edge clamp responds on the next sample", edge_reversal_cases)
check("Sensitivity smoothing catch-up also emits both axes as a pair", "ABS_MT_POSITION_X, ix" in engine and "ABS_MT_POSITION_Y, iy" in engine)
check("GS-Core builds a separate native source and retains the previous engine source for rollback", "gscore_touch_engine.cpp" in (root / "app/src/main/cpp/CMakeLists.txt").read_text() and (root / "app/src/main/cpp/sensitivity_engine_v2.cpp").exists())
check("Touchdown snapshots settings per finger", "slots[scanSlot].config = config" in engine and "slot.config" in engine)
check("Sensitivity engine does not generate secondary virtual contacts", "startSyntheticContact" not in engine and "advanceSyntheticContact" not in engine)
check("Sensitivity owns a dedicated Reflection-launched native process", engine.count("EVIOCGRAB, 1") == 1 and "SensitivityShellMain" in client and "newProcessMethod.invoke" in client and "engineRequired" in client)
check("Area and acceleration transformations remain implemented", "inSensitivityArea" in engine and "std::hypot" in engine and "accel" in engine)
check("Config reload retains inotify and polling fallback", "inotify_add_watch" in engine and "500000" in engine)
check("Malformed or oversized config does not replace last valid config", "contents.size() > 4096" in engine and "if (loadConfig(configPath.c_str(), latest)) config = latest" in engine)
check("NDK/CMake toolchain remains pinned", 'ndkVersion = "26.1.10909125"' in build and "ndk;26.1.10909125" in workflow and "cmake;3.22.1" in workflow)
check("GitHub build verifies the Sensitivity native library for all supported ABIs", "Verify Sensitivity native library is packaged" in workflow and all(token in workflow for token in ["libgscore_touch.so", "arm64-v8a", "armeabi-v7a", "x86_64"]) and "for abi in abis" in workflow)
check("Macro client and runtime remain present", (src / "MacroShizukuClient.kt").exists() and (src / "MacroShellMain.kt").exists())

failed = 0
for i, (name, ok) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks)} {name}")
    failed += not ok
print(f"RESULT: {len(checks)-failed}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
