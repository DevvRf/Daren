#!/usr/bin/env python3
"""Static regression checks for the Game Lab hub and its Android integrations."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parent
ACTIVITY = ROOT / "app/src/main/java/com/gamespace/app/GameLabActivity.kt"
GAME_LIST = ROOT / "app/src/main/java/com/gamespace/app/GameListActivity.kt"
MANIFEST = ROOT / "app/src/main/AndroidManifest.xml"
WORKFLOW = ROOT / ".github/workflows/build-apk.yml"

for path in (ACTIVITY, GAME_LIST, MANIFEST, WORKFLOW):
    if not path.is_file():
        raise SystemExit(f"FAIL: missing {path.relative_to(ROOT)}")

activity = ACTIVITY.read_text(encoding="utf-8")
game_list = GAME_LIST.read_text(encoding="utf-8")
manifest = MANIFEST.read_text(encoding="utf-8")
workflow = WORKFLOW.read_text(encoding="utf-8")

required_activity_markers = (
    "class GameLabActivity : GameSuiteActivity()",
    "SystemStatsReader(applicationContext)",
    "PerfGraphView(this)",
    "DisplayController.supportedRefreshRates(this)",
    "DisplayController.applySystemWideRefreshRate(this, rate)",
    "RefreshRateConfirmDialog.show(this, current, rate)",
    "DisplayController.resetSystemWideRefreshRate(this)",
    "PrivilegedExec.isAvailable()",
    "PingMonitor.measure()",
    "TouchTestActivity::class.java",
    "CrosshairEditorActivity::class.java",
    "AmbientSpaceActivity::class.java",
    "AccessManagerActivity::class.java",
    "NetworkDetailsActivity::class.java",
    "ThermalDetailsActivity::class.java",
    "GamePerformanceActivity::class.java",
    "statsExecutor.shutdownNow()",
    "networkExecutor.shutdownNow()",
    "commandExecutor.shutdownNow()",
)
for marker in required_activity_markers:
    if marker not in activity:
        raise SystemExit(f"FAIL: Game Lab missing integration: {marker}")

if "VoiceChangerActivity" in activity or "VoiceChangerActivity" in manifest or "RECORD_AUDIO" in manifest:
    raise SystemExit("FAIL: Voice Changer or microphone permission remains in ARKCUBE")

if "GameLabActivity::class.java" not in game_list:
    raise SystemExit("FAIL: Library GAME LAB button does not open GameLabActivity")
if 'android:name=".GameLabActivity"' not in manifest:
    raise SystemExit("FAIL: GameLabActivity is not declared in AndroidManifest.xml")
if "python3 validate_game_lab.py" not in workflow:
    raise SystemExit("FAIL: Game Lab validator is not part of the Android build workflow")

if re.search(r"Random\s*\(|random\s*\(", activity, re.IGNORECASE):
    raise SystemExit("FAIL: random or fabricated telemetry source detected")
if "N/A" not in activity or "NOT EXPOSED BY DRIVER" not in activity:
    raise SystemExit("FAIL: unavailable sensor state is not surfaced honestly")

print("PASS: Game Lab hub, telemetry, diagnostics, per-game tuning and display-control wiring")
