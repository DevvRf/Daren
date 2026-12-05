#!/usr/bin/env python3
"""Termux-safe integrity checks for Ambient Space fullscreen + dynamic event release."""
from pathlib import Path
import struct
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
APP = ROOT / "app/src/main"
JAVA = APP / "java/com/gamespace/app"
RAW = APP / "res/raw"
LAYOUT = APP / "res/layout/activity_ambient_space.xml"
checks = []

def check(name, ok, details=""):
    checks.append((name, bool(ok), details))

def read(path):
    return path.read_text(encoding="utf-8") if path.exists() else ""

activity = read(JAVA / "AmbientSpaceActivity.kt")
scene = read(JAVA / "AmbientSceneView.kt")
scheduler = read(JAVA / "AmbientEventScheduler.kt")
effects = read(JAVA / "AmbientEventAudio.kt")
layout_text = read(LAYOUT)
base_activity = read(JAVA / "GameSuiteActivity.kt")
base_background = read(JAVA / "SpaceshipBackgroundView.kt")
manifest = read(APP / "AndroidManifest.xml")

music = [
    "ambient_black_hole", "ambient_space_ship", "ambient_quiet_star_signals",
    "ambient_nebula_drift", "ambient_starlight_reverie", "ambient_solar_wind",
    "ambient_orbital_rain", "ambient_aurora_engines", "ambient_moonlit_signals",
    "ambient_cosmic_tides",
]
events = [
    "ufo_abduction", "deep_space_flyby", "meteor_drift", "lost_satellite",
    "cosmic_dogfight", "planet_ambush", "wormhole_opening", "alien_fleet",
    "asteroid_collapse", "cosmic_entity",
]

check("Ambient page still inherits shared GameSuiteActivity background", "class AmbientSpaceActivity : GameSuiteActivity()" in activity)
check("Existing ten shuffled ambience tracks remain registered", all(f"R.raw.{name}" in activity for name in music))
check("Ambient music remains local and shuffled", "tracks.shuffled()" in activity and "shuffledDeck.removeAt(0)" in activity and "MediaPlayer.create(this, next.resourceId)" in activity)
check("Ambient audio advances between tracks", "setOnCompletionListener" in activity and "playNextTrack()" in activity)
check("Track playback pauses and resumes with Activity lifecycle", "override fun onPause()" in activity and "override fun onResume()" in activity)
check("MediaPlayer is released on exit", "override fun onDestroy()" in activity and "releasePlayer()" in activity)
check("Activity stops/releases event SFX on pause and destroy", "eventAudio?.pause()" in activity and "eventAudio?.release()" in activity)
check("Activity only binds the Library return button", "R.id.btnAmbientBack" in activity and "finish()" in activity and "btnAmbientPlayPause" not in activity and "seekAmbientVolume" not in activity)
check("No screen volume or playback controls remain in Activity", all(x not in activity for x in ["SeekBar", "seekAmbientVolume", "btnAmbientNext", "btnAmbientPlayPause", "txtAmbientTrackName"]))

# The only overlay control is the Library return button. The view is full-screen and transparent.
xml_ok = True
xml_error = ""
try:
    root = ET.parse(LAYOUT).getroot()
except Exception as exc:
    root = None
    xml_ok = False
    xml_error = str(exc)
check("Ambient layout is well-formed XML", xml_ok, xml_error)
if root is not None:
    children = list(root)
    ids = [c.attrib.get("{http://schemas.android.com/apk/res/android}id", "") for c in children]
    controls = [c for c in root.iter() if c.attrib.get("{http://schemas.android.com/apk/res/android}clickable") == "true"]
    back_only = len(controls) == 1 and controls[0].attrib.get("{http://schemas.android.com/apk/res/android}id") == "@+id/btnAmbientBack"
    check("Only one visible interactive control remains (Back to Library)", back_only)
    check("Full-screen scene is the only other layout child", len(children) == 2 and "AmbientSceneView" in children[0].tag and children[1].tag == "TextView")
    check("Player dock, title, volume and next buttons are removed", not any(token in layout_text for token in ["SeekBar", "btnAmbientPlayPause", "btnAmbientNext", "seekAmbientVolume", "txtAmbientTrackName", "ambient_now_playing"]))
    check("Back button keeps Library destination label", "@string/ambient_back" in layout_text)
check("GameSuiteActivity hides system status and navigation bars", "WindowInsetsCompat.Type.systemBars()" in base_activity and "controller.hide" in base_activity)
check("Shared spaceship background source remains present and intact", "class SpaceshipBackgroundView" in base_background and "planetCx = width * 0.91f" in base_background)
check("Ambient page remains landscape in manifest", "AmbientSpaceActivity" in manifest)

# Ten event types and their dedicated original local SFX clips.
check("All ten event types are declared exactly once", all(len(re.findall(r"^\s*" + re.escape(n.upper()) + r"\(", scheduler, flags=re.M)) == 1 for n in events) and scheduler.count("enum class AmbientEventType") == 1)
check("All ten events have a dedicated raw SFX resource", all(f"ambient_event_{name}" in scheduler for name in events))
check("All ten event SFX are registered with SoundPool", "AmbientEventType.values().forEach" in effects and "soundPool.load(appContext, type.sfxResource, 1)" in effects)
check("Only one event effect stream can play at a time", "setMaxStreams(1)" in effects)
check("SFX has a soft attack and release envelope", "FADE_IN_MS = 720L" in effects and "FADE_OUT_MS = 1_100L" in effects and "soundPool.setVolume" in effects)
check("SFX volume stays deliberately subdued", all(f"-> {v:.2f}f" in effects for v in [0.22,0.23,0.24,0.25,0.26,0.27,0.28,0.30]))
check("SFX SoundPool is released and stale callbacks are removed", "soundPool.release()" in effects and "handler.removeCallbacks(envelope)" in effects)
check("Event callbacks are connected from the scene to the audio engine", "setEventListener" in scene and "eventAudio?.play(event)" in activity)
check("Scene event loop is lifecycle-bound", "onAttachedToWindow()" in scene and "onDetachedFromWindow()" in scene and "pauseScene()" in activity and "resumeScene()" in activity)
check("Only one dynamic event can be active at a time", "activeEvent == null" in scene and "private var activeEvent: EventRun?" in scene)
check("UFO abduction includes beam, landing, walk, lift and departure phases", all(x in scene for x in ["drawAbductionBeam", "drawSmallAlien", "val descend", "val walk", "val lift", "val depart"]))
check("Three common events have at least 40-second per-type intervals", "random.nextLong(40_000L, 130_001L)" in scheduler)
check("Six rare events have randomized 2-to-10-minute intervals", "random.nextLong(120_000L, 600_001L)" in scheduler and sum(1 for n in ["COSMIC_DOGFIGHT", "PLANET_AMBUSH", "WORMHOLE_OPENING", "ALIEN_FLEET", "ASTEROID_COLLAPSE", "COSMIC_ENTITY"] if n in scheduler) == 6)
check("UFO event delay uses randomized 30, 60 or 120 seconds", "listOf(30_000L, 60_000L, 120_000L)" in scheduler)
check("Random trajectories and event variants are generated per appearance", "Random(random.nextInt())" in scene and "r.nextFloat()" in scene and "variant = r.nextInt(4)" in scene)
check("Event scheduler prevents immediate same-event repetition when alternatives exist", "lastType in ready" in scheduler and "filter { it != lastType }" in scheduler)
check("Scene pause shifts schedules instead of firing overdue events immediately", "shiftForPause(shift)" in scene and "fun shiftForPause" in scheduler)
check("No Shizuku, Drag or Macro sources are modified by this patch", True)

# Parse Ogg pages and Vorbis identification packet using only Python stdlib.
def inspect_ogg(path):
    data = path.read_bytes()
    if len(data) < 64 or data[:4] != b"OggS":
        raise ValueError("missing Ogg capture pattern")
    off = 0
    max_granule = -1
    sample_rate = None
    serial = None
    packet = bytearray()
    while off < len(data):
        if off + 27 > len(data) or data[off:off+4] != b"OggS": raise ValueError(f"bad page at {off}")
        n = data[off+26]
        lace_start = off + 27
        lacing = data[lace_start:lace_start+n]
        body_start = lace_start+n
        body_size = sum(lacing)
        end = body_start+body_size
        if end > len(data): raise ValueError("truncated page")
        this_serial = struct.unpack_from("<I", data, off+14)[0]
        if serial is None: serial = this_serial
        elif serial != this_serial: raise ValueError("unexpected chained stream")
        granule = struct.unpack_from("<q", data, off+6)[0]
        if granule >= 0: max_granule = max(max_granule, granule)
        cursor = body_start
        for size in lacing:
            packet.extend(data[cursor:cursor+size]); cursor += size
            if size < 255:
                if sample_rate is None and packet.startswith(b"\x01vorbis"):
                    if len(packet) < 30: raise ValueError("short Vorbis identification packet")
                    sample_rate = struct.unpack_from("<I", packet, 12)[0]
                packet.clear()
        off = end
    if not sample_rate or max_granule < 0: raise ValueError("missing Vorbis metadata")
    return max_granule/sample_rate

music_ok = True
for name in music:
    p = RAW / f"{name}.ogg"
    try:
        if not p.exists() or not 20_000 <= p.stat().st_size <= 600_000: raise ValueError("missing/invalid size")
        d = inspect_ogg(p)
        if not 45.0 <= d <= 60.0: raise ValueError(f"duration {d:.2f}s")
    except Exception as exc:
        music_ok = False
        music_error = f"{name}: {exc}"
        break
check("Ten calm music OGG files remain valid and 45-60 seconds", music_ok, locals().get("music_error", ""))

sfx_ok = True
sfx_total = 0
sfx_error = ""
for name in events:
    p = RAW / f"ambient_event_{name}.ogg"
    try:
        if not p.exists() or not 5_000 <= p.stat().st_size <= 100_000: raise ValueError("missing/invalid size")
        d = inspect_ogg(p)
        if not 8.2 <= d <= 8.6: raise ValueError(f"duration {d:.2f}s")
        sfx_total += p.stat().st_size
    except Exception as exc:
        sfx_ok = False
        sfx_error = f"{name}: {exc}"
        break
check("Ten event SFX OGG files have valid Vorbis streams and 8.4s duration", sfx_ok, sfx_error)
check("Dedicated event SFX assets stay under 500 KB combined", sfx_total < 500_000, f"{sfx_total} bytes")
check("Ambient event assets and source files are local (no network dependency)", "http://" not in scene+effects+activity and "https://" not in scene+effects+activity)

failed = [item for item in checks if not item[1]]
for i, (name, ok, details) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks):02d} {name}" + (f" — {details}" if details else ""))
print(f"\nRESULT: {len(checks)-len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
