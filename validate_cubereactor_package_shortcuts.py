#!/usr/bin/env python3
"""Regression checks for stable package IDs and the Minecraft Quick Toggle module."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
BUBBLE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text(encoding="utf-8")
MINECRAFT = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftQuickModule.kt").read_text(encoding="utf-8")
POTIONS = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftPotionAssistantView.kt").read_text(encoding="utf-8")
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
check("Minecraft module exposes its four Bedrock tools with separate pixel identities",
      all(name in MINECRAFT for name in ["Koordinat Mengambang", "Pengubah Dimensi", "Daftar Persiapan", "Asisten Ramuan"])
      and all(icon in MINECRAFT for icon in ['"minecraft" ->', '"compass"', '"obsidian"', '"potion"', '"checklist"'])
      and "MinecraftPotionAssistantView" in MINECRAFT and "class MinecraftPixelIconView" in MINECRAFT)
check("Minecraft controls use an independent bright pixel palette and blank, disabled defaults",
      "MinecraftObsidianDrawable" in MINECRAFT and "MinecraftWhiteGlassDrawable" in MINECRAFT
      and 'text = "DRAG"' not in MINECRAFT
      and 'getBoolean("dimension_enabled", true)' not in MINECRAFT
      and 'getBoolean("checklist_enabled", true)' not in MINECRAFT
      and 'getBoolean("potion_assistant_enabled", true)' not in MINECRAFT
      and 'existing?.x?.toString() ?: ""' in MINECRAFT
      and 'existing?.y?.toString() ?: ""' in MINECRAFT
      and 'existing?.z?.toString() ?: ""' in MINECRAFT)
check("Potion Assistant has Indonesian recipes, search, slot guidance and Bedrock special cases",
      all(term in POTIONS for term in ["Ramuan Kecepatan", "Kutil Nether", "Slot Bahan", "Mata Laba-laba Fermentasi",
          "Potion of Freezing", "Ramuan Pembusukan", "Minecraft Bedrock", "Tempat Peracikan"])
      and "MinecraftPixelIconView" in POTIONS
      and "fun brewingDiagram" in POTIONS and "fun ingredientList" in POTIONS)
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
