# Game Suite V2 — Library Big Update (First Implementation Batch)

## Scope implemented in this batch

- `RunDashboardActivity` is redesigned as a landscape game detail page.
- The selected game's real package name and installed application icon are shown when available.
- Existing per-game settings navigation to `GameCustomizeActivity` is preserved.
- The old 1.5-second hold-to-play timer is replaced by `SwipeLaunchView`.
- Swipe progress follows the user's horizontal swipe; releasing before the threshold cancels and resets the control.
- A successful swipe runs the existing `GameSessionManager.applyProfile()` and `GameLaunchIntroOverlay.arm()` path before launching the selected package.
- Swipe sound is separated into start, progress-loop, and launch-confirmation cues. Progress-loop volume and rate react to gesture progress.
- The launch-confirmation sound is allowed to finish after the detail Activity transitions to the game.
- The Library and game detail activities are explicitly landscape.
- CPU temperature and battery temperature are labelled separately in the detail metrics; the latency card says TCP latency rather than implying ICMP ping.

## New files

- `app/src/main/java/com/gamespace/app/SwipeLaunchView.kt`
- `app/src/main/java/com/gamespace/app/SwipeLaunchSfx.kt`
- `app/src/main/res/raw/swipe_start.wav`
- `app/src/main/res/raw/swipe_charge.wav`
- `app/src/main/res/raw/swipe_launch.wav`

## Existing files updated

- `app/src/main/java/com/gamespace/app/RunDashboardActivity.kt`
- `app/src/main/res/layout/activity_run_dashboard.xml`
- `app/src/main/AndroidManifest.xml`

## Validation performed

- Parsed all Android XML files successfully (40 XML files, no XML parse errors).
- Verified all `R.id` references in `RunDashboardActivity` exist in the new layout.
- Verified all three new WAV resources exist and are non-empty.
- Verified the archive can be listed after packaging.

## Build limitation

This environment has Java 21 but no Gradle executable, no Gradle wrapper scripts/JAR in the uploaded archive, and no Android SDK / `android.jar`. Therefore an Android Gradle build cannot be run here. No successful APK build is claimed. The project still needs a build in the user's GitHub Actions environment or an Android SDK environment, followed by device testing on the Redmi 10.

## Not yet implemented in this batch

The larger Library dashboard redesign from `LIBRARY BIGUPDATE.txt` (center-focus game selector, Library Ping Radar and Thermal panels, animated X/background, animation-quality settings, and the Mode page) remains the next implementation phase. This batch is limited to the game detail page and swipe-to-launch flow requested as the immediate first work item.
