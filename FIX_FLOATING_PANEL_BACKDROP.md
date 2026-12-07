# Floating Panel backdrop blur fix

## Problem
The expanded Floating Panel is composed of separate WindowManager windows for the header and side decks. Applying Android `FLAG_BLUR_BEHIND` independently to these windows can blur only their individual window regions, creating disconnected blurred slices over the game/app surface.

## Fix
- Removed `FLAG_BLUR_BEHIND` and `setBlurBehindRadius()` from `FloatingControlBubble.addWindow()`.
- Kept the existing translucent dark panel fill and crimson neon outlines unchanged.
- Updated the Floating Panel regression validator to assert that backdrop blur stays disabled.
- Updated the redesign and project notes to describe the sharp backdrop behavior.

## Validation
`python3 validate_floating_panel_flagship.py` — 35/35 checks passed.

A full Android Gradle build was not run in this environment because the supplied project archive does not include `gradlew` / `gradle-wrapper.jar`, and no Android SDK or system Gradle installation is configured here. The repository's GitHub Actions workflow remains the intended APK build path.
