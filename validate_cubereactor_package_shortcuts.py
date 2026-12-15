#!/usr/bin/env python3
"""Regression checks for stable package IDs and the Minecraft Quick Toggle module."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
BUBBLE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text(encoding="utf-8")
MINECRAFT = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftQuickModule.kt").read_text(encoding="utf-8")
POTIONS = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftPotionAssistantView.kt").read_text(encoding="utf-8")
MINECRAFT_ACTIVITY = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftFeatureActivity.kt").read_text(encoding="utf-8")
SLIME_FINDER = (ROOT / "app/src/main/java/com/gamespace/app/MinecraftSlimeChunkFinderView.kt").read_text(encoding="utf-8")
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
check("Minecraft module exposes its five tools with separate pixel identities",
      all(name in MINECRAFT for name in ["Koordinat Mengambang", "Pengubah Dimensi", "Daftar Persiapan", "Asisten Ramuan", "Slime Chunk Finder"])
      and all(icon in MINECRAFT for icon in ['"minecraft" ->', '"compass"', '"obsidian"', '"potion"', '"checklist"', '"slime"'])
      and 'onOpenImmersiveFeature("potion")' in MINECRAFT
      and 'onOpenImmersiveFeature("dimension")' in MINECRAFT
      and 'onOpenImmersiveFeature("slime")' in MINECRAFT
      and "MinecraftInGameOverlay(context, feature)" in BUBBLE
      and "MinecraftFeatureActivity" in MINECRAFT_ACTIVITY
      and "class MinecraftPixelIconView" in MINECRAFT)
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
      all(term in POTIONS for term in ["Ramuan Kecepatan", "Kutil Nether", "SLOT BAHAN", "Mata Laba-laba Fermentasi",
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
check("Full-screen Nether/Overworld converter uses the correct X/Z factor and excludes The End",
      'x / 8.0' in MINECRAFT_ACTIVITY and 'z / 8.0' in MINECRAFT_ACTIVITY
      and 'x * 8.0' in MINECRAFT_ACTIVITY and 'z * 8.0' in MINECRAFT_ACTIVITY
      and 'listOf("Overworld", "Nether")' in MINECRAFT_ACTIVITY
      and "The End" not in MINECRAFT and "The End" not in MINECRAFT_ACTIVITY)
check("Slime Chunk Finder uses Bedrock MT19937 coordinates and not Java world-seed logic",
      "BedrockSlimeChunkAlgorithm" in SLIME_FINDER
      and "0x1f1f1f1f" in SLIME_FINDER and "Mt19937" in SLIME_FINDER
      and "% 10L == 0L" in SLIME_FINDER
      and "seedInput" in SLIME_FINDER
      and "catatan ini tidak mengubah hasil" in SLIME_FINDER
      and "java.util.Random" not in SLIME_FINDER)
check("Slime Chunk Finder has an interactive green/dark chunk grid, nearest result and copy actions",
      all(term in SLIME_FINDER for term in ["SLIME CHUNK FINDER", "CHUNK BIASA", "chunkX", "chunkZ",
          "onChunkSelected", "Batas blok", "CARI TERDEKAT", "SALIN KOORDINAT CHUNK", "SALIN BATAS BLOK"])
      and 'MinecraftPixelIconView(context, "slime")' in SLIME_FINDER)
check("Minecraft tools open as an in-game focusable overlay and hide the floating panel",
      "class MinecraftFeatureActivity : Activity()" in MINECRAFT_ACTIVITY
      and "TYPE_APPLICATION_OVERLAY" in (ROOT / "app/src/main/java/com/gamespace/app/MinecraftInGameOverlay.kt").read_text(encoding="utf-8")
      and "SOFT_INPUT_ADJUST_RESIZE" in (ROOT / "app/src/main/java/com/gamespace/app/MinecraftInGameOverlay.kt").read_text(encoding="utf-8")
      and "MinecraftInGameOverlay(context, feature)" in BUBBLE
      and "openMinecraftImmersiveFeature" in BUBBLE
      and "minecraftFeatureHidden" in BUBBLE
      and "minecraftModule?.detachHost()" in BUBBLE)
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
