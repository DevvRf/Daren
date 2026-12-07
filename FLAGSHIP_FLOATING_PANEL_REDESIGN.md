# Game Suite V2 — Floating Panel Flagship Update

## Interface layout

- Floating Panel now uses a compact telemetry bridge at the top of the display.
- Advanced Tools and Quick Switches are placed in two balanced decks near the bottom, leaving more of the central game area unobstructed.
- Deck width is responsive and centered; panel height adapts between portrait and landscape.
- Existing Advanced Tools destinations, Quick Switches, shortcuts, session tools, volume control, and brightness control are retained.
- The original movable edge handle and normal overlay repositioning gestures remain ordinary panel navigation behavior.

## Live telemetry

- The header shows a Thermal Monitor card using the best available CPU or battery temperature reading.
- If the device does not expose a readable temperature sensor, the value is `n/a`; it is never fabricated.
- A Local Time card reads the device's local clock.
- The thermometer emblem uses a subtle pulse animation; the clock emblem uses a slow rotation animation.
- Animation callbacks are cancelled when the Floating Panel is collapsed or removed.

## Runtime and build cleanup

- The retired standalone touch-zone feature, UI destinations, profile settings, service callbacks, Shizuku host/client, JNI bridge, native implementation, and native build target are absent from the active source.
- Shizuku Gate prewarms only the retained Macro and Sensitivity hosts.
- CMake and GitHub Actions package only `libgamesuite_sensitivity.so`.
- GitHub Actions runs the new Floating Panel regression suite plus the existing Sensitivity, Shizuku, and flagship regression checks.

## Source validation performed

- Floating Panel regression: 20/20 checks passed.
- Sensitivity regression: 55/55 checks passed.
- Shizuku integration regression: 11/11 checks passed.
- Flagship integration and resource regression: 64/64 checks passed.
- Android XML parsing and the build-fix validator passed as part of the flagship regression.

A full Gradle/APK build and on-device visual/touch test were not run in this environment because the Android SDK/Gradle toolchain is not installed here. GitHub Actions must provide the final Android build result; the redesigned layout should then be checked on the target phone in portrait and landscape.
