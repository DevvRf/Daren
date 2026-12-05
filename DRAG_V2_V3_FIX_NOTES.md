# Game Suite — Drag V2 Release/Recovery Fix (V3)

Date: 2026-12-05  
Scope: follow-up to Drag V2 Isolation Fix and Drag V2 Reliability Fix.

## Root-cause findings from the supplied source

1. `OverlayService.stopContinuousDrag()` previously cleared `activeDragSessionId`, removed the state poller, and set `dragInputBusy=false` **before** the Shizuku `stopDrag()` call had returned. A `RELEASING:` reply was therefore treated like the end of the UI session. The bubble could be touched again while the shell still held the previous synthetic pointer.
2. `DragShellEngine.scheduleReleaseRetry()` had only five attempts (45/90/180/320/500 ms). After they failed it wrote terminal `ERROR: release retries exhausted` but left `activeDrag.pointerDown=true`. The next prepare/start saw that retained session and returned `prior Drag pointer is still releasing`. This is the direct source path for the toast in the new screenshot.
3. The Drag injector sent `ACTION_MOVE` in `MODE_ASYNC`, while the known-working Macro injector sends all events with `WAIT_FOR_RESULT` and prefers the two-argument `InputManager.injectInputEvent` overload. That mismatch could create different dispatch timing between MOVE and UP. It was a plausible contributor, not by itself proven to be the device's only cause.
4. On devices exposing `BTN_TOUCH`, the prior tracker could still allow an idle multitouch slot's `TRACKING_ID=-1` to be interpreted as the release. V3 now treats device-wide `BTN_TOUCH UP` as authoritative on those devices and uses tracking IDs only when the device does not advertise `BTN_TOUCH`.
5. The 2–3 second stop was **not** a fixed Drag duration in `runDragStream()`: speed determines time to reach the endpoint, and the pointer should remain down until the physical contact is released. Early stop therefore points to a monitor/event/release lifecycle path, not the configured speed duration alone.

## V3 changes

- Make MOVE, DOWN, UP, and CANCEL use `WAIT_FOR_RESULT`, matching the working Macro event-dispatch strategy; prefer the same two-argument overload first and use the timeout overload only as fallback.
- Keep release recovery running with bounded backoff up to 2 seconds between attempts while `pointerDown` remains true. A failed release is never converted into a terminal state while the pointer is still down.
- Retain the engine's active session until the pointer is confirmed released.
- Map a new UI session to an old session that is still releasing, so polling/stop commands continue to address the real old pointer instead of showing a false terminal error.
- Do not clear the service's active session ID, `dragInputBusy`, or bubble pass-through state before the shell confirms `STOPPED`/`OK`.
- Distinguish Shizuku RPC/transport errors (`RPC_ERROR`) from a terminal engine error.
- Keep full diagnostics in Logcat under `GameSuiteDrag`, while displaying short Toast text so Android does not truncate long internal errors.
- Use global `BTN_TOUCH` as the release signal when available.
- Localize `Graphic preset` to `Preset warna layar`, use Indonesian names for Off/Warm/Grayscale, and put each `?` helper next to its corresponding switch/button/title in horizontal rows.
- Do not change Macro engine/client files or Advanced Tools speed curve.

## ZAYON public feature research

Checked the ZAYON official feature page, activation guide, and Google Play listing on 2026-12-05:

- Game Space/library with per-game refresh rate, color, resolution and FPS limit; official Play listing says settings restore when leaving a game.
- Floating in-game button with monitor, heat alerts, notification blocking, ping check, crosshair and screenshots.
- Game Lab touch tests for dead zones, ghost touches, multitouch, sampling rate and accuracy; saved/importable per-game touch profiles.
- Light Texture styles (including Retro/Blocky/Extreme on supported devices) and Game Sound/equalizer.
- Additional tools listed on the official feature page: Drag Helper bubble for swipes, Battery Saver, Break Time, Timer and Show Touches.
- Activation guide lists Root, Shizuku and ADB/Wireless Debugging and says Shizuku can be shared as one service.
- Google Play listing shows an update on 10 Nov 2026 and describes smoother touch, lighter overlay and stability improvements.

Public sources do **not** document ZAYON's internal Drag code, InputManager overload, process model, or touch-release algorithm. This patch does not copy or claim to reproduce its private implementation; it uses Game Suite's existing Macro path as the local reference because that path is already known to work on the user's device.

Official references:
- https://zayon.site/index.html
- https://zayon.site/aktivasi.html
- https://play.google.com/store/apps/details?hl=id&id=com.zayon.optimize

## Validation performed in this environment

- Static regression validator: **23/23 passed**.
- Physical touchscreen tracker smoke test: **8/8 passed** (BTN_TOUCH and multitouch-slot cases).
- Drag engine Kotlin compilation with Android/Shizuku/JSON test stubs: passed.
- Drag release-recovery smoke test: passed. Test deliberately rejected 12 UP/CANCEL injections, confirmed a new session waited instead of receiving a terminal error, then confirmed a fresh Drag session started after release succeeded.
- Drag Shizuku client Kotlin compilation with API stubs: passed.
- Modified Android XML parsed successfully.
- OverlayService parser pass: no Kotlin parser diagnostics; full Android type compilation was not possible in this environment.

## Important runtime limitation

This is not a claim of complete device certification. No Redmi 10 device, Android SDK, complete Gradle wrapper JAR, or full Gradle build environment was available here. Final runtime validation must still be done on the Redmi 10 after GitHub Actions produces the APK. If Android continues rejecting release, `InputManager.injectInputEvent()` can return `false` for timeout/failure; the Boolean alone does not identify the exact OEM/InputDispatcher cause. Device-side Logcat is needed to prove that last layer.

AOSP InputManagerService source distinguishes permission denial (throws `SecurityException`) from timeout/failure (returns `false`):
https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/services/core/java/com/android/server/input/InputManagerService.java
