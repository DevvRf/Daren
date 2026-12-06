# Game Suite V2 — BuildFix + Thermal Filter Update

This is the merged source update based on the uploaded `GameSuite-V2-BuildFix-20261206.tar.gz`, with the Thermal Filter feature added. Use this archive instead of installing the older BuildFix archive separately. The separate Library Theme Package is not needed for this merged update.

## What is added

- **Advanced Tools → Thermal Filter** panel.
- **In-Game Floating Panel → Quick Tools → Thermal Filter** toggle.
- Shizuku-only permission path; no root fallback in Thermal Filter.
- Multi-stage gates: active Game Suite profile, exact foreground package confirmation, readable/valid pre-existing matrix, backup before write, read-back verification, rollback, and compare-before-restore on disable.
- If rollback cannot be confirmed, the original matrix backup is retained for a later recovery attempt.

## Honest capability note

This is a system-wide **false-colour display filter** based on pixel brightness: dark blue → violet → orange → yellow. It is not a thermal camera, does not detect players, cannot distinguish enemies from scenery, and cannot reveal players behind walls. It does not capture screenshots or inspect game memory. Results depend on each game's brightness and contrast, and MIUI must be tested on-device to confirm the OEM display pipeline applies the matrix visibly.

## Source scope of the Thermal Filter change

Only these three application source files differ from the uploaded BuildFix base:

- `app/src/main/java/com/gamespace/app/FloatingControlBubble.kt`
- `app/src/main/java/com/gamespace/app/OverlayService.kt`
- `app/src/main/java/com/gamespace/app/GameSessionManager.kt`
- `app/src/main/java/com/gamespace/app/ThermalFilterManager.kt` (new)

No Drag or Macro source file was edited by the Thermal Filter patch. No Manifest permission or Gradle dependency was added for this feature.

## Installation in Termux

1. Download `GameSuite-V2-BuildFix-ThermalFilter-20261206.tar.gz` into the phone's Download folder.
2. Back up the current project before extracting:

```bash
mkdir -p ~/Daren-backups
STAMP=$(date +%Y%m%d-%H%M%S)
tar -czf "$HOME/Daren-backups/before-buildfix-thermal-$STAMP.tar.gz" -C "$HOME" Daren
```

3. Overlay the merged source update into the existing project:

```bash
cd ~/Daren
tar -xzf /sdcard/Download/GameSuite-V2-BuildFix-ThermalFilter-20261206.tar.gz -C ~/Daren
```

4. Run source checks:

```bash
cd ~/Daren
python3 validate_build_fix.py
python3 validate_drag_v3.py
python3 validate_thermal_filter.py
git diff --check
git status --short
```

The Thermal Filter validator should report `26/26 checks passed`; the BuildFix and Drag V3 validators should also pass. If `python3` is not available, install it in Termux with `pkg install python`.

## Commit and push to GitHub

First inspect `git status --short`. Do not stage any unrelated or personal edits. When the changed source files are the intended update, stage the app source tree and review exactly what will be committed:

```bash
cd ~/Daren
git add -A app/src/main
git diff --cached --check
git diff --cached --stat
git diff --cached --name-only
```

Confirm the staged files are expected. Then commit and push:

```bash
git commit -m "Add protected Thermal Filter to Game Suite"
git push origin main
git status -sb
```

The push is complete only when Git reports that `main` was pushed successfully. Then open GitHub → Actions and confirm the latest APK workflow is green. A source validator is not a substitute for a full Gradle build.

## Device verification

1. Start Shizuku and grant Game Suite its Shizuku permission.
2. Launch a game through its Game Suite profile and open the in-game Floating Panel.
3. Open **Advanced Tools → Thermal Filter**, or turn it on through **Quick Tools**.
4. The feature should reject activation if Shizuku is unavailable, no Game Suite game profile is active, the foreground app does not exactly match that profile, the foreground dump is ambiguous, or the existing matrix is invalid/unreadable.
5. Verify the screen changes to false-colour. This visible effect must be confirmed on the Redmi 10 / MIUI build; a successful settings read-back alone does not guarantee MIUI renders it.
6. Turn the feature off and verify the previous display colours return.
7. Repeat with Shizuku stopped and with another app foreground; activation must be rejected.
8. Test Drag and Macro independently. Their source files were not part of this feature patch.

## Build status

This working environment does not contain the Android SDK/Gradle build environment and cannot run the project's full APK build or test it on the Redmi 10. Use GitHub Actions for the authoritative build result, then test the APK on-device.
