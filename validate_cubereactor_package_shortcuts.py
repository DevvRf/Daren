#!/usr/bin/env python3
"""Guard CubeReactor's stable Android package IDs and Quick System app shortcuts."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
BUBBLE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text(encoding="utf-8")
README = (ROOT / "README.md").read_text(encoding="utf-8")

checks = []

def check(label, ok):
    checks.append((label, bool(ok)))

check("Public Edition applicationId stays com.cubecore.dr",
      'applicationId = "com.cubecore.dr"' in GRADLE)
check("Developer Edition appends only the .developer suffix",
      'applicationIdSuffix = ".developer"' in GRADLE)
check("Kotlin/R namespace stays stable and separate from installed package IDs",
      'namespace = "com.gamespace.app"' in GRADLE)
launch_start = BUBBLE.find("private fun launchShortcutPopup(packageName: String)")
launch_end = BUBBLE.find("private fun buildLeftDeck", launch_start)
launch = BUBBLE[launch_start:launch_end] if launch_start >= 0 and launch_end > launch_start else ""
check("Shortcut launch checks standard Android Freeform support before launching",
      "PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT" in launch
      and "pm.hasSystemFeature" in launch)
check("Unsupported Freeform does not silently launch the app fullscreen",
      "return" in launch
      and "context.startActivity(launchIntent)" not in launch)
check("Supported devices receive public Android launch bounds",
      "ActivityOptions.makeBasic()" in launch
      and "setLaunchBounds(bounds)" in launch
      and "context.startActivity(launchIntent, options.toBundle())" in launch)
check("Shortcut launcher does not use Shizuku, root, or privileged shell",
      all(term not in launch for term in ["Shizuku", "RootUtils", "runPrivilegedCommand", "execWhenReady"]))
check("App picker uses installed launcher activities and original labels/icons",
      "Intent.CATEGORY_LAUNCHER" in BUBBLE
      and "queryIntentActivities(intent, 0)" in BUBBLE
      and "info.loadLabel(pm)" in BUBBLE
      and "info.loadIcon(pm)" in BUBBLE)
check("README records both stable installed package IDs",
      "com.cubecore.dr" in README and "com.cubecore.dr.developer" in README)

for index, (label, passed) in enumerate(checks, 1):
    print(f"{'PASS' if passed else 'FAIL'} {index:02d}/{len(checks):02d} {label}")

failed = [label for label, passed in checks if not passed]
print(f"\nRESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
