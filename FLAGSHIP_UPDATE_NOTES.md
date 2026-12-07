# Game Suite V2 Flagship Update — December 6, 2026

> Historical notes for the Game Suite V2 flagship snapshot. The active runtime keeps the Macro and Sensitivity systems isolated and prewarms only the hosts required by those features.

## Included

- Overlay auto-recovery while an auto-applied game profile is active. It detects both a stopped OverlayService and detached Floating Panel windows while the service remains alive. It respects manual panel dismissal and temporary Macro editor hiding, checks overlay permission, uses bounded exponential retry, and avoids duplicate services/windows.
- Ambient Space visual atmosphere layer, random multi-event scheduler (up to three events at once), per-event local SFX mixing with independent volume levels and smooth fade-in/fade-out, and the existing ten-track shuffled calming ambient playlist.
- Library redesign: removed the Game Lab item from the left navigation and removed the top-right permissions/settings control; kept Game Lab only at the top-right. Game cards use a horizontal snap-to-center selector; a card can open only when centered and the carousel is idle.
- Premium Add Game hangar screen for selecting installed launchable apps, search/filter, duplicate prevention, and adding a game profile.
- Shared subtle press feedback and consistent enter/exit transitions across Game Suite activities.

## Preservation boundaries

- Ambient additions are scoped to Ambient Space; `SpaceshipBackgroundView.kt` remains unchanged.
- The original flagship installer described the source state at the time it was applied. Its protected-file hashes are historical and are not expected to match after later feature rebuilds.

## Installation

Run `install_gamesuite_flagship_update.sh` from the extracted archive in Termux. The installer backs up every touched file, applies targeted patches, runs `validate_gamesuite_flagship_update.py`, verifies protected file hashes and the Shizuku provider declaration, and rolls back all touched files if any check fails.

## Verification limits

Static validation, isolated Kotlin compilation, deterministic scheduler simulation, recovery-policy harness, and installer/rollback tests are performed in the build environment. A full Android Gradle build and real Redmi 10 device test remain required because a complete Gradle wrapper/Android SDK and target device are not available here.

## Floating Panel neon reference-match — 2026-12-08

- The expanded overlay now uses the user's corrected reference: one horizontal GS status bar, two central decks, and matching illuminated vertical brightness/volume controls at the screen edges.
- CPU, temperature, FPS estimate, and local time are displayed as live values with `n/a` fallbacks. FPS uses the existing Shizuku/root privileged framestats reader asynchronously.
- Horizontal Volume and Brightness sliders remain in their deck footers, display percentages, and synchronize with the vertical controls.
- Quick Switches now expose only Sensitivity and Macro. Other switches and app shortcuts remain inside Quick System / Monitor Settings.
- Existing Macro and Sensitivity runtime and Shizuku integrations are retained. Drag stays removed.
- Reference-match source validation: 34/34 Floating Panel checks, 55/55 Sensitivity checks, and 64/64 flagship integration checks pass. Android Gradle build and physical-device testing remain pending.


## Kotlin compile hotfix (8 Dec 2026)
- Replaced the invalid `TextView.clearShadowLayer()` call with `setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)`.
- Replaced unavailable `Gravity.CENTER_END` with `Gravity.CENTER_VERTICAL or Gravity.END` for both percentage labels.
- This is a compile-only compatibility correction; overlay layout and system control behavior are unchanged.
