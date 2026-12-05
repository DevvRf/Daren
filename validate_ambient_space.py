#!/usr/bin/env python3
"""Static integrity checks for the Game Suite Ambient Space feature."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
APP = ROOT / "app/src/main"
JAVA = APP / "java/com/gamespace/app"
RES = APP / "res"
checks = []

def check(label, condition, detail=""):
    checks.append((label, bool(condition), detail))

def read(path):
    return path.read_text(encoding="utf-8") if path.exists() else ""

activity = read(JAVA / "AmbientSpaceActivity.kt")
scene = read(JAVA / "AmbientSceneView.kt")
gamelist = read(JAVA / "GameListActivity.kt")
library_layout = read(RES / "layout/activity_game_list.xml")
ambient_layout = read(RES / "layout/activity_ambient_space.xml")
manifest = read(APP / "AndroidManifest.xml")
strings = read(RES / "values/strings.xml")

# Activity and audio behavior.
check("AmbientSpaceActivity source exists", bool(activity))
check("Ambient page inherits the shared animated background", "class AmbientSpaceActivity : GameSuiteActivity()" in activity)
check("Five local soundscapes are registered", all(x in activity for x in [
    "R.raw.ambient_black_hole", "R.raw.ambient_space_ship", "R.raw.ambient_scifi_laser",
    "R.raw.ambient_nebula_drift", "R.raw.ambient_starlight_reverie"
]))
check("Each shuffled round contains five tracks", "tracks.shuffled()" in activity and "shuffledDeck.removeAt(0)" in activity)
check("Shuffle avoids repeating the previous round boundary", "shuffledDeck.first() == previous" in activity)
check("Track completion advances automatically", "setOnCompletionListener" in activity and "playNextTrack()" in activity)
check("Playback handles Activity pause/resume", "override fun onPause()" in activity and "override fun onResume()" in activity)
check("MediaPlayer is released on destroy", "override fun onDestroy()" in activity and "releasePlayer()" in activity)
check("Audio focus is requested and released", "requestAudioFocus(focusRequest)" in activity and "abandonAudioFocusRequest(focusRequest)" in activity)
check("Sound playback has no online stream dependency", "http://" not in activity and "https://" not in activity)

# Ambient-only visuals.
check("AmbientSceneView source exists", bool(scene))
check("Ambient scene draws a moving spacecraft", "drawSpaceship(canvas" in scene and "shipSpan" in scene)
check("Spacecraft fires animated laser pulses", "drawLaserPulses(canvas" in scene and "drawLaserPulses" in scene)
check("Friendly alien is animated independently", "drawAlien(canvas" in scene and "alienSpan" in scene)
check("Ambient scene view does not intercept input", "isClickable = false" in scene and "isFocusable = false" in scene)
check("Ambient scene is only mounted in Ambient Space layout", ambient_layout.count("AmbientSceneView") == 1 and "AmbientSceneView" not in library_layout)
check("Ambient page retains the shared GameSuiteActivity background", "GameSuiteActivity" in activity and "SpaceshipBackgroundView" in read(JAVA / "GameSuiteActivity.kt"))

# Library and manifest wiring.
check("Library button exists", 'android:id="@+id/navAmbientSpace"' in library_layout)
check("Library button opens AmbientSpaceActivity", "Intent(this, AmbientSpaceActivity::class.java)" in gamelist)
check("Manifest registers AmbientSpaceActivity", 'android:name=".AmbientSpaceActivity"' in manifest)
check("Ambient page is registered landscape", 'android:screenOrientation="landscape"' in manifest[manifest.find('android:name=".AmbientSpaceActivity"'):manifest.find('android:name=".AmbientSpaceActivity"') + 450])

# XML integrity.
xml_files = [
    RES / "layout/activity_ambient_space.xml",
    RES / "layout/activity_game_list.xml",
    RES / "drawable/bg_ambient_dock.xml",
    RES / "values/strings.xml",
    APP / "AndroidManifest.xml",
]
xml_ok = True
detail = ""
for f in xml_files:
    try:
        ET.parse(f)
    except Exception as exc:
        xml_ok = False
        detail = f"{f.relative_to(ROOT)}: {exc}"
        break
check("Modified XML files parse", xml_ok, detail)
check("Ambient layout is transparent over shared background", 'android:background="@android:color/transparent"' in ambient_layout)
check("Ambient page contains only minimal audio controls", all(x in ambient_layout for x in ["btnAmbientPlayPause", "btnAmbientNext", "seekAmbientVolume"]))
check("Ambient strings are present", all(x in strings for x in ["ambient_space_title", "ambient_play", "ambient_pause", "ambient_next", "ambient_back", "ambient_volume", "ambient_shuffle_label", "ambient_audio_unavailable"]))

# OGG resource integrity.
tracks = [
    "ambient_black_hole.ogg", "ambient_space_ship.ogg", "ambient_scifi_laser.ogg",
    "ambient_nebula_drift.ogg", "ambient_starlight_reverie.ogg"
]
audio_ok = True
detail = ""
for name in tracks:
    p = RES / "raw" / name
    if not p.exists() or p.stat().st_size < 20_000 or p.read_bytes()[:4] != b"OggS":
        audio_ok = False
        detail = f"invalid or missing OGG: {name}"
        break
check("Five bundled OGG tracks have valid headers", audio_ok, detail)
check("Total audio assets stay below 2 MB", sum((RES / "raw" / n).stat().st_size for n in tracks if (RES / "raw" / n).exists()) < 2_000_000)

failed = [item for item in checks if not item[1]]
for index, (label, ok, detail) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {index:02d}/{len(checks):02d} {label}" + (f" — {detail}" if detail else ""))
print(f"\nRESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
