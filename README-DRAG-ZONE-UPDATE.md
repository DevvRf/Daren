# Game Suite V2 — Hold-to-Drag Engine Rebuild

This update replaces the previous Drag Zone coordinate multiplier with the requested **Hold-to-Drag** design. It keeps Macro and the rest of Game Suite source intact, while reusing Sensitivity's single native touchscreen owner.

## Behavior

### Edit Mode

Open **Advanced Tools → Drag → OPEN DARK SPACE EDITOR**. The editor temporarily hides every Floating Panel window. Move the circle directly onto the desired in-game control, then adjust:

- **Strength:** upward swipe speed, approximately 117–1,800 screen px/s for values 1–100.
- **Size:** trigger-zone diameter, 80–500 dp.
- **Opacity:** indicator visibility, 0–100%.

**SAVE CONFIG** applies the edits to the active game's profile. **CANCEL** discards draft changes. Both restore the Floating Panel's previous expanded/collapsed state. Drag ON/OFF is still controlled by the simple **Drag** Quick Toggle in Library/Floating Panel.

### Runtime

The circle is a visual-only overlay, like the Crosshair indicator. Its window is `FLAG_NOT_TOUCHABLE` with a 0.75 window alpha; physical touches are intended to pass through it. A finger that begins inside the circle triggers a separate virtual multitouch contact that moves upward while the original finger stays down. The original contact remains forwarded, so another physical finger can continue to control the game camera. The synthetic contact is released when the trigger finger is lifted or Drag is switched OFF.

Only one synthetic Drag contact is generated at a time. Its path is bounded by the touchscreen's coordinate range; once it reaches the top edge, it cannot move farther until the trigger is released and started again.

## Gate and Shizuku

The normal Game Suite Shizuku permission is requested at the initial Gate. Gate then prewarms the Macro, Sensitivity and Drag `newProcess` Reflection hosts and waits for all of them before Library is unlocked. There is not a separate Android permission named "NewProcess Reflection"; the Shizuku grant is the user-facing permission, and Reflection readiness is tested at Gate.

## Install from Termux

1. Download `GameSuite-Drag-Engine-Rebuild.tar.gz` from this chat into Android Downloads.
2. In Termux, extract and install the patch:

```bash
cd ~/storage/downloads
tar -xzf GameSuite-Drag-Engine-Rebuild.tar.gz
cd GameSuite-Drag-Engine-Rebuild
bash install_drag_engine_rebuild.sh "$HOME/Daren"
```

The installer checks that the target is the `com.gamespace.app` project, creates a timestamped backup beside `~/Daren`, applies only the listed Drag/Gate/validator files, and runs source checks. If the checks fail, it attempts to restore the pre-install files from that backup.

## Verify, commit and push

```bash
cd ~/Daren
python3 validate_drag_zone.py
python3 validate_sensitivity_module.py
python3 validate_shizuku_integration.py
git diff --check
git status --short
git diff --stat
```

Review the changed file list. Stage only the intended update files (not backup folders or unrelated edits):

```bash
git add app/src/main/cpp/sensitivity_engine.cpp \
  app/src/main/java/com/gamespace/app/DragSettings.kt \
  app/src/main/java/com/gamespace/app/DragEditOverlay.kt \
  app/src/main/java/com/gamespace/app/DragZoneOverlay.kt \
  app/src/main/java/com/gamespace/app/FloatingControlBubble.kt \
  app/src/main/java/com/gamespace/app/OverlayService.kt \
  app/src/main/java/com/gamespace/app/PermissionGateActivity.kt \
  app/src/main/java/com/gamespace/app/ShizukuManager.kt \
  app/src/main/res/layout/activity_permission_gate.xml \
  validate_drag_zone.py validate_sensitivity_module.py \
  DRAG_ZONE_IMPLEMENTATION_NOTES.md README-DRAG-ZONE-UPDATE.md README.md

git diff --cached --check
git diff --cached --stat
git commit -m "Rebuild Hold-to-Drag engine and editor"
git push origin main
```

After pushing, open GitHub **Actions → Build debug APK** and wait for that commit's workflow to finish. Install the APK artifact from the successful run.

## Honest test status

The following have passed in the source-edit environment: Drag validator (56 checks), Sensitivity/shared-engine validator (57 checks), Shizuku integration validator, C++17 host syntax check with warnings enabled, and Gate XML parsing. A full Android Gradle build was not available here because the supplied project has no Gradle wrapper and this environment has no Android SDK/Gradle. Runtime behavior on Redmi 10 Android 13 and in Free Fire has not yet been verified; the GitHub Actions build and actual-device tests are still required.

Virtual multi-touch behavior depends on the device kernel/InputReader and game. It can be detected or rejected by anti-cheat/terms. The engine checks for an available extra multitouch slot and fails before grabbing the physical screen if it cannot create the virtual device, but this cannot replace a real-device test.
