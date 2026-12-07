# Game Suite — Flagship Floating Panel (Reference-Matched Layout)

This update changes the expanded in-game Floating Panel to match the supplied crimson gaming HUD reference rather than the earlier stacked telemetry-card layout.

## Visual composition

- One wide horizontal top bar with the GS emblem, Game Suite branding, Flagship · Live Session subtitle, CPU, temperature, FPS, local time, Theme Studio/settings, minimize, and close controls.
- Two equally sized main decks. Landscape places Control Deck and Quick Switches side by side; portrait uses a stacked fallback while retaining balanced side controls.
- Slim vertical brightness control on the left and media-volume control on the right.
- Both decks retain their bottom horizontal slider: Volume in Control Deck and Brightness in Quick Switches.
- Dark translucent glass surfaces, fine crimson outlines, visible red edge glow, white primary text, muted gray descriptions, and restrained row dividers.
- The game/app backdrop stays sharp. Floating panels use translucent dark-glass surfaces and crimson neon outlines without per-window blur-behind, avoiding disconnected blurred slices.

## Live values and system controls

- CPU usage is sampled from the existing `SystemStatsReader`.
- Temperature uses a real CPU or battery temperature reading; it displays `n/a` when unavailable.
- FPS uses the existing privileged foreground-package / `dumpsys gfxinfo framestats` reader asynchronously and is throttled. It displays `n/a` when Shizuku/root access or frame data is unavailable; it is an estimate, not a fabricated or guaranteed display-refresh number.
- Local time uses the device clock.
- Vertical and horizontal brightness controls share `BrightnessController`, use Android `WRITE_SETTINGS`, and stay synchronized.
- Vertical and horizontal volume controls share the Android media stream controller and stay synchronized.

## Existing functionality preserved

- Quick Switches are intentionally limited to Sensitivity and Macro ON/OFF, matching the reference.
- Other controls remain available under Control Deck → Quick System or Monitor Settings: Wi-Fi, Bluetooth, screenshot, app shortcuts, Crosshair, Monitor HUD, Do Not Disturb, Auto Brightness, Keep Screen On, Auto Rotate, and per-metric HUD settings.
- Existing Macro and Sensitivity engines, Shizuku processes, callbacks, service lifecycle, recovery handling, and settings persistence are not rewritten by this UI update.
- Drag remains removed, per the user's explicit decision.

## Verification

- `validate_floating_panel_flagship.py`: 33/33 source-level checks pass.
- `validate_sensitivity_module.py`: 55/55 checks pass.
- `validate_shizuku_integration.py`: source-level checks pass.
- `validate_gamesuite_flagship_update.py`: 64/64 checks pass.
- A full Android Gradle/APK build and physical-device visual/touch test were not available in this environment. GitHub Actions and on-device testing are still required before calling the update fully verified.
