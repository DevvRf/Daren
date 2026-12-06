#!/usr/bin/env python3
"""Source-level checks: Shizuku shell integration; old UniversalDrag implementation is absent."""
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
check("new Drag Mapper uses the dedicated Shizuku client", "DragRuntimeClient" in all_kt and "DragRuntimeEngine" in all_kt)
check("READY follows permission only", "fun isServiceReady(): Boolean = hasPermission()" in manager)
check("exec uses Shizuku newProcess", "newProcess" in manager and "fun exec(command: String): String?" in manager)
check("exec has timeout", "EXEC_TIMEOUT_MS" in manager)
check("compat API kept", all(k in manager for k in ["fun ensureServiceBound", "fun rebindUserService", "fun awaitServiceReady", "fun execWhenReady", "fun lastBindError"]))
check("application initializes manager", "ShizukuManager.initialize" in (src / "GameSuiteApplication.kt").read_text())
check("aidl build feature off", "aidl = true" not in (root / "app/build.gradle.kts").read_text())

if fails:
    print(f"FAILED: {len(fails)} check(s)")
    sys.exit(1)
print("PASS: source-level checks (belum menggantikan build Gradle & tes di HP)")
