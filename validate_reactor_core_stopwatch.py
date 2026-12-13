#!/usr/bin/env python3
"""Structural checks for CubeReactor Reactor Core, Stopwatch HUD and access split."""
from pathlib import Path
import sys
ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"
def read(relative):
    path = ROOT / relative
    if not path.is_file():
        raise SystemExit(f"FAIL: missing {relative}")
    return path.read_text(encoding="utf-8")
reactor = read("app/src/main/java/com/gamespace/app/ReactorCoreOverlay.kt")
gradle = read("app/build.gradle.kts")
stopwatch = read("app/src/main/java/com/gamespace/app/StopwatchOverlay.kt")
panel = read("app/src/main/java/com/gamespace/app/FloatingControlBubble.kt")
service = read("app/src/main/java/com/gamespace/app/OverlayService.kt")
icons = read("app/src/main/java/com/gamespace/app/HudBComponents.kt")
home = read("app/src/main/java/com/gamespace/app/HomeActivity.kt")
about = read("app/src/main/java/com/gamespace/app/LibraryAboutActivity.kt")
manifest = read("app/src/main/AndroidManifest.xml")
gradle = read("app/build.gradle.kts")
workflow = read(".github/workflows/build-apk.yml")
checks = {
    "Reactor Core is an independent TYPE_APPLICATION_OVERLAY": "TYPE_APPLICATION_OVERLAY" in reactor and "fun show(): Boolean" in reactor and "fun hide()" in reactor,
    "Reactor Core does not depend on Shizuku": "Shizuku" not in reactor and "ShizukuManager" not in reactor,
    "Reactor Core samples actual battery data every 2.5 seconds": "SAMPLE_INTERVAL_MS = 2_500L" in reactor and "BatteryManager.EXTRA_TEMPERATURE" in reactor and "BatteryManager.EXTRA_LEVEL" in reactor,
    "Reactor Core separates heat and poor ping indicators": "temp >= red" in reactor and "temp >= yellow" in reactor and "PingQuality.BAD" in reactor and "DashPathEffect" in reactor,
    "Battery arc uses the measured battery percentage": "(battery ?: 0).coerceIn(0, 100)" in reactor,
    "Safe mode idles and animation is capped near 30 FPS": "FRAME_INTERVAL_MS = 33L" in reactor and "if (animate) startAnimationLoop() else stopAnimationLoop()" in reactor,
    "Tap, hold and edge docking interactions exist": "LONG_PRESS_MS = 520L" in reactor and "showDetails()" in reactor and "setDockedSide(side)" in reactor and "fun onDisplayConfigurationChanged()" in reactor,
    "User can set yellow and red thermal thresholds": '"yellow_threshold", 40' in reactor and '"red_threshold", 43' in reactor and "setOnValueChangedListener" in reactor,
    "Hot-state haptic uses the Android vibration permission": "vibrateSubtly()" in reactor and "android.permission.VIBRATE" in manifest,
    "Stopwatch overlay requires only Android overlay permission, not Shizuku": "TYPE_APPLICATION_OVERLAY" in stopwatch and "Shizuku" not in stopwatch and "Settings.canDrawOverlays(context)" in stopwatch,
    "Stopwatch shows the active game's application icon": "currentGame()" in stopwatch and "getApplicationIcon(packageName)" in stopwatch,
    "Stopwatch has Play/Pause, Reset and Close controls": 'actionChip(if (stopwatch.isRunning()) "Ⅱ" else "▶"' in stopwatch and 'actionChip("↻"' in stopwatch and 'actionChip("×"' in stopwatch,
    "Tapping the stopwatch time starts or pauses": 'setOnClickListener { toggleRunning() }' in stopwatch,
    "Quick Toggle exposes Reactor Core and Stopwatch HUD": 'addToggle(content, "Stopwatch HUD"' in panel and 'addToggle(content, "Reactor Core"' in panel and "isStopwatchOverlayOn" in panel and "isReactorCoreOn" in panel,
    "OverlayService owns and refreshes both overlays": "reactorCoreOverlay = ReactorCoreOverlay(this)" in service and "stopwatchOverlay = StopwatchOverlay(" in service and "onToggleReactorCore" in service and "onToggleStopwatchOverlay" in service,
    "Home Screen and About share the codex_touch sample": "R.raw.codex_touch" in home and "R.raw.codex_touch" in about,
    "Stopwatch has its own shared utility icon": '"stopwatch" -> {' in icons and '"Stopwatch HUD" -> "stopwatch"' in panel,
    "About guide explains Reactor Core, Stopwatch and Shizuku access": 'InfoItem("Reactor Core"' in about and "Stopwatch HUD" in about and 'GuideSection("06", "SHIZUKU ACCESS"' in about and "Tidak membutuhkan Shizuku" in about and "Membutuhkan Shizuku READY" in about,
    "Public and Developer flavors are side-by-side installable": 'create("public")' in gradle and 'create("developer")' in gradle and 'applicationIdSuffix = ".developer"' in gradle,
    "CI builds each edition in a separate memory-isolated Gradle invocation and uploads both APKs":
        "gradle assemblePublicDebug --no-daemon --max-workers=1" in workflow and
        "gradle assembleDeveloperDebug --no-daemon --max-workers=1" in workflow and
        "app-public-debug.apk" in workflow and "app-developer-debug.apk" in workflow,
    "Ad SDK is scoped to Public Edition source/dependency only": 'add("publicImplementation", "com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0")' in gradle and 'developerImplementation("com.google.android.libraries.ads.mobile.sdk' not in gradle,
    "Developer flavor has its own ad-free adapter source set": (ROOT / "app/src/developer/java/com/gamespace/app/RewardedAdsAdapter.kt").is_file(),
    "Public flavor uses the provider rewarded adapter": (ROOT / "app/src/public/java/com/gamespace/app/RewardedAdsAdapter.kt").is_file(),
    "Common premium API is shared by both flavors": (JAVA / "PremiumFeature.kt").is_file(),
    "Public unlock expiry and reward grant are checked in adapter": all(x in read("app/src/public/java/com/gamespace/app/RewardedAdsAdapter.kt") for x in ["rewardItem.amount", "UNLOCK_DURATION_MINUTES", "BOOT_COUNT", "RewardedAdPreloader.pollAd"]),
    "Test ad ID defaults are configured in Public build only": "ca-app-pub-3940256099942544/5224354917" in gradle and "ADMOB_APP_ID" in gradle,
    "Reward unlock Activity is registered privately in the app manifest": 'android:name=".RewardedUnlockActivity"' in manifest and 'android:exported="false"' in manifest[manifest.find('android:name=".RewardedUnlockActivity"'):manifest.find('android:name=".RewardedUnlockActivity"') + 250],
    "Voice Changer and audio-recording permission remain removed": "RECORD_AUDIO" not in manifest and
        not any("VoiceChanger" in p.read_text(encoding="utf-8") or "Voice Changer" in p.read_text(encoding="utf-8")
                for p in (ROOT / "app/src/main").rglob("*") if p.is_file() and p.suffix in {".kt", ".xml"}),
}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS: " if ok else "FAIL: ") + name)
if failed:
    print(f"\n{len(failed)}/{len(checks)} CubeReactor overlay/access checks failed")
    sys.exit(1)
print(f"\nPASS: all {len(checks)} CubeReactor overlay/access checks")
