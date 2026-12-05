# Game Suite V2 — Ambient Space Dynamic Events + Fullscreen

## Scope
This patch is a follow-up to the already-installed and pushed Ambient Space V2 + Shizuku Gate fix. It touches only Ambient Space Activity, its private event layer/scheduler/SFX controller, the Ambient Space layout, and ten new local event SFX assets. It does not modify Shizuku, Drag, Macro, AndroidManifest, GameSuiteActivity, SpaceshipBackgroundView, Library navigation, or any shared screen.

## Fullscreen UX
- Ambient Space still extends `GameSuiteActivity`, preserving the existing shared animated space background.
- The activity inherits the app's immersive system-bar hiding behavior.
- The page now contains only a single `‹ LIBRARY` return button. The title/subtitle, Now Playing dock, Play/Pause, Next, and volume slider are removed from the layout.
- The ten calm ambient music tracks remain local, shuffled one-track-at-a-time, with the existing moderate fixed volume (45%). They pause on Activity pause and release on exit.

## Ten dynamic events
1. UFO Abduction — approaches the upper-left rim of the existing upper-right planet; illuminates a beam; a small alien descends, walks around the surface for several seconds, is lifted by the second beam, boards, and the UFO departs.
2. Deep Space Flyby — a spacecraft follows a randomized curved Bézier path.
3. Meteor Drift — a group of small meteors traverse randomized paths.
4. Lost Satellite — a slowly rotating satellite follows a randomized curved path.
5. Cosmic Dogfight — two ships follow randomized opposing curves with brief soft laser flashes.
6. Planet Ambush — a ship appears to clear the existing planet rim and departs on a variable curve.
7. Wormhole Opening — a portal appears at a randomized position and gently opens/closes.
8. Alien Fleet — several small saucers cross in a randomized formation.
9. Asteroid Collapse — a large asteroid breaks into smaller randomized fragments.
10. Cosmic Entity — a quiet abstract light-form drifts across a randomized trajectory.

Only one event is active at a time. Event trajectories and scene variants are randomized per appearance. The scheduler uses per-type cooldowns: UFO Abduction selects 30, 60, or 120 seconds; the three common events re-arm after a randomized 40–130 seconds; the six rare events re-arm after a randomized 120–600 seconds. A randomized quiet gap follows each event to prevent visual/audio collisions. While the page is paused/backgrounded, animation and sound stop; schedule and event progress are shifted by the paused duration so overdue events do not burst on resume.

## Event SFX
- Ten new original local OGG files, one dedicated clip for each event.
- SoundPool max streams = 1, so event clips cannot overlap each other.
- SFX volume is intentionally quiet (0.22–0.30 peak gain) alongside the calm ambient music.
- Each clip is 8.4 seconds and receives a runtime envelope with 720 ms fade-in and 1,100 ms fade-out to avoid abrupt edges.
- SFX loading failure is non-fatal: visuals and ambient music continue; detailed diagnostics go to Logcat.
- SoundPool and callbacks are released/removed on Activity destruction; current effect stops on Activity pause.

## Validation performed
- 39/39 Termux-safe static/resource checks passed.
- Kotlin compilation of AmbientSpaceActivity, AmbientSceneView, AmbientEventScheduler, and AmbientEventAudio passed against Android/AndroidX API stubs.
- Six-hour deterministic scheduler simulation produced all ten event types and verified all minimum per-type cooldown rules.
- SFX envelope tests verified zero start/end, bounded peak, smooth attack and release, and no overshoot.
- All ten SFX OGG streams have valid Vorbis headers and 8.4-second duration; combined size is 321,437 bytes.
- Installer tested twice on a disposable copy of the source archive plus the already released Ambient V2 and Shizuku Gate patches.

## Runtime verification limits
No full Android Gradle build or real Redmi 10 rendering/audio test was performed in this environment (Android SDK/complete Gradle wrapper is not available). Device testing is still required to check exact rendering scale, SoundPool behavior, and the visual event's fit with the phone's background. No patch can guarantee absence of all runtime bugs without that device test.
