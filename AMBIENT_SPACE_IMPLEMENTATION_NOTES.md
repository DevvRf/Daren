# Game Suite V2 — Ambient Space

Date: 5 December 2026

## Feature behavior
- Adds an `AMBIENT SPACE` entry to the Library sidebar.
- Opens a minimal immersive landscape screen.
- Reuses the exact existing `GameSuiteActivity` / `SpaceshipBackgroundView` animated background; no shared background source is changed.
- Adds a transparent decorative scene layer only inside Ambient Space: a spacecraft periodically flies across the screen and fires brief laser pulses; a small friendly alien drifts by later in the cycle.
- The ship, laser and alien are drawn in a lightweight custom Canvas view. The view does not intercept touch and is not referenced by any other Activity.
- Autoplays five locally bundled original soundscapes in a shuffled deck. Each round plays all five once; the next round is shuffled and avoids repeating the previous round's final track at the new round start.
- Minimal controls: play/pause, next sound, and volume. No game tools, telemetry, settings panels, or feature cards.
- Audio pauses when the page loses foreground, resumes unless the user explicitly paused it, and releases MediaPlayer/audio focus when leaving.
- No Shizuku source, Drag/Macro source, permissions, or build configuration is modified.

## Five original audio assets
1. `ambient_black_hole.ogg` — slow deep resonant drone and soft filtered cosmic air.
2. `ambient_space_ship.ogg` — gentle engine-room hum and low mechanical harmonics.
3. `ambient_scifi_laser.ogg` — a quiet atmospheric bed with sparse distant soft laser pulses.
4. `ambient_nebula_drift.ogg` — original relaxing sci-fi pad soundscape, warm and slowly drifting.
5. `ambient_starlight_reverie.ogg` — original relaxing sci-fi soundscape with sparse glassy celestial tones.

All tracks are bundled locally, synthesized for this feature, and do not require internet streaming or third-party copyrighted audio.

## Files installed
New files:
- `app/src/main/java/com/gamespace/app/AmbientSpaceActivity.kt`
- `app/src/main/java/com/gamespace/app/AmbientSceneView.kt`
- `app/src/main/res/layout/activity_ambient_space.xml`
- `app/src/main/res/drawable/bg_ambient_dock.xml`
- five `app/src/main/res/raw/ambient_*.ogg` files

Existing files patched surgically by installer:
- `app/src/main/java/com/gamespace/app/GameListActivity.kt`
- `app/src/main/res/layout/activity_game_list.xml`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/values/strings.xml`

## Verification
Run `python3 validate_ambient_space.py` in the project root. Static validation checks Activity wiring, shuffle behavior, lifecycle/audio-focus cleanup, Ambient-only canvas scene, Library/manifest integration, XML parsing, OGG headers, and resource size. Full Android Gradle build and runtime/audio verification must still be performed through the user's GitHub Actions build and on the Redmi 10.
