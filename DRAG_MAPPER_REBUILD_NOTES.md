# Game Suite — Drag Mapper Rebuild (v1)

This rebuild removes the previous single-bubble fixed upward-swipe implementation and replaces it with a Trigger → Target touch mapper. It also removes the legacy Drag source copies from the `.backup_before_universal_drag_20261203_234843` snapshot so the old Drag classes are no longer present anywhere in the project tree.

## User-facing behavior
- Quick Toggles keeps a simple Drag ON/OFF switch.
- Advanced Tools opens Drag Studio.
- Drag Studio can add up to 6 mapping profiles, toggle each mapping, set Trigger radius, set movement sensitivity, and select the Trigger or Target marker for repositioning.
- Runtime mode displays only enabled Trigger circles. Holding a Trigger creates one synthetic touchscreen pointer at its configured Target. Moving the physical finger moves that virtual pointer by the same delta scaled by the mapping sensitivity. Releasing the Trigger releases the virtual pointer.
- Floating Panel windows are hidden while Drag Studio is open and restored when it closes.

## Runtime constraints
- Uses Shizuku `newProcess` with ADB-shell UID 2000 and Android `InputManager.injectInputEvent` reflection. There is no root/libsu code path.
- This v1 runtime intentionally supports one active injected pointer at a time. Mapping profiles can be configured independently, but simultaneous multi-pointer input is not implemented yet.
- Actual injection support depends on Android firmware/OEM behavior. The app performs a runtime support check before enabling Drag.
- Zayon's full native behavior is not claimed as reproduced; the reverse-engineered native `.so` implementation was not available for exact parity testing.

## Data reset
- Old `gamesuite_drag` preferences are cleared on first load of the new mapper config.
- New settings are stored in `gamesuite_drag_mapping_v1`.

## Test flow
1. Start Shizuku in ADB mode and grant Game Suite permission.
2. Grant Game Suite display-over-other-apps permission.
3. Open Floating Panel → Advanced Tools → Drag Studio.
4. Select EDIT TRIGGER and drag the blue IN marker to a convenient touch location.
5. Select EDIT TARGET and drag the yellow OUT marker to the game control to be dragged.
6. Save & Exit, then turn Drag ON in Quick Toggles.
7. In a game, hold the blue Trigger and move it. The injected touch should begin at OUT, follow the movement, and release when Trigger is released.

Test first in a harmless training/tutorial screen. If the runtime reports injection unsupported, do not assume the feature is active.
