# Game Suite V2 — Hold-to-Drag engine rebuild

Date: 2026-12-07

## Intended behavior

The former Drag Zone movement multiplier has been retired. Drag is now a **hold-to-drag engine** with two distinct UI states:

- **Edit Mode:** a dark space / sci-fi full-screen editor appears over the game. The Floating Panel windows are temporarily removed. The user drags the circular zone marker directly to the desired in-game control and adjusts Strength, Size, and Opacity. SAVE applies the draft to the active game profile; CANCEL discards it. Either action restores the previous expanded/collapsed Floating Panel state.
- **Runtime:** the circle is only a visual indicator. Its window uses `FLAG_NOT_TOUCHABLE` and `FLAG_NOT_FOCUSABLE`, with window alpha capped at 0.75 for Android untrusted-touch pass-through; it does not receive the user's touch. The Library Quick Toggle remains a plain Drag ON/OFF switch.

A physical finger-down beginning inside the configured circle is the trigger. The native engine forwards the original finger as the original contact and creates one additional, independent multitouch contact in a spare virtual touchscreen slot. That synthetic contact moves vertically upward while the trigger finger remains held. Strength maps to an approximate screen-space speed of `100 + 17 * strength` pixels/second (117–1,800 px/s). The synthetic contact is released when the trigger finger is lifted, Drag is disabled, or the native engine stops. Original contacts, including a second finger used to move the camera, continue through the same virtual device.

The synthetic pointer can travel only within the touchscreen's reported coordinate bounds. After it reaches the top edge it cannot continue farther until the triggering touch is released and started again. There is only one synthetic Drag contact at a time; all original physical contacts are forwarded.

## Profile model

Drag settings are isolated per game profile:

- Enabled (runtime Quick Toggle)
- Strength: 1–100 (default 3)
- Size: 80–500 dp (default 120 dp)
- Opacity: 0–100% (default 40%; visual only)
- Center X/Y: normalized 0.02–0.98 (default 0.50/0.50)

The old `gamesuite_drag` and `gamesuite_drag_mapping_v1` preference stores are cleared once and are not migrated. Trigger/Target mapping, Stable Aim, and Fire/Focus Zone are not part of this engine.

## Gate and Shizuku process lifecycle

The initial Gate requests the normal Game Suite Shizuku app permission. Once granted, `ShizukuManager` prewarms three persistent RPC hosts in sequence—Macro, Sensitivity, then Drag—and waits for all three `ping` responses before declaring runtime READY or entering Library. Each client invokes Shizuku's `newProcess` by Reflection. The Drag host additionally probes `InputDevice` enumeration through Reflection and validates shell UID 2000.

There is no separate Android permission named "NewProcess Reflection". The user-facing grant is the Shizuku permission at the initial Gate; Reflection setup is verified during Gate prewarm. Drag feature screens do not ask for Shizuku permission again.

`DragShellMain` atomically writes the per-profile runtime file to `/data/local/tmp/com.gamespace.app/drag.json`.

## Shared native touch owner

Sensitivity's native pipeline remains the sole process that grabs the physical touchscreen with `EVIOCGRAB`. It forwards the original events through a virtual `uinput` touchscreen and injects the independent Drag contact into one additional multitouch slot on that same virtual device. Drag does not open or grab a second physical touchscreen process.

Before grabbing the physical device, the native engine verifies that it can create a virtual touchscreen with a spare multitouch slot. If this cannot be configured, it fails before taking over the real touchscreen. The event loop uses a fixed packet buffer, accumulates initial X/Y coordinates even if a digitizer sends them across separate SYN frames, and releases a live synthetic contact before ungrabbing/destroying the virtual device.

Sensitivity and Drag can run together or separately. Drag-only mode keeps the same native owner alive while Sensitivity scaling remains disabled. The runtime config is watched with inotify and has a 500 ms polling fallback.

## Important device/game limitations

- The native implementation is a virtual multitouch injector and may be rejected or handled differently by some OEM kernels, InputReader configurations, and games.
- Some games may treat the additional pointer differently from the fire-button pointer. The intended two-contact behavior must be tested in the target game.
- Virtual input can be detected or disallowed by a game's anti-cheat/terms. Do not assume compatibility or use where it is prohibited.
- The code has not been run on the target Redmi 10 Android 13 device as part of this source-edit session. Passing source checks is not proof of runtime compatibility.

## Validation performed in the source-edit environment

- `validate_drag_zone.py`: 56/56 source-level checks passed.
- `validate_sensitivity_module.py`: 57/57 source-level checks passed.
- `validate_shizuku_integration.py`: passed.
- `clang++ -std=c++17 -Wall -Wextra -Wpedantic -fsyntax-only ... sensitivity_engine.cpp`: passed.
- `activity_permission_gate.xml`: well-formed XML.

A full Android Gradle build was not available here: the supplied project has no `gradlew` script and this environment has no installed Gradle/Android SDK. GitHub Actions build and Redmi 10 runtime tests remain required.
