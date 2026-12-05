# Game Suite V2 — Drag V2 isolation and input reliability fix

## What changed

- Drag now owns a persistent Shizuku `newProcess` connection and starts `com.gamespace.app.DragShellMain` through `/system/bin/app_process`.
- Macro retains its own `MacroShizukuClient` / `MacroShellMain` process; the Macro engine no longer constructs or dispatches to the Drag engine.
- Drag activation starts and validates its dedicated shell process, warms its `InputManager` injector, and caches the discovered touchscreen node.
- A physical hold reuses that cached touchscreen node rather than running the full `getevent -lp` discovery scan for every press. If the node becomes stale, the engine refreshes it once.
- Drag injects full single-finger `MotionEvent` metadata (`PointerProperties`, `PointerCoords`, finger tool type and pressure), matching the known-good Macro injection format.
- Release sends `ACTION_UP`; if rejected, it attempts `ACTION_CANCEL` recovery. The session is not discarded when both releases fail, allowing later stop requests to retry. A failed release is no longer overwritten as `STOPPED` by the physical touch monitor.
- The Advanced Tools speed percentage and duration curve are unchanged.

## Files changed

- Added `DragShizukuClient.kt`
- Added `DragShellMain.kt`
- Renamed `MacroDragEngine.kt` to `DragShellEngine.kt` and hardened the event/release lifecycle
- Updated `TouchscreenInputMonitor.kt`
- Updated `OverlayService.kt`
- Updated `MacroShizukuClient.kt` and `MacroShellEngine.kt` to keep Macro separate
- Added `validate_drag_isolation.py`

## Validation

- `validate_drag_isolation.py`: source-level regression checks.
- Drag core Kotlin sources were compiled with lightweight Android/Shizuku/JSON stubs to verify Kotlin syntax and API call shapes.
- A full Android Gradle build and device-side injection test were not possible in this environment because the supplied project has no `gradlew`/wrapper JAR and no Android SDK/Gradle installation.
- The Redmi 10 test is still required to confirm OEM-specific `InputManager` and `getevent` behavior.
