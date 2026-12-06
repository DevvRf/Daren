# Game Suite V2 — Drag V4 Multi-touch / Hold Reliability Fix

Date: 2026-12-06  
Scope: Drag touch routing, trigger-finger release tracking, and held-contact reliability. Macro engine/client are not modified.

## User-reported symptoms addressed

- Holding the Drag bubble prevented other game touch areas from responding reliably.
- Releasing the bubble finger could leave the synthetic Drag pointer down while another game finger was still touching the display.
- Drag could stop responding after a short hold even though the physical trigger finger was still down.
- Bubble activation appeared intermittent, including an every-other-attempt pattern and release latency.

## Root causes addressed in source

1. `DragBubbleOverlay` did not set `FLAG_NOT_TOUCH_MODAL` or `FLAG_SPLIT_TOUCH`. The overlay therefore did not explicitly permit independent pointers outside its bounds to be routed to the game while the bubble handled the initiating contact.
2. On multitouch devices, `PhysicalTouchTracker` treated device-wide `BTN_TOUCH` as authoritative. That bit represents whether the touchscreen has any contact, not whether the specific finger that started Drag has lifted. A different game finger could therefore keep the Drag session alive after the bubble finger was released.
3. The MOVE loop used `WAIT_FOR_RESULT` while holding the event lock. A slow dispatch could delay the physical-release path from sending UP/CANCEL.
4. After the swipe reached its endpoint, the worker stopped sending MOVE events and only slept while keeping the pointer down. Some game input loops can treat a long stationary contact as stale. The worker now sends periodic keepalive MOVE packets until the original physical contact is released.

## Changes

- Add `FLAG_NOT_TOUCH_MODAL` and `FLAG_SPLIT_TOUCH` to the Drag bubble window's base flags so other fingers outside the bubble can reach the game independently.
- On multitouch devices with `ABS_MT_TRACKING_ID`, monitor slot 0 as the first contact that initiated the bubble gesture. Ignore secondary-slot release events. Use `BTN_TOUCH` only as a fallback if the selected-slot release event is omitted. Legacy devices without tracking IDs continue to use `BTN_TOUCH`. This mapping assumes the bubble touch is the first active screen contact; pressing another game control before the bubble is not yet guaranteed to map correctly.
- Use asynchronous injection for MOVE packets so the event lock is not held waiting for each game dispatch. DOWN and UP/CANCEL retain the confirmed release path.
- After reaching the configured endpoint, send an asynchronous MOVE keepalive every 48 ms while the trigger finger remains down. The session no longer ends due only to reaching the endpoint.
- Keep existing Shizuku process isolation, pointer-release retry, and session polling behavior.

## Files changed

Runtime source:
- `app/src/main/java/com/gamespace/app/DragBubbleOverlay.kt`
- `app/src/main/java/com/gamespace/app/TouchscreenInputMonitor.kt`
- `app/src/main/java/com/gamespace/app/DragShellEngine.kt`

Validation:
- Updated `validate_drag_v3.py`
- Added `validate_drag_multitouch_fix.py`

No Macro source, manifest, Gradle dependency, Drag speed curve, or unrelated feature was changed.

## Validation performed in this environment

- Updated Drag V3 regression validator: **26/26 passed**.
- New Drag multitouch/hold source validator: **10/10 passed**.
- `PhysicalTouchTracker` Kotlin smoke test: **7/7 assertions passed**. It verifies that releasing a secondary slot does not stop Drag, releasing slot 0 does stop Drag even while another finger remains down, and the legacy `BTN_TOUCH` fallback still works.
- `DragShellEngine.kt` and `TouchscreenInputMonitor.kt` compiled with lightweight Android/JSON stubs using `kotlinc`. This checks Kotlin syntax/API shape only, not Android runtime behavior.

## Device verification still required

- No complete Android Gradle build or Redmi 10 runtime test was available in this environment.
- Slot 0 is assumed to be the first active contact on the Android multitouch protocol-B touchscreen. Confirm this on the Redmi 10. Devices without per-slot tracking use the global `BTN_TOUCH` fallback and cannot isolate two fingers as precisely.
- The keepalive preserves a held contact at the swipe endpoint; it does not create unlimited movement beyond the physical screen edge. It should prevent a stale held pointer, but game-specific scroll behavior still needs device testing.
- Check game touch behavior with the Drag finger held and a second finger operating movement/camera, then release only the Drag finger while the second finger remains down.
