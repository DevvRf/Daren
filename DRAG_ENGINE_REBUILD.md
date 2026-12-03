# Daren Universal Drag Engine — Rebuild notes

## Runtime contract

- One Drag Bubble is used in every foreground application; there are no per-game or per-app implementations.
- Quick Toggle controls both the enabled state and Bubble visibility.
- Advanced Tools > Drag opens edit mode. The Bubble can be moved and its size, speed, and opacity can be adjusted.
- Save persists the settings. When Drag is ON and Shizuku is ready, the same Bubble stays visible and locked. Quick Toggle OFF hides it.
- Bubble accent color reads `gamesuite_floating_panel/theme_accent`, the same preference written by Theme Studio. A preference listener updates the Bubble immediately when the theme changes.
- A physical DOWN inside the Bubble starts a shell-side touch monitor. The overlay becomes non-touchable without removing/re-adding its window. Shizuku UserService injects touchscreen MotionEvents into the foreground hit-tested window. Physical release/out-of-zone ends the session and sends ACTION_UP.
- No Accessibility Service is used.

## Input implementation

The UserService uses the Shizuku shell process and Android's input service (`IInputManager.injectInputEvent`). Android documents this API as requiring `INJECT_EVENTS`. Shizuku being connected is necessary but does not prove every OEM build exposes readable evdev nodes or permits injection. The code checks shell/root UID, probes `getevent`, and reports device/permission failures instead of silently pretending that Drag is active.

The engine repeats bounded upward swipes while the physical finger remains held. This gives scroll feeds a sequence of swipe gestures and games a repeated directional input. App behavior differs: some apps react while the finger moves, others only commit scrolling on release, and some games may apply their own touch rules. It is universal by coordinate target, not a guarantee that every app will interpret a gesture identically.

## Validation to run on-device

1. Start Shizuku, grant Game Suite permission, open Floating Panel, switch Drag ON.
2. Confirm Bubble stays visible after enabling and after leaving Advanced Tools.
3. Open Drag settings, change speed/size/opacity, move Bubble, Save; confirm it remains at the saved position.
4. Change Theme Studio accent; confirm Bubble recolors immediately without toggling Drag.
5. In a normal scroll app, hold Bubble: repeated upward swipes should occur. Release: motion must stop promptly.
6. Repeat in a game control area and verify directional input. Do not assume every game uses the same gesture semantics.
7. Toggle OFF; confirm Bubble disappears and active input is released. Toggle ON again.
8. Revoke Shizuku permission / stop Shizuku; confirm Drag refuses activation or stops safely.
9. Rotate display and repeat the position/edit test.

## Build status

This archive has no Gradle wrapper JAR, no installed Gradle executable, and no Android SDK in the current editing environment. Source-level checks can be performed here, but a real `assembleDebug` and touchscreen test must run in the user's Android/Termux or the repository's GitHub Actions build environment. No successful APK build or physical-device test is claimed by this patch.
