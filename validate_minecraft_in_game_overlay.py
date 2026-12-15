from pathlib import Path

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
BUBBLE = (JAVA / "FloatingControlBubble.kt").read_text()
OVERLAY = (JAVA / "MinecraftInGameOverlay.kt").read_text()
FEATURE = (JAVA / "MinecraftFeatureActivity.kt").read_text()
SLIME = (JAVA / "MinecraftSlimeChunkFinderView.kt").read_text()
POTION = (JAVA / "MinecraftPotionAssistantView.kt").read_text()
HEX = (JAVA / "GameModeHexagonView.kt").read_text()
HOME = (JAVA / "HomeActivity.kt").read_text()

def check(name: str, ok: bool) -> None:
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        failures.append(name)

failures = []
start = BUBBLE.index("private fun openMinecraftImmersiveFeature")
end = BUBBLE.index("/** True only when the panel is unexpectedly absent", start)
open_flow = BUBBLE[start:end]
check("Minecraft helper hides floating panel then opens overlay, not Activity",
      "removeAllWindows()" in open_flow and "MinecraftInGameOverlay(context, feature)" in open_flow
      and "context.startActivity(" not in open_flow and "MinecraftFeatureActivity::class.java" not in open_flow)
check("Overlay uses application overlay window and can be removed safely",
      "TYPE_APPLICATION_OVERLAY" in OVERLAY and "windowManager.addView(screen, params)" in OVERLAY
      and "windowManager.removeView(view)" in OVERLAY)
check("Overlay keeps focus and supports keyboard resize",
      "SOFT_INPUT_ADJUST_RESIZE" in OVERLAY and "FLAG_NOT_FOCUSABLE" not in OVERLAY)
check("Closing helper restores previous panel state",
      "restoreAfterMinecraftFeature()" in open_flow and "minecraftFeatureRestoreExpanded" in BUBBLE)
check("All three Minecraft helpers have landscape-aware layouts",
      "ORIENTATION_LANDSCAPE" in FEATURE and "ORIENTATION_LANDSCAPE" in SLIME
      and "ORIENTATION_LANDSCAPE" in POTION)
check("Slime finder can copy selected chunk and block coordinates",
      "SALIN KOORDINAT CHUNK" in SLIME and "SALIN BATAS BLOK" in SLIME
      and "ClipboardManager" in SLIME)
check("Potion assistant supports stored favourites and preparation presets",
      "favorite_recipe_ids" in POTION and "toggleFavorite" in POTION
      and "Bawah Air" in POTION and "Nether" in POTION
      and "PERENCANA BATCH BREWING" in POTION)
check("Singularity has a slow, frame-throttled infinite loop",
      "duration = if (singularity) 18_000L else 5_200L" in HEX
      and "repeatCount = ValueAnimator.INFINITE" in HEX
      and "frameInterval = if (singularity) 33L else 16L" in HEX)
check("Public Support Developer destination is Sociabuzz",
      "https://sociabuzz.com/cubereactor/tribe" in HOME
      and "https://github.com/DevvRf/Daren" not in HOME)

if failures:
    raise SystemExit(f"{len(failures)} Minecraft/Singularity/Support regression checks failed")
print(f"PASS: all {9 - len(failures)} Minecraft/Singularity/Support regression checks")
