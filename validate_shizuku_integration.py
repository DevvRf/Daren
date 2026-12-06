#!/usr/bin/env python3
"""Source-level checks: Shizuku shell integration; retired Drag feature is absent."""
import pathlib, re, sys

root = pathlib.Path(__file__).parent
src = root / "app/src/main/java/com/gamespace/app"
fails = []

def check(name, ok):
    print(("  ✓ " if ok else "  ✗ ") + name)
    if not ok:
        fails.append(name)

manager = (src / "ShizukuManager.kt").read_text()
all_kt = "\n".join(p.read_text() for p in src.glob("*.kt"))

check("no AIDL directory", not (root / "app/src/main/aidl").exists())
check("no UserServiceImpl / IUserService anywhere", "UserServiceImpl" not in all_kt and "IUserService" not in all_kt)
check("no bindUserService / UserServiceArgs", "Shizuku.bindUserService" not in all_kt and "UserServiceArgs" not in all_kt)
check("legacy UniversalDrag/RawTouchscreen classes removed", not any("UniversalDrag" in n.name or "RawTouchscreen" in n.name for n in src.glob("*.kt")))
check("no leftover legacy continuous-drag references", not re.search(r"UniversalDrag|RawTouchscreen|stopContinuousDrag|prepareContinuousDrag|getDragState", all_kt))
check("retired Drag implementation is absent", not re.search(r"Drag(Runtime|Mapping|Studio|Shizuku|Bubble|Editor|Settings|Input|Shell)|ACTION_SET_DRAG_ENABLED|TouchscreenInputMonitor", all_kt))
check("Floating Panel no longer exposes Drag controls", "Drag Studio" not in (src / "FloatingControlBubble.kt").read_text() and '"Drag"' not in (src / "FloatingControlBubble.kt").read_text())
check("Macro runtime remains available after Drag removal", "MacroShizukuClient" in all_kt and (src / "MacroShellEngine.kt").exists())
check("basic permission readiness remains separate from runtime readiness", "fun isReady(): Boolean = hasPermission()" in manager and "fun areRuntimeProcessesReady(): Boolean" in manager)
check("Gate READY requires Macro and Sensitivity RPC prewarm", "MacroShizukuClient.prewarmNow(context)" in manager and "SensitivityShizukuClient.prewarmNow(context)" in manager and "runtimeProcessesReady = error == null" in manager)
check("exec uses Shizuku newProcess", "newProcess" in manager and "fun exec(command: String): String?" in manager)
check("exec has timeout", "EXEC_TIMEOUT_MS" in manager)
check("newProcess readiness API is consistent", all(k in manager for k in ["fun ensureReady", "fun isReady", "fun awaitReady", "fun execWhenReady", "fun lastError"]))
check("application initializes manager", "ShizukuManager.initialize" in (src / "GameSuiteApplication.kt").read_text())
check("aidl build feature off", "aidl = true" not in (root / "app/build.gradle.kts").read_text())

if fails:
    print(f"FAILED: {len(fails)} check(s)")
    sys.exit(1)
print("PASS: source-level checks (belum menggantikan build Gradle & tes di HP)")
