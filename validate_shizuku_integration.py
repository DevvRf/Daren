#!/usr/bin/env python3
"""Source-level checks: Shizuku shell integration after touch-tool removal."""
import pathlib, sys

root = pathlib.Path(__file__).parent
src = root / "app/src/main/java/com/gamespace/app"
fails = []

def check(name, ok):
    print(("  ✓ " if ok else "  ✗ ") + name)
    if not ok:
        fails.append(name)

manager = (src / "ShizukuManager.kt").read_text()
executor = (src / "ShizukuOnlyExecutor.kt").read_text()
gate = (src / "ShizukuFeatureGate.kt").read_text()
all_kt = "\n".join(p.read_text() for p in src.glob("*.kt"))

check("no AIDL directory", not (root / "app/src/main/aidl").exists())
check("all Shizuku shell commands are blocked until runtime processes are READY", "areRuntimeProcessesReady" in executor)
check("premium core gate explains Shizuku activation and preserves ordinary game access",
      all(x in gate for x in ["ACTIVATE SHIZUKU", "EXTRA_OPEN_CORE_SUPPORT", "GAME SESSION REMAINS AVAILABLE WITHOUT SHIZUKU"]))
check("no UserServiceImpl / IUserService anywhere", "UserServiceImpl" not in all_kt and "IUserService" not in all_kt)
check("no bindUserService / UserServiceArgs", "Shizuku.bindUserService" not in all_kt and "UserServiceArgs" not in all_kt)
check("Macro runtime remains available", "MacroShizukuClient" in all_kt and (src / "MacroShellEngine.kt").exists())
check("Shizuku Gate prewarms only Macro and Sensitivity", all(x in manager for x in ["MacroShizukuClient.prewarmNow(context)", "SensitivityShizukuClient.prewarmNow(context)"]))
check("basic permission readiness remains separate from runtime readiness", "fun isReady(): Boolean = hasPermission()" in manager and "fun areRuntimeProcessesReady(): Boolean" in manager)
check("exec uses Shizuku newProcess", "newProcess" in manager and "fun exec(command: String): String?" in manager)
check("exec has timeout", "EXEC_TIMEOUT_MS" in manager)
check("newProcess readiness API is consistent", all(k in manager for k in ["fun ensureReady", "fun isReady", "fun awaitReady", "fun execWhenReady", "fun lastError"]))
check("application initializes manager", "ShizukuManager.initialize" in (src / "GameSuiteApplication.kt").read_text())
check("Sensitivity Shizuku uses the Public CubeReactor data directory",
      '"/data/local/tmp/$applicationId/gscore_touch.json"' in
      (src / "SensitivityShellMain.kt").read_text())
check("Sensitivity Shizuku validates Public and Developer application IDs",
      all(x in (src / "SensitivityShellMain.kt").read_text()
          for x in ['"com.cubecore.dr"', '"com.cubecore.dr.developer"']))
check("Sensitivity client passes the installed application ID to app_process",
      "shellQuote(applicationId)" in (src / "SensitivityShizukuClient.kt").read_text())
check("aidl build feature off", "aidl = true" not in (root / "app/build.gradle.kts").read_text())

if fails:
    print(f"FAILED: {len(fails)} check(s)")
    sys.exit(1)
print("PASS: source-level checks (belum menggantikan build Gradle & tes di HP)")
