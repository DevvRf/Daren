#!/usr/bin/env python3
"""Static checks for CubeReactor Public/Developer flavors and UI-only ad prompts."""
from pathlib import Path

ROOT = Path(__file__).resolve().parent
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
DEFAULT_CONFIG = GRADLE.split("defaultConfig {", 1)[1].split("\n    }", 1)[0]
PUBLIC_FLAVOR = GRADLE.split('create("public")', 1)[1].split('create("developer")', 1)[0]
DEVELOPER_FLAVOR = GRADLE.split('create("developer")', 1)[1].split("\n        }", 1)[0]
BUBBLE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text(encoding="utf-8")
ACCESS = (ROOT / "app/src/main/java/com/gamespace/app/PublicFeatureAccess.kt").read_text(encoding="utf-8")
REWARDED = (ROOT / "app/src/main/java/com/gamespace/app/RewardedUnlockActivity.kt").read_text(encoding="utf-8")
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
HOME_SFX = (ROOT / "app/src/main/java/com/gamespace/app/HomeButtonSfx.kt").read_text(encoding="utf-8")
HOME = (ROOT / "app/src/main/java/com/gamespace/app/HomeActivity.kt").read_text(encoding="utf-8")
WF = (ROOT / ".github/workflows/build-apk.yml").read_text(encoding="utf-8")
PROGUARD = (ROOT / "app/proguard-rules.pro").read_text(encoding="utf-8")

checks = {
    "Default application ID uses the CubeReactor ID": 'applicationId = "com.cubecore.dr"' in DEFAULT_CONFIG,
    "Public flavor uses the requested CubeReactor application ID": 'applicationId = "com.cubecore.dr"' in PUBLIC_FLAVOR,
    "Default namespace stays stable for Kotlin/JNI linkage": 'namespace = "com.gamespace.app"' in GRADLE,
    "Developer flavor has a separate CubeReactor install ID": 'applicationId = "com.cubecore.dr.developer"' in DEVELOPER_FLAVOR,
    "Both flavors expose an explicit edition flag": 'buildConfigField("boolean", "DEVELOPER_EDITION", "false")' in GRADLE and 'buildConfigField("boolean", "DEVELOPER_EDITION", "true")' in GRADLE,
    "Release R8 minification and resource shrinking are enabled": "isMinifyEnabled = true" in GRADLE and "isShrinkResources = true" in GRADLE,
    "Release uses optimized Android R8 defaults and app rules": "proguard-android-optimize.txt" in GRADLE and '"proguard-rules.pro"' in GRADLE,
    "JNI bridge entry points are protected from obfuscation": "SensitivityNative" in PROGUARD and "native <methods>" in PROGUARD,
    "Only Sensitivity and Theme Studio are defined as public locked features": (
        'SENSITIVITY(' in ACCESS and 'THEME_STUDIO(' in ACCESS
        and 'NEXUS(' not in ACCESS
    ),
    "Nexus remains free in the Advanced Tools list": 'toolRow("✧", "Nexus", "Sequential Auto Tap · Trigger → Target")' in BUBBLE,
    "Public access expires 24 hours after reward, while Developer bypasses locks": (
        "24L * 60L * 60L * 1000L" in ACCESS
        and "if (BuildConfig.DEVELOPER_EDITION) return true" in ACCESS
    ),
    "Rewarded video grants access only inside the earned-reward callback": (
        "ad.show(this)" in REWARDED
        and "PublicFeatureAccess.grant(this, it)" in REWARDED
        and "feature?.let { PublicFeatureAccess.grant(this, it) }" in REWARDED
    ),
    "Release requires a configured real rewarded ad unit; Debug uses Google's test unit": (
        "if (BuildConfig.DEBUG) TEST_REWARDED_UNIT_ID else null" in REWARDED
        and 'orElse("")' in GRADLE
        and "REWARDED_AD_UNIT_ID" in GRADLE
    ),
    "Manifest registers the Google Mobile Ads app ID and lock screen": (
        "com.google.android.gms.ads.APPLICATION_ID" in MANIFEST
        and 'android:name=".RewardedUnlockActivity"' in MANIFEST
    ),
    "Home click sound is short, rate-limited and released with the activity": (
        "SoundPool" in HOME_SFX and "now - lastPlayAt < 55L" in HOME_SFX
        and "HomeButtonSfx.release()" in HOME
    ),
    "CI assembles both editions in debug and minified release": all(x in WF for x in ("assemblePublicDebug", "assembleDeveloperDebug", "assemblePublicRelease", "assembleDeveloperRelease")),
    "Public installable debug APK is uploaded as its own artifact": "name: CubeReactor-Public" in WF and "app/build/outputs/apk/public/debug/app-public-debug.apk" in WF,
    "Developer installable debug APK is uploaded as its own artifact": "name: CubeReactor-Developer" in WF and "app/build/outputs/apk/developer/debug/app-developer-debug.apk" in WF,
    "CI verifies both installable APK signatures": "apksigner" in WF and "app-public-debug.apk" in WF and "app-developer-debug.apk" in WF,
}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + name)
if failed:
    raise SystemExit(f"{len(failed)} release-variant checks failed")
print(f"PASS: all {len(checks)} release-variant checks")
