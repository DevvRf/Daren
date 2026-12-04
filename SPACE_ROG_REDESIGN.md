# Space / ROG Background Redesign

## Scope

- A single shared animated background is attached by `GameSuiteActivity` beneath existing Activity content.
- The shared scene includes a deep-space nebula, animated starfield, a pulsing neon-red X at screen center, four inward-pointing edge arrows, orbit traces, and repeating red laser shots.
- The splash screen uses the same shared scene.
- `TouchTestActivity` (Game Lab) explicitly opts out and keeps its own background.
- Existing screen content, controls, navigation, and activity behavior are kept above the background layer.

## Implementation

- Background drawing is native Canvas code in `GameSuiteActivity.kt`; no remote assets or additional dependencies are required.
- Nebula shaders are rebuilt on size changes rather than allocated on every animation frame.
- The ValueAnimator repeats while the background view is attached and is canceled when the view detaches.
- The old full-screen `GalaxySplashView` was removed because the splash now uses the shared scene.

## Validation performed

- All Android XML resources and the manifest parsed successfully.
- The shared background Kotlin source compiled against local Android/AndroidX API stubs.
- Static checks confirmed all Activity subclasses inherit the shared shell, Game Lab is the only explicit opt-out, and the X, arrows, laser shots, and repeat animator are all called by the rendering path.

A full Android APK build was not run because this environment does not contain Gradle, the Gradle wrapper scripts/JAR, or an Android SDK.
