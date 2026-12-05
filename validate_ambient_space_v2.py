#!/usr/bin/env python3
"""Integrity checks for Ambient Space V2 and the Shizuku permission-gate fix."""
from pathlib import Path
import struct
import sys
import xml.etree.ElementTree as ET

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
APP = ROOT / "app/src/main"
JAVA = APP / "java/com/gamespace/app"
RES = APP / "res"
checks = []

def check(label, ok, detail=""):
    checks.append((label, bool(ok), detail))

def read(path):
    return path.read_text(encoding="utf-8") if path.exists() else ""

ambient = read(JAVA / "AmbientSpaceActivity.kt")
scene = read(JAVA / "AmbientSceneView.kt")
manager = read(JAVA / "ShizukuManager.kt")
gate = read(JAVA / "PermissionGateActivity.kt")
application = read(JAVA / "GameSuiteApplication.kt")
manifest = read(APP / "AndroidManifest.xml")
strings = read(RES / "values/strings.xml")
layout = read(RES / "layout/activity_ambient_space.xml")
base_layout = read(RES / "layout/activity_game_list.xml")

# Five original ambience entries remain, with the former laser-like sound replaced by a calm signal bed,
# plus five newly generated relaxing soundscapes: ten total in the shared shuffle deck.
base_tracks = [
    "ambient_black_hole", "ambient_space_ship", "ambient_quiet_star_signals",
    "ambient_nebula_drift", "ambient_starlight_reverie",
]
added_tracks = [
    "ambient_solar_wind", "ambient_orbital_rain", "ambient_aurora_engines",
    "ambient_moonlit_signals", "ambient_cosmic_tides",
]
all_tracks = base_tracks + added_tracks

check("Ambient Activity remains on shared GameSuiteActivity", "class AmbientSpaceActivity : GameSuiteActivity()" in ambient)
check("Ten calm original audio tracks are registered", all(f"R.raw.{name}" in ambient for name in all_tracks))
check("No laser-shot sound is registered for playback", "ambient_scifi_laser" not in ambient and "SCI-FI LASER" not in ambient)
check("Ten-track shuffled rotation is used", "tracks.shuffled()" in ambient and "shuffledDeck.removeAt(0)" in ambient)
check("Shuffle prevents adjacent-round immediate repeat", "shuffledDeck.first() == previous" in ambient)
check("Track completion advances playback", "setOnCompletionListener" in ambient and "playNextTrack()" in ambient)
check("Audio pauses/resumes with Activity lifecycle", "override fun onPause()" in ambient and "override fun onResume()" in ambient)
check("MediaPlayer released when leaving Ambient Space", "override fun onDestroy()" in ambient and "releasePlayer()" in ambient)
check("Audio focus is acquired and abandoned", "requestAudioFocus(focusRequest)" in ambient and "abandonAudioFocusRequest(focusRequest)" in ambient)
check("Default volume remains intentionally moderate", "private var volume = 0.45f" in ambient)
check("No online audio stream dependency", "http://" not in ambient and "https://" not in ambient)

# The specific crash fix: Android's LayoutInflater resolves (Context, AttributeSet).
check("AmbientSceneView exposes XML constructor", "class AmbientSceneView @JvmOverloads constructor(" in scene and "AttributeSet? = null" in scene and "View(context, attrs)" in scene)
check("AmbientSceneView remains non-interactive", "isClickable = false" in scene and "isFocusable = false" in scene)
check("AmbientSceneView only exists in Ambient layout", layout.count("AmbientSceneView") == 1 and "AmbientSceneView" not in base_layout)
check("AmbientSceneView animation remains lifecycle-bound", "onAttachedToWindow()" in scene and "onDetachedFromWindow()" in scene and "animator?.cancel()" in scene)
check("Spaceship and alien remain peaceful ambient fly-bys", "drawSpaceship(canvas" in scene and "drawAlien(canvas" in scene and "drawLaserPulses" not in scene)

# Shizuku provider is checked, not changed: it matches the upstream integration contract.
check("ShizukuProvider declaration still exists", 'android:name="rikka.shizuku.ShizukuProvider"' in manifest)
check("Shizuku provider authority uses app ID", 'android:authorities="${applicationId}.shizuku"' in manifest)
check("Shizuku provider stays exported and single-process", 'android:exported="true"' in manifest and 'android:multiprocess="false"' in manifest)
check("Shizuku provider uses Shell-only access permission", 'android:permission="android.permission.INTERACT_ACROSS_USERS_FULL"' in manifest)
check("Application initializes ShizukuManager before Activities", "ShizukuManager.initialize(this)" in application and 'android:name=".GameSuiteApplication"' in manifest)
check("Permission listener is owned by Application-scoped manager", "Shizuku.addRequestPermissionResultListener(permissionResultListener)" in manager and "private val permissionResultListener" in manager)
check("Permission result listener is not tied to Gate Activity", "addPermissionResultListener" not in gate and "removePermissionResultListener" not in gate)
check("Permission requests are deduplicated while dialog is pending", "permissionRequestInFlight" in manager and "if (permissionRequestInFlight) return false" in manager)
check("Each Shizuku request has a distinct request code", "activePermissionRequestCode" in manager and "REQUEST_CODE_BASE + (generation % 20_000)" in manager)
check("Stale permission callbacks are ignored", "requestCode != activePermissionRequestCode" in manager)
check("Grant remains CONNECTING until checkSelfPermission succeeds", "verifyPermissionAfterGrant(context, 0, verifyGeneration)" in manager and "permissionRequestInFlight = false" in manager)
check("Permission verification retries after callback", "PERMISSION_VERIFY_DELAYS_MS" in manager and "attempt + 1, generation" in manager)
check("Request timeout releases stale in-flight state", "PERMISSION_REQUEST_TIMEOUT_MS" in manager and "permissionRequestGeneration == generation" in manager)
check("Binder loss invalidates any pending permission request", "permissionRequestGeneration += 1" in manager and "Shizuku Binder disconnected" in manager)
check("Shizuku request failures are logged for diagnosis", "Log.e(TAG" in manager and "GameSuite/Shizuku" in manager)
check("Pre-v11 Shizuku receives a clear unsupported-state result", "Shizuku.isPreV11()" in manager)
check("Gate displays recoverable request errors", "Permintaan izin belum dapat dikirim" in gate)

# Modified XML must remain well-formed.
xml_ok = True
xml_detail = ""
for path in [RES / "layout/activity_ambient_space.xml", RES / "values/strings.xml", APP / "AndroidManifest.xml"]:
    try:
        ET.parse(path)
    except Exception as exc:
        xml_ok = False
        xml_detail = f"{path.relative_to(ROOT)}: {exc}"
        break
check("Ambient layout, strings and manifest parse as XML", xml_ok, xml_detail)
check("Ambient audio label advertises ten sound worlds", "10 SOUND WORLDS" in strings)

# Validate Ogg/Vorbis directly in Python. This intentionally has no ffprobe/ffmpeg
# dependency, so installation works on a clean Termux environment.
def inspect_ogg_vorbis(path):
    data = path.read_bytes()
    if len(data) < 64 or data[:4] != b"OggS":
        raise ValueError("missing Ogg capture pattern or file too small")
    offset = 0
    max_granule = -1
    packet = bytearray()
    sample_rate = None
    serial = None
    while offset < len(data):
        if offset + 27 > len(data) or data[offset:offset + 4] != b"OggS":
            raise ValueError(f"invalid Ogg page at byte {offset}")
        if data[offset + 4] != 0:
            raise ValueError(f"unsupported Ogg bitstream version at byte {offset}")
        segment_count = data[offset + 26]
        table_start = offset + 27
        table_end = table_start + segment_count
        if table_end > len(data):
            raise ValueError("truncated Ogg segment table")
        lacing = data[table_start:table_end]
        body_start = table_end
        body_size = sum(lacing)
        page_end = body_start + body_size
        if page_end > len(data):
            raise ValueError("truncated Ogg page body")
        page_serial = struct.unpack_from("<I", data, offset + 14)[0]
        if serial is None:
            serial = page_serial
        elif page_serial != serial:
            raise ValueError("chained/multiplexed Ogg stream is not expected")
        granule = struct.unpack_from("<q", data, offset + 6)[0]
        if granule >= 0:
            max_granule = max(max_granule, granule)
        cursor = body_start
        for segment_size in lacing:
            packet.extend(data[cursor:cursor + segment_size])
            cursor += segment_size
            if segment_size < 255:
                if sample_rate is None and packet.startswith(b"\x01vorbis"):
                    if len(packet) < 30:
                        raise ValueError("truncated Vorbis identification packet")
                    sample_rate = struct.unpack_from("<I", packet, 12)[0]
                packet.clear()
        offset = page_end
    if not sample_rate or max_granule < 0:
        raise ValueError("Vorbis sample rate or final granule position missing")
    return max_granule / sample_rate

audio_total = 0
audio_valid = True
audio_detail = ""
for name in all_tracks:
    path = RES / "raw" / f"{name}.ogg"
    if not path.exists() or path.stat().st_size < 20_000:
        audio_valid = False
        audio_detail = f"missing/too-small: {name}.ogg"
        break
    audio_total += path.stat().st_size
    try:
        duration = inspect_ogg_vorbis(path)
        if not 45.0 <= duration <= 60.0:
            audio_valid = False
            audio_detail = f"unexpected duration {duration:.2f}s: {name}.ogg"
            break
    except Exception as exc:
        audio_valid = False
        audio_detail = f"invalid {name}.ogg: {exc}"
        break
check("All ten OGG files have valid Vorbis streams and 45-60s duration (pure Python)", audio_valid, audio_detail)
check("Combined ten-track audio size stays below 3 MB", audio_total < 3_000_000, f"{audio_total} bytes")
check("Old unused laser-themed OGG is removed from active resources", not (RES / "raw/ambient_scifi_laser.ogg").exists())

failed = [item for item in checks if not item[1]]
for i, (label, ok, detail) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {i:02d}/{len(checks):02d} {label}" + (f" — {detail}" if detail else ""))
print(f"\nRESULT: {len(checks)-len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
