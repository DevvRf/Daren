# Drag via Shizuku UserService

## What changed
- Removed `GameSuiteAccessibilityService` from the manifest and deleted its Kotlin/XML service files.
- Removed Accessibility from onboarding and the first-run gate.
- Drag now uses the already-integrated Shizuku UserService.
- UserService calls `/system/bin/input touchscreen swipe` with numeric argv arguments (no shell interpolation).
- Each bubble tap issues one upward swipe; duration is mapped from 5% (slow) to 100% (fast).
- Existing one-bubble editor, saved position, size, opacity, Quick Tools ON/OFF, and Advanced Tools editor are retained.

## Requirements
- Shizuku must be running (ADB/Wireless debugging or user-approved root backend).
- User must grant Game Suite permission in Shizuku.
- Overlay permission is still required to show/tap the bubble.
- This implementation does not require enabling Game Suite in Android Accessibility settings.

## Safety and limitations
- The Shizuku UserService runs under the identity provided by Shizuku (normally shell UID 2000 for the ADB backend). Android/ROM policy can still reject input injection; an error is surfaced instead of pretending the swipe succeeded.
- Removing the Accessibility service removes that specific Restricted Settings dependency. It cannot guarantee Play Protect will stop warning about the APK: Play Protect may evaluate other manifest capabilities, app reputation, signature, and APK behavior independently.
- No native library from Zayon is copied or required. This is an original implementation using Android's platform input command through Shizuku.

## Device test checklist
1. Build/install the new APK over the same package/signature.
2. Confirm Game Suite no longer appears as an Accessibility service in Settings.
3. Start Shizuku and grant Game Suite access.
4. Start the floating overlay; enable Drag in Quick Tools.
5. Place the bubble over a harmless scrollable area in a test app and tap it once; confirm one upward swipe.
6. Change speed, size, opacity, and position in Advanced Tools; Save should return to the same foreground app with panel restored.
7. Turn Drag OFF; tap area under the bubble location and confirm no synthetic swipe is sent.
8. Revoke Shizuku permission and confirm Drag fails closed with a clear message.

## Validation performed in this patch workspace
- Source-level reference scan, XML parsing, patch whitespace checks, and AIDL/implementation signature checks.
- No Android SDK/Gradle executable or connected Android device is available here, so APK compilation and runtime input injection are not claimed as tested.

## Research references
- Shizuku API: UserService runs with root UID 0 or shell UID 2000 when Shizuku is started through ADB: https://github.com/RikkaApps/Shizuku-API
- AOSP InputShellCommand: the platform `input` command supports a `touchscreen swipe` source/action and emits DOWN/MOVE/UP input events: https://android.googlesource.com/platform/frameworks/base/+/81f52b053da6/services/core/java/com/android/server/input/InputShellCommand.java
- Android 12 untrusted-touch behavior: invisible root views or fully transparent windows are permitted pass-through exceptions for non-touchable overlays: https://developer.android.com/about/versions/12/behavior-changes-all
- Google Play Protect developer guidance: internet-sideloaded apps declaring Accessibility, SMS, or notification-listener sensitive permissions can be blocked; Google recommends minimum required permissions and an appeal for an erroneous classification: https://developers.google.com/android/play-protect/warning-dev-guidance
