# Dedicated Drag Native Engine

## Interaction contract

- The floating circle is visual-only (`FLAG_NOT_TOUCHABLE`). Native input detection owns the hit zone.
- The hit zone is a circle whose diameter is the current bubble size in physical display pixels.
- A physical finger that starts or moves into the circle is selected as the trigger.
- The selected physical contact is suppressed from the forwarded stream and replaced with exactly one synthetic MT-B contact. This avoids a stationary trigger contact plus a duplicate synthetic finger.
- The synthetic contact starts at the trigger coordinates and moves upward immediately on the next native movement tick. Strength controls speed (`100 + 17 * strength` display px/s).
- It continues until the trigger finger sends UP/CANCEL. At the top boundary it stays held in place; it does not wrap or restart.
- Other physical contacts are forwarded to the virtual touchscreen unchanged, including a second finger used to move the game camera.

## Process and input ownership

- `DragShizukuClient` starts `DragShellMain` with reflected `Shizuku.newProcess`.
- The initial Gate prewarms the RPC host, verifies the Reflection `InputDevice` probe, and loads the ABI-matched `libgamesuite_drag.so` without grabbing the screen.
- `DragShellMain` owns its own RPC session and calls `DragNative`; it does not load Sensitivity's native library.
- `gamesuite_drag` is built from `drag_engine.cpp`; Sensitivity is built separately from `sensitivity_engine.cpp`.
- Each native engine has exactly one `EVIOCGRAB` owner. Since evdev grab is exclusive, `OverlayService` hands ownership to Drag while Drag is ON and stops Drag before restoring Sensitivity when Drag turns OFF. Sensitivity settings remain saved, but its native processing is paused during Drag ownership.
- Engine handoff waits for the previous local native thread to exit. A new owner is not started while the previous process still reports a stopping state.

## Build and validation

The GitHub Actions workflow checks that both `libgamesuite_sensitivity.so` and `libgamesuite_drag.so` are packaged for `arm64-v8a`, `armeabi-v7a`, and `x86_64`.

Source validators:

- `python3 validate_drag_zone.py`
- `python3 validate_sensitivity_module.py`
- `python3 validate_shizuku_integration.py`

A passing source validator and host C++ syntax check do not replace the Android NDK/Gradle build or a real-device multitouch test.
