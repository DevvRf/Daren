#!/usr/bin/env python3
"""Static regression checks for the replacement Game Suite Drag Zone system."""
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
service = read(JAVA / "OverlayService.kt")
manager = read(JAVA / "ShizukuManager.kt")
sensitivity_client = read(JAVA / "SensitivityShizukuClient.kt")
sensitivity_settings = read(JAVA / "SensitivitySettings.kt")
session = read(JAVA / "GameSessionManager.kt")
bubble = read(JAVA / "FloatingControlBubble.kt")
cpp = read(CPP)

# Product contract: the new Drag settings must remain distinct from Stable Aim / mapping.
required_settings = ["strength", "sizeDp", "opacityPercent", "centerX", "centerY"]
check("Drag model has only zone controls", all(x in settings for x in required_settings))
check("Drag model has no delay/stable/fire/mapping fields", not any(
    x.lower() in settings.lower() for x in ["delay", "stableAim", "fireZone", "triggerX", "targetX", "targetY"]
))
check("Per-profile Drag preferences are isolated", "gamesuite_drag_zone" in settings and "profileKey(profileId)" in settings)
check("Old Drag Mapper preference stores are deleted once, not migrated", all(x in settings for x in ["gamesuite_drag_mapping_v1", "gamesuite_drag", ".edit().clear().commit()", "LEGACY_CLEANUP_KEY"]))
check("Drag editor exposes strength/size/opacity/X/Y", all(x in bubble for x in ["STRENGTH", "SIZE · DP", "OPACITY · %", "POSITION X", "POSITION Y"]))
check("Drag editor has no Delay control", "DELAY" not in bubble[bubble.find("private fun renderDragPanel"):bubble.find("private fun renderSensitivityPanel")])

# Shizuku Gate: third process must be ready before Library is allowed to continue.
ordered = [
    manager.find("MacroShizukuClient.prewarmNow(context)"),
    manager.find("SensitivityShizukuClient.prewarmNow(context)"),
    manager.find("DragShizukuClient.prewarmNow(context)"),
]
check("Gate prewarms Macro -> Sensitivity -> Drag", all(i >= 0 for i in ordered) and ordered == sorted(ordered))
check("Gate READY message names all three processes", "Macro, Sensitivity, dan Drag siap" in manager)
check("Drag client uses reflected Shizuku newProcess", 'getDeclaredMethod(\n            "newProcess"' in client and "newProcessMethod.invoke" in client)
check("Drag process performs Reflection InputDevice probe", 'Class.forName("android.view.InputDevice")' in shell and 'getMethod("getDeviceIds")' in shell)
check("Drag RPC validates shell UID", "SHELL_UID = 2000" in shell and "android.os.Process.myUid() != SHELL_UID" in shell)
check("Drag RPC writes atomic config file", '"/data/local/tmp/com.gamespace.app/drag.json"' in shell and "renameTo(target)" in shell)

# One physical event owner: avoid two independent EVIOCGRAB sessions.
check("Sensitivity client can keep native engine alive for Drag-only", "engineRequired: Boolean = settings.enabled" in sensitivity_client and "engineRequired)" in sensitivity_client)
check("Drag and Sensitivity share a single native owner", "SensitivityShizukuClient.apply(this, sensitivity, engineRequired)" in service)
check("Native pipeline loads sibling Drag config", '"drag.json"' in cpp and "dragEnabled=boolVal" in cpp)
check("Native captures zone membership at pointer down", "dragInArea=inDragArea" in cpp)
check("Drag strength multiplier is applied", "1.f+(float)cfg.dragStrength/100.f" in cpp)
check("Drag-only adjusted coordinates reach uinput", "(cfg.dragEnabled&&slots[scanSlot].dragInArea)" in cpp)
check("Disabling Drag is read from latest config", "slots[i].dragInArea&&cfg.dragEnabled" in cpp)
check("Display indicator is non-touchable", "FLAG_NOT_TOUCHABLE" in overlay)
check("Game profile transitions refresh Drag", "ACTION_DRAG_REFRESH" in session and "refreshDragForCurrentProfile()" in service)

# The old mapper implementation and snapshots must not survive as active project files.
legacy_names = [
    "DragBubbleOverlay.kt", "DragEditorOverlay.kt", "DragInputController.kt",
    "DragShellEngine.kt", "TouchscreenInputMonitor.kt", "MacroDragEngine.kt",
    "DRAG_MAPPER_REBUILD_NOTES.md", "validate_drag_mapper.py",
]
for name in legacy_names:
    check(f"Legacy file removed: {name}", not any(ROOT.rglob(name)))
check("Legacy Drag backup directories removed", not any(ROOT.glob("backups_drag_*")))
for active in ["DragBubbleOverlay", "DragShellEngine", "TouchscreenInputMonitor", "MacroDragEngine", "DragMapper", "DragStudio"]:
    refs = [p for p in (ROOT / "app/src/main").rglob("*") if p.is_file() and p.suffix in {".kt", ".java", ".xml"} and active in p.read_text(errors="ignore")]
    check(f"No active reference to {active}", not refs)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(f"{'PASS' if ok else 'FAIL'}: {name}")
print(f"\nResult: {len(checks)-len(failed)}/{len(checks)} checks passed")
if failed:
    raise SystemExit(1)
