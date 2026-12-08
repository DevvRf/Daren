#!/usr/bin/env python3
"""Static regression checks for Draft Helper visual recognition and hero profiles."""
from pathlib import Path
import csv, re, sys, xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parent
errors, checks = [], []
def check(name, condition, detail=''):
    checks.append((name, bool(condition), detail))
    if not condition: errors.append(name)

activity = (ROOT/'app/src/main/java/com/gamespace/app/DraftHelperActivity.kt').read_text()
vision = (ROOT/'app/src/main/java/com/gamespace/app/DraftVisionEngine.kt').read_text()
profiles_kt = (ROOT/'app/src/main/java/com/gamespace/app/DraftHeroProfiles.kt').read_text()
portrait = (ROOT/'app/src/main/java/com/gamespace/app/DraftHeroPortraitRepository.kt').read_text()
adapter = (ROOT/'app/src/main/java/com/gamespace/app/DraftHeroSuggestionAdapter.kt').read_text()
manifest = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
gradle = (ROOT/'app/build.gradle.kts').read_text()
db = (ROOT/'app/src/main/java/com/gamespace/app/DraftHeroDatabase.kt').read_text()
analyzer = (ROOT/'app/src/main/java/com/gamespace/app/DraftAnalyzer.kt').read_text()
research = (ROOT/'DRAFT_HELPER_RESEARCH.md').read_text()
doc = (ROOT/'DRAFT_HELPER_VISION_IMPLEMENTATION.md').read_text()

names_block = re.search(r'private val names = """(.*?)"""', db, re.S)
names = [n.strip() for n in names_block.group(1).strip().split('|') if n.strip()] if names_block else []
with (ROOT/'app/src/main/assets/draft_hero_profiles.tsv').open(newline='', encoding='utf-8') as f:
    rows = list(csv.DictReader(f, delimiter='\t'))
required = ['id','name','title','roles','lanes','specialties','damage_type','attack_type','region']
check('133 unique scoring heroes', len(names) == 133 and len(set(names)) == 133, str(len(names)))
check('133 complete unique profile rows', len(rows) == 133 and len({r['name'] for r in rows}) == 133 and len({r['id'] for r in rows}) == 133, str(len(rows)))
check('Profile rows cover exact scoring roster', {r['name'] for r in rows} == set(names))
lane_match = re.search(r'private val lanes = mapOf\((.*?)\n    \)', db, re.S)
expected_lanes = {name: set(value.split(',')) for name, value in re.findall(r'"([^"]+)" to "([A-Z,]+)"', lane_match.group(1) if lane_match else '')}
profile_lanes = {r['name']: {lane.strip() for lane in r['lanes'].split(',')} for r in rows}
check('Profile lane data matches the scoring roster lane eligibility', profile_lanes == expected_lanes)

lane_block = re.search(r'private val lanes = mapOf\((.*?)\n    \)', db, re.S)
scoring_lanes = {name: set(value.split(',')) for name, value in re.findall(r'\"([^\"]+)\" to \"([A-Z,]+)\"', lane_block.group(1), re.M)} if lane_block else {}
check('Every profile lane matches the actual Draft Analyzer lane eligibility', all(set(r['lanes'].split(',')) == scoring_lanes.get(r['name']) for r in rows))
check('All profile fields populated', all(all(r.get(k,'').strip() for k in required) for r in rows))
check('Profile loader validates roster and duplicate IDs', 'loaded.size == 133' in profiles_kt and 'distinct().size == loaded.size' in profiles_kt and 'roster do not match' in profiles_kt)
check('Profile metadata is bundled offline', 'assets.open("draft_hero_profiles.tsv")' in profiles_kt)
check('ONNX Runtime dependency', 'com.microsoft.onnxruntime:onnxruntime-android:1.20.0' in gradle)
check('Quantized MLBB vision model endpoint', 'hero_student_int8.onnx' in vision)
check('Companion labels, visual index and metadata downloaded', all(x in vision for x in ['hero_student_labels.json','hero_student_db.npz','hero_student_meta.json']))
check('Model download bounded and cached privately', 'MAX_MODEL_BYTES' in vision and 'context.filesDir' in vision and 'total > maxBytes' in vision)
check('Inference uses CPU ONNX session with valid optimization enum', 'setIntraOpNumThreads(2)' in vision and 'OptLevel.ALL_OPT' in vision)
check('Ten draft slots scanned on both sides', 'ArrayList<Triple<String, Int, Rect>>(10)' in vision and '"ALLY" to 0.075f' in vision and '"ENEMY" to 0.925f' in vision)
check('Five-signal OOD rejection gates', all(x in vision for x in ['confidence < 0.52f','margin < 0.30f','protoCos < 0.27f','dbTop1 < 0.885f','entropy > 2.75']))
check('Unknown and unsupported roster heroes rejected', 'EMPTY_OR_UNKNOWN' in vision and 'hero_not_in_current_133_hero_database' in vision)
check('Screenshot routed to ONNX engine off UI thread', 'visionExecutor.execute' in activity and 'DraftVisionEngine.analyze' in activity)
check('Accepted results require user team confirmation', 'accepted' in activity and '+ BLUE' in activity and '+ RED' in activity)
check('Portraits use Moonton GMS catalog and private cache', 'api.gms.moontontech.com' in portrait and 'context.cacheDir' in portrait)
check('Hero suggestion rows show profile and portrait', 'DraftHeroSuggestionAdapter' in activity and 'DraftHeroPortraitRepository.load' in adapter and 'profile.title' in adapter)
check('Selected hero opens full profile with six axes and both MPL league samples', 'showHeroProfile(profile)' in activity and 'SIX-AXIS HERO RADAR' in activity and 'proLine(\"MPL ID\"' in activity and 'proLine(\"MPL PH\"' in activity)
check('Landscape supports wide Redmi capture', 'in 1.45f..2.35f' in vision)
check('Model download uses verified artifact and bounded release mirrors for metadata', 'hero_student_int8.onnx' in vision and 'releases/download/v1.1.0' in vision and 'total > maxBytes' in vision and 'GitHub v1.1.0 release is FP32 and must never be used' in vision)
check('ONNX session is released only after inference worker stops', 'fun release()' in vision and 'awaitTermination(200' in activity)
check('Shizuku capture path remains separate and intact', 'newProcess' in (ROOT/'app/src/main/java/com/gamespace/app/DraftCaptureService.kt').read_text())
check('No MediaProjection or Accessibility added', 'MediaProjection' not in vision and 'AccessibilityService' not in vision)
check('MPL weighting unchanged', 'id * 0.325 + ph * 0.325' in analyzer and '32.5%' in research)
check('Draft scoring formula retains MPL 65% plus remaining 35%', 'id * 0.325 + ph * 0.325 + ranked * 0.10 + patch * 0.10 + fit * 0.10 + counter * 0.05' in analyzer)
check('Manifest contains exactly one DraftHelperActivity', sum(1 for e in manifest.iter('activity') if e.attrib.get('{http://schemas.android.com/apk/res/android}name') == '.DraftHelperActivity') == 1)
check('Document states slot-layout calibration limitation', 'must still be validated' in doc and 'not an unrestricted whole-screen object detector' in doc)

for name, ok, detail in checks:
    print(('PASS' if ok else 'FAIL') + ' ' + name + (f' ({detail})' if detail else ''))
print(f'RESULT {len(checks)-len(errors)}/{len(checks)}')
sys.exit(1 if errors else 0)
