# Game Suite V2 — Drag hold and release reliability fix

## Findings from the V1 source

1. `DragBubbleOverlay.handleTouch(ACTION_MOVE)` stopped the gesture as soon as the finger drifted outside the bubble circle. That conflicts with the required behavior: a press starts Drag, and the gesture remains active until the physical finger is lifted.
2. `DragShellEngine.monitorPhysicalTouch()` selected the first `ABS_MT_SLOT` it saw, even if that slot had no active contact. A subsequent `TRACKING_ID=-1` on an idle slot could be mistaken for release of the user's finger.
3. The shell monitor also stopped the session when coordinates moved outside the bubble. That was another early-stop condition unrelated to physical release.
4. On an early stop, the engine immediately tried `ACTION_UP` and `ACTION_CANCEL`. If both were rejected, the client saw a release error; the previous UI poll treated it as terminal immediately, while the shell still retained `pointerDown`. A subsequent start then had to wait for retries or was rejected while the old pointer remained uncertain. This appeared as a cooldown.
5. The old injector returned only a generic rejection string, preferred reflection overload order (which is unspecified), and did not recycle each `MotionEvent` after injection.

## Changes in this patch

- Keep the initial DOWN-inside-bubble requirement, but ignore finger drift after the press. Drag stops on real physical release, not because a finger slides slightly outside the bubble.
- Stop selecting multitouch slots merely because `ABS_MT_SLOT` appeared. Select a slot only after active tracking-ID or coordinate evidence; only a release for that selected slot can end the gesture. `BTN_TOUCH_UP` remains a device-level release signal where supported.
- Remove coordinate-outside-bubble as a stop condition from the shell monitor.
- Model rejected release as `RELEASING:` while bounded retry attempts run. The app keeps polling this state and does not mark the session complete until pointer release succeeds or retries are exhausted.
- Do not allow a new synthetic DOWN to overlap a still-down pointer.
- Prefer the timeout-bearing `injectInputEvent` overload, include the action/mode/timeout when the API returns `false`, and recycle every created `MotionEvent`.
- Preserve the Advanced Tools Drag Speed curve and the separate Drag/Macro Shizuku process architecture.

## Important interpretation of `ACTION_UP failed`

The `InputManager.injectInputEvent(...)` API exposes acceptance as a Boolean (or a thrown exception). It does not provide a detailed internal InputDispatcher rejection reason when it simply returns `false`. This patch reports the exact action, mode, timeout, and exception text available to the caller. A device-side Logcat trace is still needed to distinguish an OEM/input-dispatcher rejection from a stale or invalid pointer stream if the problem persists.

## Validation performed

- Static reliability validator: 19/19 checks passed.
- Drag core Kotlin sources compiled against lightweight Android/Shizuku/JSON stubs.
- Physical-touch tracker smoke test: 6 assertions passed (idle slot ignored, active slot selected, unrelated slot release ignored, movement ignored, selected slot release detected, BTN_TOUCH_UP detected).
- Installer backup/copy test on a disposable project copy.
- Not tested on Redmi 10 hardware; actual InputManager injection and raw `getevent` behavior remain device-side verification steps.
