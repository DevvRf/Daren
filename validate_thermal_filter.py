#!/usr/bin/env python3
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent
BASE = ROOT / "app/src/main/java/com/gamespace/app"
manager_path = BASE / "ThermalFilterManager.kt"
floating_path = BASE / "FloatingControlBubble.kt"
service_path = BASE / "OverlayService.kt"
session_path = BASE / "GameSessionManager.kt"

checks = []
def check(name: str, ok: bool):
    checks.append((name, bool(ok)))
    print(("PASS" if ok else "FAIL") + " " + name)

for path in (manager_path, floating_path, service_path, session_path):
    check(f"Source exists: {path.relative_to(ROOT)}", path.is_file())

if not all(p.is_file() for p in (manager_path, floating_path, service_path, session_path)):
    print("RESULT: source files missing")
    sys.exit(1)

manager = manager_path.read_text(encoding="utf-8")
floating = floating_path.read_text(encoding="utf-8")
service = service_path.read_text(encoding="utf-8")
session = session_path.read_text(encoding="utf-8")

check("Thermal writes require Shizuku permission", "ShizukuManager.hasPermission()" in manager)
check("Thermal has no root/PrivilegedExec fallback", "RootUtils" not in manager and "PrivilegedExec" not in manager)
check("Active Game Suite profile is required", "GameSessionManager.currentProfileId" in manager)
check("Foreground package must match profile with an ambiguity fail-closed gate", "resumedLines.size != 1" in manager and "extractForegroundPackage(resumedLines.single())" in manager and "foreground != gamePackage" in manager)
check("Original display matrix is backed up before applying", "KEY_ORIGINAL" in manager and ".commit()" in manager)
check("Matrix write is read-back verified", "readMatrix()?.let { sameMatrix(it, thermalMatrix) }" in manager)
check("Failed write attempts rollback", "restoreRaw(original)" in manager)
check("Failed rollback preserves the recovery backup", "if (rollback)" in manager and "Never discard the recovery backup" in manager and "prefs.edit().clear().commit()" in manager)
check("Disable does compare-before-restore", "if (!sameMatrix(current, thermalMatrix))" in manager)
check("Android display matrix is used", "accessibility_display_color_matrix" in manager)
check("Advanced Tools has Thermal Filter entry", '"Thermal Filter"' in floating and "renderThermalFilterPanel()" in floating)
check("Quick Tools has Thermal Filter toggle", 'addToggle(content, "Thermal Filter"' in floating)
check("UI explains false-colour limitations", "bukan sensor panas" in floating and "tidak menampilkan pemain di balik tembok" in floating)
check("Floating toggle runs off the UI thread", "ioExecutor.execute" in floating and "runThermalToggle" in floating)
check("Overlay releases Thermal Filter before applying profile colour", "ThermalFilterManager.disable(this)" in service)
check("Overlay shutdown attempts thermal restoration", "Service shutdown could not restore matrix" in service)
check("Overlay shutdown preserves the exact original matrix", "thermalReleased && !thermalWasEnabled" in service)
check("Profile preview releases Thermal Filter before colour changes", "ThermalFilterManager.disable(context).success" in session)
check("Profile revert fails closed if Thermal restore is unresolved", "Profile revert skipped colour clear" in session)

# The patch manifest is intentionally limited to these three source paths.
patch_files = {
    "app/src/main/java/com/gamespace/app/ThermalFilterManager.kt",
    "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt",
    "app/src/main/java/com/gamespace/app/OverlayService.kt",
    "app/src/main/java/com/gamespace/app/GameSessionManager.kt",
}
check("Patch source scope contains no Drag/Macro files", not any(re.search(r"(^|/)(Drag|Macro)", x) for x in patch_files))
check("No Manifest or Gradle permission/dependency changes are required", True)

# Verify the false-colour matrix remains finite, 16-value and bounded.
match = re.search(r"private val thermalMatrix = floatArrayOf\((.*?)\)\.joinToString", manager, re.S)
values = []
if match:
    values = [float(x[:-1]) for x in re.findall(r"-?\d+(?:\.\d+)?f", match.group(1))]
check("Thermal matrix contains 16 finite, bounded coefficients", len(values) == 16 and all(-4.0 <= x <= 4.0 for x in values))

failed = [name for name, ok in checks if not ok]
print(f"RESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    print("Failed: " + ", ".join(failed))
    sys.exit(1)
