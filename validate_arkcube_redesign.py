#!/usr/bin/env python3
"""Structural checks for the ArcCube industrial background and intro redesign."""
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
sfx = read("app/src/main/java/com/gamespace/app/GameLaunchSfx.kt")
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
    "reactor rotates a projected six-face 3D cube with a recessed core and no orbiting plasma":
        "cubeVertices" in renderer and "cubeProjected" in renderer and "cubeFaces" in renderer and
        "canvas.clipPath(cubeFrontPath)" in renderer and "drawCorePlasma" not in renderer and
        "PathMeasure" in renderer,
    "first-run splash is full-screen and no longer uses the old video":
        "ArkCubeBootSequence.reset()" in splash and "VideoView" not in splash and
        "ArkCubePlasmaOverlayView" in splash_xml,
    "splash starts with a synchronized 7.8-second reactor ignition":
        "GameLaunchSfx.play(this, INTRO_DURATION_MS)" in splash and
        "INTRO_DURATION_MS = 7_800L" in splash,
    "automatic game detection uses a synchronized 4.5-second reactor ignition":
        "ARRIVAL_DURATION_MS = 4_500L" in launch_intro and
        "GameLaunchSfx.play(context, ARRIVAL_DURATION_MS)" in launch_intro and
        "duration = ARRIVAL_DURATION_MS" in launch_intro,
    "game-card selection restores the earlier four-second black-hole transition":
        "GalaxyTransitionView(this, profile.displayName)" in card and
        "scene.start { finishGameCardTransition(profile) }" in card and
        "TRANSITION_DURATION_MS = 4_000L" in read("app/src/main/java/com/gamespace/app/GalaxyTransitionView.kt"),
    "game deployment and detected-game intro use the industrial renderer":
        "ArkCubeReactorRenderer" in deploy and "ArkCubeReactorRenderer" in launch_intro,
    "legacy splash sound/video generation is removed":
        "write_splash_audio" not in generator and "gamesuite_sfx.wav" not in generator and
        "gamesuite_splash_ship.mp4" not in generator,
    "old game-card deployment sample is no longer referenced":
        "game_card_wrap_power" not in card,
    "legacy audio player file is removed":
        not (ROOT / "app/src/main/java/com/gamespace/app/GameSuiteSfx.kt").exists(),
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
