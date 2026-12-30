#!/usr/bin/env python3
"""Source regression checks for local/offline Game Suite music playback."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
RES = ROOT / "app/src/main/res"

def read(path):
    p = ROOT / path
    return p.read_text(encoding="utf-8") if p.exists() else ""

checks = []
def check(label, condition):
    checks.append((label, bool(condition)))

models = read("app/src/main/java/com/gamespace/app/MusicLibraryModels.kt")
visuals = read("app/src/main/java/com/gamespace/app/MusicVisuals.kt")
activity = read("app/src/main/java/com/gamespace/app/MusicLibraryActivity.kt")
bubble = read("app/src/main/java/com/gamespace/app/FloatingControlBubble.kt")
game_list = read("app/src/main/java/com/gamespace/app/GameListActivity.kt")
layout = read("app/src/main/res/layout/activity_game_list.xml")
manifest = read("app/src/main/AndroidManifest.xml")
about = read("app/src/main/java/com/gamespace/app/LibraryAboutActivity.kt")
workflow = read(".github/workflows/build-apk.yml")

quick = bubble.split("private fun buildQuickToggles(content: LinearLayout)", 1)
quick = quick[1].split("private fun addToggle(", 1)[0] if len(quick) == 2 else ""

check("Music is a local-only feature using Android MediaPlayer, with no network stream URL",
      "MediaPlayer()" in models and "prepareAsync()" in models and "https://" not in models and "http://" not in models)
check("Imported audio is copied into app-private offline_music storage",
      'File(app.filesDir, "offline_music")' in models and "openInputStream(uri)" in models and "source.copyTo(output)" in models)
check("Local music catalog and playlist metadata persist without an account or server",
      'getSharedPreferences(PREFS' in models and "tracks_json" in models and "playlists_json" in models)
check("Library imports audio through Android document picker and supports multiple files",
      'Intent.ACTION_OPEN_DOCUMENT' in activity and 'type = "audio/*"' in activity and "EXTRA_ALLOW_MULTIPLE" in activity)
check("Library supports direct single-track playback and opens the shared playlist editor",
      "playTrack(track)" in activity and "createPlaylistDialog()" in activity and "openPlaylistEditor(playlist.id)" in activity)
check("Library presents a dedicated flagship vinyl and tone player",
      "VinylRecordView(this)" in activity and "MusicToneView(this)" in activity and "NOW PLAYING" in activity)
check("Library preview releases playback when its page leaves the foreground",
      "stopIfOwner(this, GameSuiteMusicPlayer.OWNER_LIBRARY)" in activity and "override fun onStop()" in activity)
check("Single-track repeat and playlist repeat are stored as separate settings",
      "REPEAT_TRACK_KEY" in models and "REPEAT_PLAYLIST_KEY" in models and "setRepeatTrack" in models and "setRepeatPlaylist" in models)
check("Playback supports repeat-one, playlist advance and playlist wrap",
      "repeatTrack(context)" in models and "queueIndex < queueIds.lastIndex" in models and "repeatPlaylist(context)" in models)
check("Vinyl rotation and tone bars only animate while attached and active",
      "if (active)" in visuals and "onDetachedFromWindow()" in visuals and "postInvalidateDelayed(frameIntervalMs)" in visuals)
check("Advanced Tools provides lightweight in-game vinyl/tone and playback controls",
      'toolRow("◉", "Offline Music"' in bubble and "musicPanelVinyl = VinylRecordView(context)" in bubble and "musicPanelTone = MusicToneView(context)" in bubble)
check("Floating Panel can select imported tracks and playlists but cannot import files",
      "SELECT A LOCAL TRACK" in bubble and "PLAYLISTS" in bubble and "ACTION_OPEN_DOCUMENT" not in bubble and "IMPORT MUSIC" not in bubble)
check("Music is absent from Quick Tools/Quick Toggles",
      bool(quick) and "Music" not in quick and "music" not in quick and "Offline Music" not in quick)
check("Game-session playback releases when Floating Panel is hidden",
      "GameSuiteMusicPlayer.stopIfOwner(context, GameSuiteMusicPlayer.OWNER_GAME)" in bubble and "fun hide()" in bubble)
editor = read("app/src/main/java/com/gamespace/app/PlaylistEditorView.kt")
check("Playlist Studio supports persistent track removal and drag reordering",
      "fun removeTrackFromPlaylist" in models and "fun moveTrackInPlaylist" in models and "startDragAndDrop" in editor)
check("Playlist rows start at the selected position and live queues follow saved changes",
      "fun playPlaylistTrack" in models and "activePlaylistId" in models and "onPlaylistChanged" in models)
check("Session Library and Floating Panel open the shared in-place Playlist Studio",
      "openPlaylistEditor(playlist.id)" in activity and "renderPlaylistEditorPanel(playlist.id)" in bubble and "PlaylistEditorView(" in activity and "PlaylistEditorView(" in bubble)

check("Library navigation opens the Music Library activity",
      '@+id/navMusicLibrary' in layout and "R.id.navMusicLibrary" in game_list and "MusicLibraryActivity::class.java" in game_list)
check("Music Library Activity is registered as an internal landscape screen",
      'android:name=".MusicLibraryActivity"' in manifest and 'android:exported="false"' in manifest)
check("About page documents offline ownership and lifecycle behavior",
      'InfoItem("Offline Music"' in about and "Overlay Service" in about)
check("GitHub Actions invokes the dedicated offline music regression checks",
      "validate_offline_music.py" in workflow)

xml_errors = []
for path in (ROOT / "app/src/main").rglob("*.xml"):
    try:
        ET.parse(path)
    except Exception as exc:
        xml_errors.append(f"{path.relative_to(ROOT)}: {exc}")
check("All Android XML files parse", not xml_errors)

failed = 0
for index, (label, ok) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {index:02d}/{len(checks):02d} {label}")
    failed += not ok
if xml_errors:
    for error in xml_errors:
        print("XML ERROR", error)
print(f"RESULT: {len(checks)-failed}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
