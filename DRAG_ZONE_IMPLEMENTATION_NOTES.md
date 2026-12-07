# Game Suite V2 — Drag Zone implementation notes

Date: 2026-12-07

## Product boundary

This is a new Drag Zone feature, not a revival of the old Trigger → Target mapper.

Drag settings are stored per game profile and contain only. On first access, the old `gamesuite_drag` and `gamesuite_drag_mapping_v1` SharedPreferences stores are cleared once; old Trigger/Target coordinates are not imported:
- Enabled
- Strength (1–100; default 3)
- Size (80–500 dp; default 120 dp)
- Opacity (0–100%; default 40%)
- Position X/Y (normalized 0.02–0.98; default 0.50/0.50)

Stable Aim is a separate feature. Its Delay setting is not part of Drag. Fire/Focus Zone is also excluded. Drag has no Trigger, Target, button mapping, or synthetic tap settings.

## Shizuku process lifecycle

`ShizukuManager.publishStatus(READY)` prewarms three persistent RPC hosts in sequence before the Gate publishes READY:
1. Macro
2. Sensitivity
3. Drag

`DragShizukuClient` invokes Shizuku `newProcess` through Reflection and launches `DragShellMain` from the installed Game Suite APK. Its Reflection probe uses Android's public `InputDevice` enumeration APIs and verifies the shell process can inspect touchscreen sources. The process remains available for profile changes and in-game toggles; it does not wait until the user first presses Drag.

`DragShellMain` validates shell UID 2000 and atomically writes the Drag profile to `/data/local/tmp/com.gamespace.app/drag.json`.

## Shared physical touch owner

Sensitivity's native pipeline already owns the physical touchscreen through `EVIOCGRAB` and forwards events through a virtual uinput device. A second Drag process must not independently grab the same physical touchscreen. Therefore:

- The third Drag RPC process owns Drag lifecycle/configuration and Reflection probing.
- The existing Sensitivity app_process remains the single native physical-touch owner.
- The native C++ engine reads the separate `drag.json` sibling config through its existing directory inotify reload path.
- Drag-only operation starts the shared touch owner with Sensitivity scaling disabled. Sensitivity and Drag can also be enabled together without competing for the physical device.

## Drag Zone behavior implemented by Game Suite

A touch contact is checked when its initial down position is received. If that starting position is inside the configured circle, that contact's subsequent X/Y movement deltas are scaled by `1 + strength / 100` until the contact ends. Contacts that start outside the circle are passed through unchanged. Drag ON/OFF is read live so disabling Drag takes effect for already-held contacts; a new zone position/size applies to new contacts.

The on-screen circle is a non-touchable visual indicator; it does not intercept or synthesize touches. The app uses the same native input forwarding pipeline for touch delivery.

## Reverse-engineering boundary

The supplied Zayon decompilation exposes the Drag profile model and editor options. It also references a proprietary native touch library whose native implementation/source is not included in the supplied material. Consequently, Game Suite implements its own documented zone-based movement multiplier and does not claim binary/native algorithm parity with Zayon.

## Validation and remaining work

- C++17 syntax-only compilation of `sensitivity_engine.cpp`: passed after adding the Drag-only output branch.
- Static source validation: see `validate_drag_zone.py`.
- Full Android Gradle build: not run in this environment; the uploaded source ZIP has no Gradle wrapper script and no Android SDK is installed here.
- Redmi 10 Android 13 runtime validation: pending. Check Drag-only mode, Drag + Sensitivity together, contacts beginning inside/outside the zone, multiple simultaneous fingers, screen rotation, and disabling Drag while a contact is held.
