# CubeReactor

## Editions and rewarded unlocks

The Android build produces two installable variants:

- **Public Edition** has the fixed installed package ID `com.cubecore.dr`. Sensitivity, Nexus, and Theme Studio are optional premium modules. One fully earned rewarded ad unlocks only the selected module for 30 minutes. Closing/skipping an ad or a failed/unavailable ad never unlocks it.
- **Developer Edition** has the fixed installed package ID `com.cubecore.dr.developer`, skips ads entirely, and opens the app's premium gates. System capabilities still require their real Android permissions and any needed Shizuku runtime.

These package IDs are stable project configuration and must not be changed in later feature/UI updates. The Gradle `namespace` intentionally remains `com.gamespace.app` for existing Kotlin, R, and BuildConfig references; it is not the installed package ID. Do not change the namespace unless performing a separate, complete source-package migration.

The Public build defaults to Google's official test AdMob app and rewarded-unit IDs. These are test ads, not live monetization. A release publisher must configure approved IDs and appropriate privacy/consent handling before a production release. No publisher IDs are embedded in source.

---

A performance-overlay utility for Android: a home screen where you pick a
game (Mobile Legends and Free Fire pre-filled, or add your own), then
per-game settings for a crosshair overlay, a live FPS/CPU/RAM/temperature/
GPU HUD, system-wide color grading presets (Vivid, Ocean, Warm,
Grayscale), and a render-resolution downscale — all usable while the game
itself is in the foreground.

This is an original app, built clean — it does not touch, decompile, or
depend on any other app. It only reads public system stats and writes
Android's own built-in color-matrix setting.

## Build the APK from your phone (GitHub Actions, no PC needed)

This project includes `.github/workflows/build-apk.yml`, which builds a
debug APK on GitHub's own servers whenever you push to the repo — no
Android SDK on your device required.

**1. Upload the project to your repo (e.g. `louded-space`), from the browser:**
1. Open your repo on github.com (works in Chrome/any mobile browser).
2. Tap **Add file → Upload files**.
3. Tap **choose your files** and pick `GameSpace-android-project.zip`
   directly — GitHub's uploader auto-extracts a `.zip` you select or drop
   there, so you don't need to unzip it yourself first.
4. Wait for the file list to populate (all the folders/files inside),
   then scroll down and tap **Commit changes**.

**2. Let it build:**
- A push to `main`/`master` triggers the workflow automatically. If your
  default branch is named differently, or you want to re-run it: go to
  the **Actions** tab → **Build debug APK** → **Run workflow**.
- Build takes a few minutes. Refresh the Actions tab to watch progress.

**3. Download the APK:**
- Once the run shows a green check, open that run → scroll to
  **Artifacts** → tap **GameSpace-debug-apk** → it downloads a `.zip`
  containing `app-debug.apk`. Extract that (any file manager app) and
  install it (enable "install from unknown sources" if prompted).

No signing is done (it's a debug build), so Android will show the usual
"unverified developer" warning on install — that's normal for a debug
APK you built yourself.

## Install the Flagship redesign update from Termux

1. Download `GameSuite-Flagship-Neon-Reference-Update.tar.gz` to the phone's Download folder.
2. In Termux, run (shared storage must already be available):
   ```sh
   mkdir -p "$HOME/GameSuite-Flagship-Neon-Update"
   tar -xzf /sdcard/Download/GameSuite-Flagship-Neon-Reference-Update.tar.gz -C "$HOME/GameSuite-Flagship-Neon-Update"
   bash "$HOME/GameSuite-Flagship-Neon-Update/INSTALL_GAMESUITE_FLAGSHIP_NEON_UPDATE.sh" "$HOME/Daren"
   ```
   The installer checks the Game Suite package ID, creates a timestamped backup
   in `/sdcard/Download`, applies only the files in this update, and runs the
   source regression checks when Python 3 is available. It does not commit or push.
3. Review the changes before publishing:
   ```sh
   cd ~/Daren
   git status --short
   git diff --check
   git diff --stat
   ```
4. Stage and publish after reviewing the pull result:
   ```sh
   git add -A
   git diff --cached --check
   git diff --cached --stat
   git commit -m "Match Floating Panel to flagship neon reference"
   git push origin main
   ```
5. Open GitHub → **Actions** → latest **Build debug APK** run. Download the
   `GameSpace-debug-apk` artifact only after the workflow shows a green check.

## Alternative: build locally in Android Studio (if you get PC access)

Android Studio → Open → select the `GameSpace` folder → let Gradle sync
(Android Studio offers to regenerate the missing `gradlew` wrapper script
automatically the first time it opens the project) → Run, or
Build → Build Bundle(s)/APK(s) → Build APK(s).

## Using it

Home screen (`GameListActivity`) lists your games. Tap **Izin** (top
right) once to grant permissions (see below). Tap a game to open its
customization screen (`GameCustomizeActivity`): crosshair style, color
preset, a downscale slider (50%-100% of native resolution), and the stats
HUD toggle — each saved per game. **Start in-game overlay** applies all of
it and starts the foreground service; **Buka game ini** launches the
game's app directly if its package is installed. Use **+ Tambah game** on
the home screen to add any other game by name (and optionally its package
name, so "Buka game ini" works for it too).

Downscale needs Shizuku or root (see below) — it changes the system's
actual render resolution via `wm size`, which no app can do with a public
permission alone. Setting it back to 100% restores native resolution.

**Real-time performance HUD:** the stats overlay now draws a live scrolling
CPU/RAM line graph and a color-zoned temperature arc gauge, updating every
500ms, alongside the exact FPS/CPU/RAM/temp/GPU numbers. Every point on
the graph and every needle position comes from a reading taken that tick
(`SystemStatsReader` / `PrivilegedExec`) — nothing is randomized or
pre-set to look busy.

**Game Lab (touch test):** from the home screen, **Game Lab** opens an
8-second real touch-capability test. It records the actual maximum number
of simultaneous fingers your screen reported and the actual average
interval between touch samples (i.e. your digitizer's real report rate),
then shows a score computed from those two real numbers — documented in
`TouchTestActivity`'s comments, not a random or fixed value.

**Resolution safety net:** a downscale's state is now persisted, and
`ResolutionBootReceiver` double-checks it's back to native after any
reboot. The overlay's notification also has a one-tap **Revert
resolution** button (`ResolutionRevertReceiver`) in case a game looks
wrong and you want native resolution back immediately without reopening
the app. Stopping the overlay (however it stops) also resets resolution.

**Offline Music Library:** audio files selected by the user are copied into app-private storage (`filesDir/offline_music`) and catalogued locally. Library includes direct playback, local playlists, and a premium vinyl/tone visual. During a game session, Advanced Tools in the Floating Panel can select an imported track or playlist, control playback, and choose repeat-one or repeat-playlist behavior. No music import exists in the Floating Panel or Quick Switches. Playback is released when the Library preview page or game overlay session ends; decorative animation runs only while audio is playing.

**In-game Floating Panel:** the expanded HUD follows the supplied flagship
reference: one long horizontal GS / Game Suite header with live CPU, temperature,
FPS and local-time segments; two matching Control Deck / Quick Switches panels;
and illuminated vertical brightness and media-volume controls at the left and
right edges. The bottom of each deck also retains its horizontal slider and live
percentage. Dark translucent glass, thin crimson borders and visible red edge
glow are used throughout; the game/app backdrop remains sharp (no per-window blur-behind).
Unavailable monitoring values show as —. Quick Toggles provide direct access to
Sensitivity, Nexus, Macro, Crosshair, and Monitor HUD. System controls and other
utilities remain under Quick System and Advanced Tools.

App Shortcuts in Quick System list installed launcher apps with their original
Android labels and icons. Tapping one requests a centered Freeform window through
the public `ActivityOptions.setLaunchBounds()` API. It does not use Shizuku or
root, and it does not fall back to a fullscreen launch when the device does not
report Freeform support. Android/ROM support still determines whether a floating
window is actually shown.

**Sensitivity:** open **Advanced Tools → Sensitivity** to adjust X/Y scaling
(0.50×–5.00×), acceleration, smoothing, and the active touch area (Left, All,
Right, or Focus). The settings are stored separately and applied through the
Sensitivity native engine when a game session is active. The feature requires
Shizuku, direct touchscreen access, and uinput support from the Android kernel.
Some devices restrict these permissions; when access is unavailable, the app
reports the reason and leaves the saved settings unchanged.

## First-run setup, in the app

1. **Allow overlay** — standard "draw over other apps" permission,
   requested via the normal system dialog.
2. **Enable Shizuku** (recommended privilege mode) — install the
   [Shizuku app](https://shizuku.rikka.app/) separately (Play Store or
   GitHub release). Start it via wireless debugging or Shizuku's own
   "start via root" option, then grant Game Suite its one-time permission at
   the initial Gate. Before entering the main app, Gate starts persistent Macro
   and Sensitivity `newProcess()` RPC hosts and waits for both to answer ping. Sensitivity communicates over stdin/stdout JSON lines. The app does not use
   Shizuku UserService, AIDL, or a separate LocalSocket handshake.
3. **Allow color presets (adb/root)** — only needed if you're *not* using
   Shizuku. Either:
   ```
   # Public Edition
   adb shell pm grant com.cubecore.dr android.permission.WRITE_SECURE_SETTINGS
   # Developer Edition
   adb shell pm grant com.cubecore.dr.developer android.permission.WRITE_SECURE_SETTINGS
   ```
   or let the app fall back to `su` on a rooted device.
4. Pick a crosshair style, toggle the stats HUD, pick a color preset, then
   **Start in-game overlay**. Switch to your game — the overlay stays on
   top as a foreground service.

Privilege order the app uses automatically: **Shizuku → root (`su`) →
direct permission**, whichever is available, shown live on the main screen
as "Privileged mode: shizuku / root / none".

## What's real vs. approximate, and why

- **CPU %, RAM, battery/CPU temperature** — read from `/proc/stat`,
  `ActivityManager.MemoryInfo`, and `/sys/class/thermal/*`. These are
  public on stock Android, no root needed. Thermal-zone *numbering* is
  chipset-specific, so `SystemStatsReader` tries a short list of common
  paths; add more in `cpuThermalCandidates` if your device's zone isn't
  one of them (check `adb shell cat /sys/class/thermal/thermal_zone*/type`
  on your device to find the CPU one).
- **GPU clock** — same idea, vendor-specific `/sys` nodes
  (`gpuClockCandidates`). Many OEMs lock these down; if none are
  readable you'll see "n/a" rather than a made-up number.
- **FPS of the game underneath** — Android has no public API for "what FPS
  is this other app rendering at." With root, this app estimates it from
  `dumpsys gfxinfo <foreground-package> framestats`, which is how tools
  like this generally do it. Without root it shows "n/a" rather than
  faking a number.
- **Color presets** — these genuinely change the whole screen's color
  grading (including the game), using Android's system color-matrix setting.
  The setting is related to the system color-correction feature; it does not
  register a Game Suite AccessibilityService or require Accessibility access.

## Project layout

```
app/src/main/java/com/gamespace/app/
  GameListActivity.kt       home screen: pick/add a game (launcher activity)
  GameCustomizeActivity.kt  per-game crosshair/color/downscale/stats + start
  GameListAdapter.kt        RecyclerView adapter for the home screen
  GameProfile.kt            per-game settings model + JSON (de)serialization
  GameProfileStore.kt       SharedPreferences-backed list of GameProfiles
  DisplayScaler.kt          applies/resets downscale via `wm size`, persists state
  FloatingControlBubble.kt  premium dual-deck HUD, live temperature/time cards, Quick Switches and Advanced Tools
  PerfGraphView.kt          real-time scrolling CPU/RAM line graph (custom View)
  TempGaugeView.kt          real-time color-zoned temperature arc gauge
  TouchTestView.kt          records real multitouch count + sample interval
  ScoreRingView.kt          renders a score (computed elsewhere) as a ring
  TouchTestActivity.kt      Game Lab: runs the 8s touch test, computes the score
  ResolutionBootReceiver.kt verifies resolution is native after reboot
  ResolutionRevertReceiver.kt handles the notification's "Revert resolution" button
  MainActivity.kt           permission requests screen ("Izin" button)
  OverlayService.kt         foreground service hosting both overlays
  CrosshairOverlayView.kt   movable crosshair window
  StatsOverlayView.kt       compact live metrics HUD window
  SystemStatsReader.kt      CPU/RAM/temp/GPU reads (no privilege needed)
  RootUtils.kt              su wrapper (root backend) + shared output parsers
  ShizukuManager.kt         Shizuku binder/permission + newProcess Reflection
  MacroShizukuClient.kt     Macro app_process shell runtime
  SensitivitySettings.kt    X/Y, acceleration, area and focus settings
  SensitivityShizukuClient.kt persistent stdin/stdout JSON-RPC over newProcess
  SensitivityShellMain.kt   privileged app_process RPC host
  SensitivityNative.kt      JNI bridge to native touch engine
  SensitivityAdvancedOverlay.kt three-column Advanced Tools redesign
  SensitivityFocusOverlay.kt plain-circle Focus editor with Opacity/Size controls
  app/src/main/cpp/         Sensitivity C++17 uinput engine
  PrivilegedExec.kt         picks Shizuku, falls back to root, exposes exec()
  ColorFilterManager.kt     applies the color-matrix presets
```

## Extending it

- Add more crosshair styles: drop a vector drawable in `res/drawable/`,
  add a `RadioButton` in `activity_main.xml`, wire it in
  `MainActivity.crosshairGroup`'s listener.
- Add more color presets: add an entry to `ColorFilterManager.PRESETS`
  (a 4x4 column-major matrix) and a radio button.
- Crosshair size/opacity controls, a slider for HUD update interval, and
  saving the chosen preset across restarts (`SharedPreferences`) are the
  natural next additions — the current build keeps state in memory only.


## December 8, 2026 — Library and Floating Panel layout refinement

The Library selector now uses graphite surfaces, restrained Theme Studio accents and a 230 ms selection transition without competing RecyclerView cross-fades. Thermal/network surfaces and the ping graph use the currently selected accent.

Floating Panel geometry uses the safe display area and switches to vertically stacked decks on compact landscape screens. This prevents the two decks from intruding into the left brightness and right volume rails. Window reveal is coordinated once at 420 ms, collapse is 230 ms, decorative in-game header loops are removed, and expanded-panel telemetry refreshes every 1.5 seconds. Run `python3 validate_floating_panel_layout.py` to check common display layouts.
