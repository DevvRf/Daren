#!/usr/bin/env python3
"""Regression checks: manual DND changes must not cause Singularity profile churn."""
from pathlib import Path

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
CORE = (JAVA / "GameModeProfileController.kt").read_text(encoding="utf-8")
WATCHDOG = (JAVA / "GameMonitorService.kt").read_text(encoding="utf-8")
SYSTEM = (JAVA / "SystemControls.kt").read_text(encoding="utf-8")

verify = CORE.split("fun verifyAndRepairActiveMode", 1)[1].split("fun apply(", 1)[0]
apply = CORE.split("fun apply(", 1)[1].split("private fun containsOverlayMode", 1)[0]
restore = CORE.split("private fun restoreSnapshot", 1)[1].split("private fun applyLowPowerMode", 1)[0]

checks = {
    "DND interruption filter is not treated as active-mode drift": "currentInterruptionFilter(context)" not in verify,
    "DND policy is not treated as active-mode drift": "currentNotificationPolicy(context)" not in verify,
    "Recovery passes do not reapply Game DND": "if (!recoveryPass)" in apply and
        apply.index("if (!recoveryPass)") < apply.index("DndController.setGameDndOn(context, true)"),
    "Explicit profile activation can still apply Game DND": "DndController.setGameDndOn(context, true)" in apply,
    "Original notification policy is still restored on Balanced": "restoreNotificationPolicy(" in restore,
    "Original interruption filter is still restored on Balanced": "restoreInterruptionFilter(context, filter)" in restore,
    "Game Monitor still retries pending or active non-Balanced mode recovery": "verifyAndRepairActiveMode(this)" in WATCHDOG and "pendingMode(this) != null" in WATCHDOG,
    "DND control remains a direct Android NotificationManager integration": "nm.setInterruptionFilter(" in SYSTEM and "nm.setNotificationPolicy(policy)" in SYSTEM,
}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + name)
if failed:
    raise SystemExit(f"{len(failed)} Singularity/DND checks failed")
print(f"PASS: all {len(checks)} Singularity/DND checks")
