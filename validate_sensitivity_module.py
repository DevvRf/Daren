#!/usr/bin/env python3
"""Regression checks for the standalone Sensitivity feature and its Shizuku runtime."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
CPP = ROOT / "app/src/main/cpp"

ui = (JAVA / "FloatingControlBubble.kt").read_text()
service = (JAVA / "OverlayService.kt").read_text()
settings = (JAVA / "SensitivitySettings.kt").read_text()
runtime = (JAVA / "TouchFeatureSettings.kt").read_text()
advanced = (JAVA / "SensitivityAdvancedOverlay.kt").read_text()
focus = (JAVA / "SensitivityFocusOverlay.kt").read_text()
client = (JAVA / "SensitivityShizukuClient.kt").read_text()
shell = (JAVA / "SensitivityShellMain.kt").read_text()
native = (CPP / "sensitivity_engine_v2.cpp").read_text()
cmake = (CPP / "CMakeLists.txt").read_text()
workflow = (ROOT / ".github/workflows/build-apk.yml").read_text()
manager = (JAVA / "ShizukuManager.kt").read_text()
macro = (JAVA / "MacroShizukuClient.kt").read_text()

checks = []
def check(label, ok):
    checks.append((label, bool(ok)))

check("Sensitivity remains available from Quick Toggles",
      'addToggle(content, "Sensitivity"' in ui and "toggleSensitivityFromBubble" in service)
check("Sensitivity opens its dedicated editor",
      "SensitivityAdvancedOverlay(" in ui and "openSensitivityAdvanced(initial)" in ui)
check("Redline Sensitivity uses the new dark neon Focus-only workspace",
      all(x in advanced for x in ["REDLINE  /  FOCUS CORE", "FocusPreview", "FOCUS FIELD", "EDIT FOCUS AREA", "SAVE CONFIGURATION"]))
check("X/Y scales are capped at 2.00x with 0.01x steps",
      "max = 150" in advanced and "coerceIn(0.5f, 2f)" in advanced and "progress.coerceIn(0, 150)" in advanced)
check("Focus is the only supported Sensitivity area mode",
      'mode = "focus"' in settings and 'mode = "focus"' in advanced and '"left" to' not in advanced and '"right" to' not in advanced)
check("Acceleration and smoothing controls remain connected",
      "draft.acceleration" in advanced and "addSmoothing(responseCard)" in advanced)
check("Focus-area editor remains separate and movable",
      "SensitivityFocusOverlay" in ui and "focusCx" in settings and "focusRadius" in settings)
check("Sensitivity settings are stored independently",
      "object SensitivitySettingsStore" in settings and "gamesuite_sensitivity_v2" in settings)
check("Touch runtime only serializes Sensitivity values",
      "data class TouchRuntimeSettings" in runtime and "val sensitivity: SensitivitySettings" in runtime
      and all(x in runtime for x in ['put("sx"', 'put("sy"', 'put("accel"', 'put("smoothing"']))
check("Removed touch profiles are absent from the UI and service",
      all(x not in ui + service + runtime for x in [
          "Drag Control", "Stable Aim", "DragSettings", "StableAimSettings",
          "TouchFeatureKind", "TouchProfileSettings", "TouchProfileBubbleOverlay"
      ]))
check("Removed touch-profile source files and old combined native engine are absent",
      not (JAVA / "TouchFeatureAdvancedOverlay.kt").exists()
      and not (JAVA / "TouchProfileBubbleOverlay.kt").exists()
      and not (CPP / "gscore_touch_engine.cpp").exists())
check("Native build uses the standalone Sensitivity source",
      "sensitivity_engine_v2.cpp" in cmake and "gscore_touch_engine.cpp" not in cmake)
check("Native engine hard-caps X/Y at 2.00x and always selects Focus mode",
      ".5f, 2.f" in native and "next.mode = 3;" in native and "next.mode = 0;" not in native and "next.mode = 1;" not in native)
check("Native engine keeps the Sensitivity X/Y, acceleration, smoothing and focus paths",
      all(x in native for x in [
          "inSensitivityArea", "slot.config.enabled", "slot.config.accel",
          "slot.config.smoothing", "ABS_MT_POSITION_X", "ABS_MT_POSITION_Y"
      ]))
check("Native engine still grabs/releases the physical touchscreen safely",
      "EVIOCGRAB, 1" in native and "EVIOCGRAB, 0" in native and "UI_DEV_DESTROY" in native)
check("Native engine contains no Drag or Stable Aim profile parser",
      all(x not in native for x in ["dragOn", "stableOn", "dragStrength", "stableStrength", "Zayon"]))
check("Sensitivity uses a persistent Shizuku app_process RPC host",
      "newProcessMethod.invoke" in client and "app_process" in client
      and "RESPONSE_TIMEOUT_MS" in client and "ZipFile(apk)" in shell)
check("Native engine confirms readiness before reporting Sensitivity ON",
      "nativeStatusCode" in shell and "nativeCode != 2" in shell and "nativePrepare()" in shell)
check("Shizuku warm-up retains Macro and Sensitivity only",
      "MacroShizukuClient.prewarmNow(context)" in manager
      and "SensitivityShizukuClient.prewarmNow(context)" in manager
      and "MacroShizukuClient" in macro)
check("APK workflow still checks the Sensitivity library for supported ABIs in both editions",
      ("Verify Sensitivity native library is packaged" in workflow
       or "Verify Sensitivity native library in both editions" in workflow)
      and all(x in workflow for x in ["arm64-v8a", "armeabi-v7a", "x86_64", "libgscore_touch.so"])
      and ("assembleDebug --no-daemon" in workflow
           or ("gradle assemblePublicDebug --no-daemon --max-workers=1" in workflow
               and "gradle assembleDeveloperDebug --no-daemon --max-workers=1" in workflow)))

for i, (label, ok) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks)} {label}")
failed = [label for label, ok in checks if not ok]
print(f"RESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
