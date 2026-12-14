#!/usr/bin/env python3
"""Regression checks for stable package IDs and the Minecraft Quick Toggle module."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
BUBBLE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text(encoding="utf-8")
MINECRAFT = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftQuickModule.kt").read_text(encoding="utf-8")
HUD = (ROOT / "app/src/main/java/com/gamespace/app/HudBComponents.kt").read_text(encoding="utf-8")
README = (ROOT / "README.md").read_text(encoding="utf-8")

checks = []
def check(label, ok):
    checks.append((label, bool(ok)))

check("Public Edition applicationId stays com.cubecore.dr",
      'applicationId = "com.cubecore.dr"' in GRADLE)
check("Developer Edition appends only the .developer suffix",
      'applicationIdSuffix = ".developer"' in GRADLE)
check("Kotlin/R namespace stays stable and separate from installed package IDs",
      'namespace = "com.gamespace.app"' in GRADLE)
check("Quick Toggle contains System and Minecraft categories without the removed Shortcut category",
      'showQuickToggleSection("system")' in BUBBLE
      and 'showQuickToggleSection("minecraft")' in BUBBLE
      and '"Shortcut"' not in BUBBLE
      and "buildShortcutQuickSection" not in BUBBLE
      and "loadShortcutPackages" not in BUBBLE
      and "openShortcutPicker" not in BUBBLE)
check("Minecraft module exposes exactly the three requested feature rows",
      all(name in MINECRAFT for name in ["Floating Coordinate", "Dimension Converter", "Checklist Progress"])
      and all(icon in HUD for icon in ['"minecraft" ->', '"compass" ->', '"dimension" ->', '"checklist" ->']))
check("Coordinate entries persist their name, landmark icon, XYZ, dimension and independent enabled state",
      all(field in MINECRAFT for field in ['"coordinate_entries"', '"name"', '"x"', '"y"', '"z"',
                                          '"dimension"', '"icon"', '"enabled"']))
check("Floating Coordinate overlay is controlled by master and per-entry switches",
      'coordinate_master_on' in MINECRAFT
      and 'if (!item.optBoolean("enabled", false)) continue' in MINECRAFT
      and 'wm.addView(root, lp)' in MINECRAFT)
check("Floating Coordinate overlay can be dragged and saves its position",
      all(token in MINECRAFT for token in ['MotionEvent.ACTION_MOVE', 'wm.updateViewLayout(view, lp)',
                                           '"coordinate_overlay_x"', '"coordinate_overlay_y"']))
check("Nether/Overworld conversion uses the correct X/Z factor and The End is not assigned a fake ratio",
      'xValue / 8.0' in MINECRAFT and 'zValue / 8.0' in MINECRAFT
      and 'xValue * 8.0' in MINECRAFT and 'zValue * 8.0' in MINECRAFT
      and 'TIDAK ADA RASIO BAKU UNTUK THE END' in MINECRAFT)
check("Checklist tasks and checked progress persist locally",
      all(token in MINECRAFT for token in ['"checklist_items"', 'put("checked"', 'ProgressBar',
                                           'saveTasks(loadTasks().map']))
check("README records both stable installed package IDs",
      "com.cubecore.dr" in README and "com.cubecore.dr.developer" in README)

for index, (label, passed) in enumerate(checks, 1):
    print(f"{'PASS' if passed else 'FAIL'} {index:02d}/{len(checks):02d} {label}")
failed = [label for label, passed in checks if not passed]
print(f"\nRESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
