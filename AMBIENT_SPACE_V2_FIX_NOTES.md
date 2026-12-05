# Game Suite V2 — Ambient Space crash + Shizuku Gate reliability + 10 calm tracks

Date: 2026-12-05

## Ambient Space crash

`activity_ambient_space.xml` inflates `com.gamespace.app.AmbientSceneView`. Android's `LayoutInflater` requests the `(Context, AttributeSet)` constructor. The earlier custom view only provided `(Context)`, producing the reported `NoSuchMethodException`. The view now has an `@JvmOverloads` constructor with `AttributeSet? = null` and calls `View(context, attrs)`.

The view remains non-interactive and only runs while attached to Ambient Space. It reuses the existing shared background; it does not alter the shared background view or other pages. The spacecraft fly-by and friendly alien remain soft ambient decoration. No firing animation is included.

## Shizuku Gate reliability

The existing `ShizukuProvider` declaration and `GameSuiteApplication` initialization were already present and match the official Shizuku integration contract; they are deliberately not modified.

The previous Gate Activity owned the permission-result listener and removed it in `onDestroy`. A permission confirmation can outlive/recreate that Activity. The result listener is now owned by the Application-scoped `ShizukuManager.initialize()` lifecycle. A request remains in `CONNECTING` until `checkSelfPermission()` confirms the actual grant; duplicate taps are suppressed. Each request receives a distinct request code, stale callbacks are ignored, verification retries are bounded, and a 45-second watchdog clears a request that never returns. Binder loss and request exceptions are logged under `GameSuite/Shizuku`.

This improves request/callback lifecycle reliability. It cannot verify the target phone's Shizuku Authorized Apps list from this build environment; a real-device grant test is still required.

## Audio

Ten locally bundled, original, low-level soundscapes are played in a shuffled, one-track-at-a-time rotation. The deck contains the four existing non-laser tracks, a calm Quiet Star Signals replacement, and five new tracks: Solar Wind Lullaby, Orbital Rain, Aurora Engines, Moonlit Signals, and Cosmic Tides. Each item is used once per round and the next round avoids repeating the previous round's final item. The player starts at 45% volume, pauses while the Activity is backgrounded, and releases MediaPlayer/audio focus on exit.

The old `ambient_scifi_laser.ogg` asset is backed up and removed by the installer because it is no longer registered in the active player.

## Scope and backup

Installer updates only:
- `AmbientSceneView.kt`
- `AmbientSpaceActivity.kt`
- `ShizukuManager.kt`
- `PermissionGateActivity.kt`
- six new OGG files
- the one Ambient shuffle label in `strings.xml`
- validator and notes
- removes the previous unused laser-themed OGG after backing it up

It does not edit `AndroidManifest.xml`, `GameSuiteApplication.kt`, `ShizukuProvider`, Drag, Macro, Library navigation, other screens, or shared background classes. Every touched or removed file is backed up before mutation, and validator failure triggers rollback.

## Verification limits

Static checks, Kotlin compilation against API stubs, XML parsing, audio metadata checks, and installer tests on a disposable copy can be run here. A full Android Gradle build and actual Shizuku permission grant/authorized-list check must still be performed on the user's device/repository environment.

## Installer validation compatibility correction
The first V2 package's audio validator called external `ffprobe`, which is not
installed by default in Termux and caused an otherwise valid install to roll
back. The corrected validator parses Ogg/Vorbis page headers and granule
positions with Python's standard library, verifies the Vorbis sample rate,
and checks the 45–60 second duration range. It does not require ffprobe,
ffmpeg, or any additional package.
