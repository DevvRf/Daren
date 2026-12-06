Game Suite V2 - Library / Theme Studio / Manual Package patch

Included:
- Library header now displays LIBRARY only; separate Theme Studio control opens the shared neon palette.
- Removed the extra heading, game count, description and swipe instruction above the card selector, giving the cards more vertical room.
- Redesigned Add Game to Hangar button spacing/height and accent tint.
- Added a short card-change SFX when the centered card changes after horizontal swipe.
- Shared accent palette reads/writes the existing gamesuite_floating_panel/theme_accent preference, so Floating Panel Theme Studio, Library, and per-game settings stay synchronized.
- Added Theme Studio control to GameCustomizeActivity.
- Added manual package-name entry in Add Game. It verifies that the package is installed and has a launch intent before adding it.
- AmbientBackdropView now has slow, subtle parallax drift on the existing nebula layers. This affects only the Ambient Space background view.

Apply from the Game Suite project root (after making a backup):
  tar -xzf GameSuite-V2-Library-Theme-Package-Update.tar.gz

Then inspect:
  git diff --check
  git status --short

Build using the existing GitHub Actions workflow. This patch was XML-parsed and statically inspected, but a Gradle/Kotlin Android build was not run in this environment (the source archive does not include gradlew and Gradle is not installed here).

RAM note:
This patch does not force-stop all background apps automatically when the swipe finishes. Android does not provide a safe "clear all RAM" operation; force-stopping other apps can interrupt downloads, music, messaging and unsaved work. The existing RamCleaner remains available for deliberate cleanup. An automatic background-app cleanup mode should be an explicit opt-in setting with exclusions and a measured result, not silently run on every game launch.
