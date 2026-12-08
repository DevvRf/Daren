# Game Suite — Flagship Library & Galaxy Update

## Branding and visual language
- Brand lockup uses the existing GS emblem with the words **GAME SUITE** only. Premium quality is expressed through the interface treatment, not a separate “Premium” badge or wordmark.
- The shared button language uses graphite fills, a quiet neutral chassis line, and selective neon strokes. The strokes vary in thickness and are intentionally not a continuous bright outline or a solid neon fill.
- Shared activity styling covers Android Buttons and interactive TextView controls. Floating Panel actions, tool rows, status pills, cards, and system controls use the same line language.
- The active accent remains configurable through Theme Studio.

## Library lobby
- Redesigned landscape Library lobby with GS identity rail, workspace navigation, central horizontally-snapping game cards, Add Game action, and live thermal/network telemetry.
- The About/Tentang page is read-only and split into Overview, Game Tuner, Floating Panel, Panel Features, and Session & Performance sections.
- About content documents what each feature does, what data it reads, and which functions depend on Android/OEM/Shizuku support. Unsupported readings remain N/A; it does not promise universal FPS gains.

## Galaxy transition
- Selecting the centered game card launches a one-shot Canvas-based star tunnel before opening Swipe Deploy.
- The transition lasts about 1.08 seconds and uses a short 1.35-second OGG SFX. The destination page fades in over about 430 ms.
- The transition has no looping background animation, video, or blur layer. The overlay is removed on Activity pause/detach; existing Library ambient views are stopped when the Library is not active.

## Performance notes
- The old continuously sweeping neon perimeter effect was removed. Floating Panel accent strokes are static.
- Floating Panel windows no longer force their entire view trees into software rendering. The brightness/volume slider uses a small translucent accent stroke instead of a blurred software shadow.
- Galaxy particles are generated once per transition view and drawn on the Canvas only during the transition.
- The shared spaceship ambient background pauses its 29-second decorative animation when the Activity pauses (including when a game is opened) and resumes only when the Activity returns to the foreground.
- The Swipe Deploy dashboard stops its ping tracker and 1.5-second stats refresh loop while paused, then restarts them only while visible.
- No claim is made that these visual effects increase game FPS. Their purpose is to keep Game Suite overhead bounded while making the UI feel more polished.

## Validation
- All 56 XML files in `app/src/main` were parsed successfully.
- The Floating Panel regression suite passes 35/35 checks after updating its assertions for the new static graphite/neon-line treatment.
- The flagship Library/core regression suite passes 64/64 checks after updating its assertions for the new selector and line-drawable design.
- Kotlin source parsing was checked for syntax diagnostics; no `expecting` / parser errors were found.
- A full Android Gradle build / APK was not produced in this environment because the archive has no `gradlew` script and no Android SDK / Gradle installation is configured here. Build the project in Android Studio or a configured Android/Gradle environment to verify dependency resolution and produce an APK.
