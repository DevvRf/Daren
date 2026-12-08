#!/usr/bin/env python3
"""Source-level regression checks for the Game Suite Draft Helper update."""
from __future__ import annotations
import csv
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path.cwd()
PKG = ROOT / "app/src/main/java/com/gamespace/app"
DB = (PKG / "DraftHeroDatabase.kt").read_text(encoding="utf-8")
RANKED = (PKG / "DraftRankedMeta.kt").read_text(encoding="utf-8")
ENGINE = (PKG / "DraftAnalyzer.kt").read_text(encoding="utf-8")
ACTIVITY = (PKG / "DraftHelperActivity.kt").read_text(encoding="utf-8")
RADAR = (PKG / "DraftRadarView.kt").read_text(encoding="utf-8")
CAPTURE_SERVICE_PATH = PKG / "DraftCaptureService.kt"
CAPTURE_SERVICE = CAPTURE_SERVICE_PATH.read_text(encoding="utf-8") if CAPTURE_SERVICE_PATH.exists() else ""
HOME = (PKG / "GameListActivity.kt").read_text(encoding="utf-8")
LAYOUT_PATH = ROOT / "app/src/main/res/layout/activity_game_list.xml"
MANIFEST_PATH = ROOT / "app/src/main/AndroidManifest.xml"
WORKFLOW_PATH = ROOT / ".github/workflows/build-apk.yml"

checks: list[tuple[str, bool]] = []
def check(name: str, condition: bool) -> None:
    checks.append((name, bool(condition)))

names_block = re.search(r'private val names = """(.*?)"""', DB, re.S)
hero_names = names_block.group(1).strip().split("|") if names_block else []
check("133 unique hero roster", len(hero_names) == 133 and len(set(hero_names)) == 133)

lane_block = re.search(r'private val lanes = mapOf\((.*?)\n    \)', DB, re.S)
lanes = set(re.findall(r'"([^"]+)" to "(?:EXP|JUNGLE|MID|GOLD|ROAM)(?:,(?:EXP|JUNGLE|MID|GOLD|ROAM))*"', lane_block.group(1), re.M)) if lane_block else set()
check("every hero has explicit lane eligibility", set(hero_names) == lanes)

profiles: set[str] = set()
for name, marker in (("details", "Detail"), ("heroAxes", "Axes6")):
    block = re.search(rf'private val {name} = mapOf\((.*?)\n    \)', DB, re.S)
    if block:
        profiles |= set(re.findall(rf'^\s*"([^"]+)" to {marker}\(', block.group(1), re.M))
check("every hero has an individual six-axis profile", set(hero_names) == profiles)

for source, key, value in ((DB, "private val id", "DraftProStats"), (DB, "private val ph", "DraftProStats"), (RANKED, "private val stats", "DraftRankedStats")):
    block = re.search(re.escape(key) + r' = mapOf\((.*?)\n    \)', source, re.S)
    entries = set(re.findall(rf'^\s*"([^"]+)" to {value}\(', block.group(1), re.M)) if block else set()
    check(f"{key.removeprefix('private val ')} has 133 rows", entries == set(hero_names))

check("ID S18 normalizes against 215 games", "const val ID_GAMES = 215" in DB)
check("PH S18 normalizes against 172 games", "const val PH_GAMES = 172" in DB)
check("Freya ban pressure ID/PH matches full-season tables", '"Freya" to DraftProStats(62, 149' in DB and '"Freya" to DraftProStats(24, 148' in DB)
check("Hirara / Marcel role corrections", '"Hirara" to "JUNGLE"' in DB and '"Marcel" to "ROAM"' in DB)
check("no MPL exposure remains neutral", "if (stats.picks + stats.bans <= 0) return 50.0" in DB)

weights = [0.325, 0.325, 0.10, 0.10, 0.10, 0.05]
check("score weights total exactly 100%", abs(sum(weights) - 1.0) < 1e-9 and "id * 0.325 + ph * 0.325 + ranked * 0.10 + patch * 0.10 + fit * 0.10 + counter * 0.05" in ENGINE)
check("5v5 teamfight metrics and counter model exist", all(x in ENGINE for x in ("teamfight", "frontline", "engage", "control", "peel", "sustain", "objective", "counterScore")))
check("hero radar includes six attributes", all(x in RADAR for x in ("DURABLE", "DAMAGE", "CC", "MOBILITY", "UTILITY", "DIFFICULTY")))
check("draft validation prevents duplicates and role mismatches", "duplicatePicks" in ACTIVITY and "invalidSlots" in ACTIVITY)
check("draft input backgrounds are restored after theme application", "restoreDraftInputSurfaces()" in ACTIVITY and 'tag = "gs-draft-input"' in ACTIVITY)
check("Draft Helper activity opens from Library button", 'R.id.btnDraftHelper' in HOME and 'DraftHelperActivity::class.java' in HOME)
check("screen capture delay selector offers 1 / 3 / 5 seconds", "listOf(1, 3, 5)" in ACTIVITY and '"${seconds}s"' in ACTIVITY)
check("capture uses reflected Shizuku newProcess screencap", all(x in CAPTURE_SERVICE for x in ("newProcess", "screencap -p", "ShizukuManager.hasPermission", "MAX_CAPTURE_BYTES")))
check("capture uses no MediaProjection or Accessibility path", not any(x in ACTIVITY + CAPTURE_SERVICE for x in ("MediaProjectionManager", "createScreenCaptureIntent", "FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION", "ImageReader", "AccessibilityService")))
check("capture bytes stay in app-private cache and are deleted after preview", "cacheDir" in CAPTURE_SERVICE and "draft-latest.png" in CAPTURE_SERVICE and "file.delete()" in ACTIVITY and 'remove("last_capture_path")' in ACTIVITY)
check("capture timeout and process cleanup are present", "CAPTURE_TIMEOUT_MS" in CAPTURE_SERVICE and "destroyRemoteProcess()" in CAPTURE_SERVICE and "captureExecutor.shutdownNow()" in CAPTURE_SERVICE)
check("capture result is saved and passed to offline visual recognition", "last_capture_path" in CAPTURE_SERVICE and "showCapturePreview" in ACTIVITY and "DraftVisionEngine.analyze" in ACTIVITY)

layout = ET.parse(LAYOUT_PATH).getroot()
manifest = ET.parse(MANIFEST_PATH).getroot()
check("Library layout is valid XML and includes Draft AI button", any(node.attrib.get("{http://schemas.android.com/apk/res/android}id") == "@+id/btnDraftHelper" for node in layout.iter()))
check("manifest declares DraftHelperActivity", any(node.attrib.get("{http://schemas.android.com/apk/res/android}name") == ".DraftHelperActivity" for node in manifest.iter()))
check("manifest does not request MediaProjection permission", not any(node.attrib.get("{http://schemas.android.com/apk/res/android}name") == "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" for node in manifest.iter()))
check("manifest declares DraftCaptureService as specialUse foreground service", any(node.attrib.get("{http://schemas.android.com/apk/res/android}name") == ".DraftCaptureService" and node.attrib.get("{http://schemas.android.com/apk/res/android}foregroundServiceType") == "specialUse" for node in manifest.iter()))
check("manifest documents the user-initiated capture special-use subtype", any(node.attrib.get("{http://schemas.android.com/apk/res/android}name") == "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" and "Shizuku" in node.attrib.get("{http://schemas.android.com/apk/res/android}value", "") for node in manifest.iter()))
workflow = WORKFLOW_PATH.read_text(encoding="utf-8")
check("GitHub Actions runs Draft Helper validator", "python3 validate_draft_helper.py" in workflow)

csv_path = ROOT / "docs/draft-helper/hero-research.csv"
with csv_path.open(encoding="utf-8", newline="") as handle:
    rows = list(csv.DictReader(handle))
check("auditable hero research CSV has 133 complete rows", len(rows) == 133 and len({r["hero"] for r in rows}) == 133)
check("CSV includes tactical and source signals", bool(rows) and all(k in rows[0] for k in ("teamfight", "engage", "peel", "id_picks", "ph_bans", "ranked_win_rate")))

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(f"{'PASS' if ok else 'FAIL'}: {name}")
print(f"\n{len(checks)-len(failed)}/{len(checks)} checks passed")
if failed:
    sys.exit(1)
