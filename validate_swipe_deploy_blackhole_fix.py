#!/usr/bin/env python3
"""Focused offline checks for Game Card -> black-hole wrap -> Swipe to Deploy."""
from pathlib import Path
import struct
import sys
import wave

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
checks = []

def read(rel):
    p = ROOT / rel
    return p.read_text(encoding="utf-8") if p.exists() else ""

def check(label, ok, detail=""):
    checks.append((label, bool(ok), detail))

library = read("app/src/main/java/com/gamespace/app/GameListActivity.kt")
transition = read("app/src/main/java/com/gamespace/app/GalaxyTransitionView.kt")
run_dashboard = read("app/src/main/java/com/gamespace/app/RunDashboardActivity.kt")
run_layout = read("app/src/main/res/layout/activity_run_dashboard.xml")
shader = read("app/src/main/res/raw/blackhole_transition.frag")
notices = read("THIRD_PARTY_NOTICES.md")
floating = read("app/src/main/java/com/gamespace/app/FloatingControlBubble.kt")

check("Card opens RunDashboardActivity, not Additional Game Settings", "Intent(this, RunDashboardActivity::class.java)" in library and "Intent(this, GameCustomizeActivity::class.java)" not in library)
check("Selected profile ID reaches Swipe to Deploy", "RunDashboardActivity.EXTRA_GAME_ID, profile.id" in library and "RunDashboardActivity.EXTRA_REVEAL_FROM_GALAXY" in library)
check("Dashboard visibly contains Swipe to Deploy control", "SWIPE TO DEPLOY" in run_layout and "SwipeLaunchView" in run_dashboard)
check("Transition uses a four-second wall-clock elapsed envelope", "TRANSITION_DURATION_MS = 4_000L" in transition and "SystemClock.elapsedRealtime()" in transition and "elapsed >= TRANSITION_DURATION_MS" in transition)
check("Transition ignores Android animator-duration scaling", "ValueAnimator" not in transition and "SystemClock.elapsedRealtime()" in transition)
check("Transition renders the black-hole shader with OpenGL ES 2", "GLSurfaceView.Renderer" in transition and "setEGLContextClientVersion(2)" in transition and "R.raw.blackhole_transition" in transition)
check("Transition targets a 60 FPS 80%-resolution surface", "SURFACE_SCALE = 0.80f" in transition and "FRAME_INTERVAL_MS = 16L" in transition and "setFrameRate(60f" in transition and "holder.setFixedSize(renderWidth, renderHeight)" in transition)
check("Shader uses a lightweight radial event-horizon pull without ray marching", "float zoom = 1.0 + approach * 2.25" in shader and "ringRadius" in shader and "for (int i" not in shader)
check("Shader animates the accretion disk, inward star streaks and smooth fade", "diskPulse" in shader and "radialStreak" in shader and "fadeOut" in shader)
check("Open-source MIT attribution and license are bundled", "vivekg006/Blackhole-sim-v1" in notices and "Copyright (c) 2026 Vivek G" in notices and "MIT License" in notices)
check("Sensitivity overlay reveal hotfix is preserved", "sensitivityOverlayActive && windows[key]?.first === view" in floating and ".alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)" in floating)

# Verify that the full wrap SFX is a 5-second PCM WAV.
try:
    with wave.open(str(ROOT / "app/src/main/res/raw/game_card_wrap_power.wav"), "rb") as wav:
        duration = wav.getnframes() / float(wav.getframerate())
except Exception as exc:
    duration = -1.0
    audio_error = str(exc)
else:
    audio_error = ""
check("Power-wrap SFX is synchronized to a five-second PCM asset", abs(duration - 5.0) <= 0.01, audio_error or f"duration={duration:.3f}s")

# XML is not changed by the corrective redirect, but make sure the destination is still valid XML.
try:
    import xml.etree.ElementTree as ET
    ET.parse(ROOT / "app/src/main/res/layout/activity_run_dashboard.xml")
    xml_ok, xml_error = True, ""
except Exception as exc:
    xml_ok, xml_error = False, str(exc)
check("Swipe to Deploy destination XML parses", xml_ok, xml_error)

failed = [c for c in checks if not c[1]]
for index, (label, ok, detail) in enumerate(checks, 1):
    print(f"{'PASS' if ok else 'FAIL'} {index:02d}/{len(checks):02d} {label}" + (f" — {detail}" if detail else ""))
print(f"\nRESULT: {len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
