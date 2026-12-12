#!/usr/bin/env python3
"""Structural checks for the CubeReactor stationary plasma identity and activation."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parent

def read(relative: str) -> str:
    path = ROOT / relative
    if not path.is_file():
        raise SystemExit(f"FAIL: missing {relative}")
    return path.read_text(encoding="utf-8")

shell = read("app/src/main/java/com/gamespace/app/GameSuiteActivity.kt")
renderer = read("app/src/main/java/com/gamespace/app/ArkCubeReactorRenderer.kt")
plasma = read("app/src/main/java/com/gamespace/app/ArkCubePlasmaOverlayView.kt")
ambient = read("app/src/main/java/com/gamespace/app/AmbientSpaceActivity.kt")
splash = read("app/src/main/java/com/gamespace/app/SplashActivity.kt")
splash_xml = read("app/src/main/res/layout/activity_splash.xml")
sfx = read("app/src/main/java/com/gamespace/app/CubeReactorSfx.kt")
card = read("app/src/main/java/com/gamespace/app/GameListActivity.kt")
deploy = read("app/src/main/java/com/gamespace/app/GameDeployTransitionView.kt")
launch_intro = read("app/src/main/java/com/gamespace/app/GameLaunchIntroOverlay.kt")
generator = read("generate_intro_videos.py")

checks = {
    "all standard Activities use the live ArcCube reactor background":
        "ArkCubePlasmaOverlayView(this)" in shell and "R.drawable.arkcube_background" not in shell,
    "reactor animation pauses and resumes with Activity lifecycle":
        "arkCubeReactorBackground?.resumeAnimation()" in shell and
        "arkCubeReactorBackground?.pauseAnimation()" in shell,
    "shared reactor caches static titanium geometry and throttles decorative redraw to 30 fps":
        "platePaths" in renderer and "buildPlatePaths(w, h)" in renderer and
        "clampX" in renderer and "FRAME_INTERVAL_MS = 33L" in
        read("app/src/main/java/com/gamespace/app/ArkCubePlasmaOverlayView.kt"),
    "Ambient Space remains on its original separate scene":
        "override val useArkCubeBackground: Boolean = false" in ambient,
    "industrial renderer draws irregular travelling channels":
        "buildRoutes" in renderer and "PathMeasure" in renderer and "edgeEase" in renderer,
    "reactor is a stationary projected 3D plasma cube with a recessed energy core":
        "cubeVertices" in renderer and "cubeProjected" in renderer and "cubeFaces" in renderer and
        "canvas.clipPath(cubeFrontPath)" in renderer and "drawCorePlasma" not in renderer and
        "val yaw = 0.28f" in renderer and "val yaw = phase" not in renderer,
    "first-run splash is full-screen and no longer uses the old video":
        "ArkCubeBootSequence.reset()" in splash and "VideoView" not in splash and
        "ArkCubePlasmaOverlayView" in splash_xml,
    "splash starts with a synchronized four-second engine-to-energy ignition":
        "CubeReactorSfx.playStartup(this)" in splash and
        "INTRO_DURATION_MS = 4_000L" in splash and
        "DURATION_MS = 4_000L" in plasma and "DURATION_MS = 4_000L" in sfx,
    "automatic game detection uses the synchronized four-second AI scan cue":
        "ARRIVAL_DURATION_MS = 4_000L" in launch_intro and
        "CubeReactorSfx.playScan(context)" in launch_intro and
        "CubeReactorScanView(context, gameName" in launch_intro and
        "duration = ARRIVAL_DURATION_MS" in launch_intro,
    "game-card selection keeps its four-second scan while the new cue ends at 3.35 seconds":
        "CubeReactorScanView(this, profile.displayName" in card and
        "CubeReactorSfx.playCardSelect(this)" in card and
        "CARD_SELECT_DURATION_MS = 3_350L" in sfx and
        "duration = CubeReactorScanView.DURATION_MS" in card and
        "DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorScanView.kt")
        and "GalaxyTransitionView(this, profile.displayName)" not in card,
    "Home Library has its own three-second premium game handoff":
        "CubeReactorLibraryLaunchView(this, profile.displayName)" in read("app/src/main/java/com/gamespace/app/HomeActivity.kt") and
        "DURATION_MS = 3_000L" in read("app/src/main/java/com/gamespace/app/CubeReactorLibraryLaunchView.kt"),
    "deployment keeps the shared reactor renderer while automatic game-launch uses the AI scan renderer":
        "ArkCubeReactorRenderer" in deploy and "CubeReactorScanView(context, gameName" in launch_intro,
    "legacy splash sound/video generation is removed":
        "write_splash_audio" not in generator and "gamesuite_sfx.wav" not in generator and
        "gamesuite_splash_ship.mp4" not in generator,
    "old game-card deployment sample is no longer referenced":
        "game_card_wrap_power" not in card,
    "legacy ArkCube launch audio implementation and retro-card sample are removed":
        not (ROOT / "app/src/main/java/com/gamespace/app/GameSuiteSfx.kt").exists() and
        not (ROOT / "app/src/main/java/com/gamespace/app/GameLaunchSfx.kt").exists() and
        not (ROOT / "app/src/main/res/raw/game_card_retro.wav").exists(),
    "old intro sound resource is removed":
        not (ROOT / "app/src/main/res/raw/gamesuite_sfx.wav").exists() and
        not (ROOT / "app/src/main/res/raw/game_card_wrap_power.wav").exists(),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + ": " + name)
if failed:
    print(f"\n{len(failed)}/{len(checks)} checks failed")
    sys.exit(1)
print(f"\nPASS: all {len(checks)} ArcCube redesign checks")
