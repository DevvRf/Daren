# Game Suite V2 Flagship Update — December 6, 2026

## Follow-up — Drag Mapper rebuild (December 6, 2026)

- The old single-bubble fixed upward-swipe Drag implementation was removed from active app source.
- Drag now uses independently positioned Trigger → Target mappings (up to six profiles), with a Trigger radius and movement sensitivity per mapping.
- Quick Toggles retains the simple Drag ON/OFF switch; Advanced Tools opens Drag Studio.
- Drag Studio temporarily hides Floating Panel windows and restores them after exit.
- Runtime uses Shizuku ADB-shell UID 2000 and `InputManager.injectInputEvent`; no root/libsu or AccessibilityService code path is used.
- v1 allows one active virtual pointer at a time. Real-device build/injection tests are still required, and exact Zayon native parity is not claimed.

## Included

- Overlay auto-recovery while an auto-applied game profile is active. It detects both a stopped OverlayService and detached Floating Panel windows while the service remains alive. It respects manual panel dismissal and temporary Macro/Drag editor hiding, checks overlay permission, uses bounded exponential retry, and avoids duplicate services/windows.
- Ambient Space visual atmosphere layer, random multi-event scheduler (up to three events at once), per-event local SFX mixing with independent volume levels and smooth fade-in/fade-out, and the existing ten-track shuffled calming ambient playlist.
- Library redesign: removed the Game Lab item from the left navigation and removed the top-right permissions/settings control; kept Game Lab only at the top-right. Game cards use a horizontal snap-to-center selector; a card can open only when centered and the carousel is idle.
- Premium Add Game hangar screen for selecting installed launchable apps, search/filter, duplicate prevention, and adding a game profile.
- Shared subtle press feedback and consistent enter/exit transitions across Game Suite activities.

## Preservation boundaries

- Ambient additions are scoped to Ambient Space; `SpaceshipBackgroundView.kt` remains unchanged.
- The original flagship installer described the source state at the time it was applied. Its protected-file hashes are historical and are not expected to match after later feature rebuilds.
- The follow-up Drag Mapper rebuild replaces the old Drag implementation and updates `OverlayService.kt` and `FloatingControlBubble.kt`; Macro remains a separate subsystem.

## Installation

Run `install_gamesuite_flagship_update.sh` from the extracted archive in Termux. The installer backs up every touched file, applies targeted patches, runs `validate_gamesuite_flagship_update.py`, verifies protected file hashes and the Shizuku provider declaration, and rolls back all touched files if any check fails.

## Verification limits

Static validation, isolated Kotlin compilation, deterministic scheduler simulation, recovery-policy harness, and installer/rollback tests are performed in the build environment. A full Android Gradle build and real Redmi 10 device test remain required because a complete Gradle wrapper/Android SDK and target device are not available here.
