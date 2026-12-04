# Game Suite — Per-game Performance Tuner implementation notes

## Entry point
- Library game card > Additional Game Settings > `PERFORMANCE TUNER`.
- New screen: `GamePerformanceActivity`.
- The existing Additional Game Settings buttons now share a rounded/ripple treatment and the existing crosshair/color/auto-apply features have contextual `?` help.
- Legacy `wm size` downscale and old renderer application have been removed from `GameSessionManager` auto-apply/revert. The old controls remain hidden in the layout for profile compatibility; the dedicated tuner owns the new performance controls.

## Execution policy
- `ShizukuOnlyExecutor` is the only command gateway for the new tuner.
- Each command checks Shizuku binder, app permission, and `id -u == 2000` (Android shell UID).
- UID 0 is rejected. There is no `PrivilegedExec`, `RootUtils`, `su`, or libsu fallback in the tuner.
- The older DisplayController refresh-rate path was also changed to Shizuku shell only and UID 2000.

## Implemented controls
- Downscale Factor: 1.0x/default, 0.9x, 0.8x, 0.7x, 0.6x, 0.5x. Uses `cmd game set --downscale`, `device_config put/get game_overlay`, `cmd game mode performance`, and reset commands. Factor 1.0x maps to reset/default. Android 12+ gate is applied; factors below 0.7x show a warning.
- Runtime Compiler: `verify`, `speed-profile`, `speed`, `everything` via `cmd package compile -m <mode> -f <package>`.
- Trim Caches: uses the supplied `cmd package trim-caches 999999999999` command.
- HWUI renderer: supplied `debug.hwui.renderer` values (skiagl, skiavk, vulkan, opengles; default clears the property).
- ANGLE: package-specific global settings lists are merged without replacing other packages; reset removes this package and deletes empty keys.
- Composition Type: supplied values cpu/gpu/c2d/dyn for `debug.composition.type`.
- Refresh Rate: supported display modes only; uses min/max/peak/user refresh-rate keys and a default/reset option.
- Debug keys for which the supplied reference did not give a value are documented but deliberately not executed (force_msaa, swapinterval, fps_divisor, latch_unsignaled, performance.tuning, etc.).

## UX
- All actual operations use one blocking loading overlay: smooth 2.6s continuous gear rotation, `Loading...`, operation detail, touch/input blocking, looping generated mechanical sound, fade-in/fade-out, and sound fade-out.
- The operation result is shown only after command execution and read-back checks.
- `Applied` is used only when the applicable read-back succeeds. Otherwise the UI shows `Not Applied` and the Android output/reason.
- Every tuner feature header has a `?` help dialog.
- Active configuration summary distinguishes per-game values from global settings. Global HWUI/composition/refresh-rate ownership is tracked so one game's global setting is not falsely treated as another game's lost setting.
- Recovery checks run when the Performance Tuner opens. The user gets `PULIHKAN` or `TIDAK`; restore attempts are re-verified. Choosing `TIDAK` clears the stale saved baseline for the affected feature.

## Validation performed
- All 40 XML files parse successfully.
- Modified Additional Game Settings IDs are unique.
- `GamePerformanceActivity` is declared in the manifest and linked from `GameCustomizeActivity`.
- Generated loop WAV is present and non-empty.
- `ShizukuOnlyExecutor` compiles in isolation against a minimal ShizukuManager stub.
- Kotlin parser scan found no syntax diagnostics in the new activity/view/executor sources.
- Static scan confirms no root executor calls in the new tuner.

## Not verified in this environment
- No Android SDK / `android.jar`, Gradle executable, Gradle wrapper script, or wrapper JAR was present in the uploaded archive. A full Android compile/APK build could not be run.
- No physical-device test was possible. The exact command availability and property write permissions vary by Android release/OEM; the UI reports failed/unverified operations instead of assuming success.
- Compiler mode read-back is not uniform across Android versions. The screen records the successful compile command and package status fingerprint as “last applied”; it does not claim the exact ART mode can always be queried.
- Renderer and composition properties are global HWUI/system properties, not per-game graphics-engine switches. Refresh rate is also system-wide. ANGLE and Game Mode downscale are package-targeted.
