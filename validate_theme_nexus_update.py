from pathlib import Path

ROOT = Path(__file__).resolve().parent
JAVA = ROOT / "app/src/main/java/com/gamespace/app"

theme = (JAVA / "GameSuiteTheme.kt").read_text()
bubble = (JAVA / "FloatingControlBubble.kt").read_text()
nexus = (JAVA / "NexusOverlay.kt").read_text()
engine = (JAVA / "NexusShellEngine.kt").read_text()

checks = {
    "Session Control picker is a compact centered dialog": (
        "setLayout(dialogWidth, dialogHeight)" in theme
        and "dp(590)" in theme
        and "MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT" not in theme
    ),
    "Theme Studio has 24 curated colors grouped into spectrum families": (
        'Accent("TITANIUM"' in theme
        and "07 · CHROME / METAL" in theme
        and len([x for x in theme.splitlines() if "Accent(" in x and "#" in x]) >= 24
    ),
    "Floating Panel Theme Studio uses grouped swatch grids and an active profile preview": (
        "groupBy { it.family }" in bubble
        and "GridLayout(context)" in bubble
        and "ACTIVE COLOR PROFILE" in bubble
        and "CURATED PALETTE" in bubble
    ),
    "Tapping a Nexus edit bubble opens its individual editor": (
        "showBubbleSettings(key)" in nexus
        and "if (event.actionMasked == MotionEvent.ACTION_UP && !moved)" in nexus
    ),
    "Trigger and Target settings are configured separately": (
        "NX CORE  /  TRIGGER SETTINGS" in nexus
        and "TARGET  /" in nexus
        and "Opacity Trigger" in nexus
        and "Opacity Bubble" in nexus
    ),
    "Bubble editor exposes opacity, size, and target delay in milliseconds": (
        'seekRangeLine("Ukuran Bubble"' in nexus
        and 'seekLine("Delay Sebelum Aksi"' in nexus
    ),
    "Slide bubble editor exposes direction, distance, and duration": (
        "SLIDE VECTOR" in nexus
        and 'seekRangeLine("Jarak Slide"' in nexus
        and 'seekRangeLine("Durasi Slide"' in nexus
    ),
    "Nexus Trigger Software matches the active Library game session": (
        "selectedTriggerPackage != gamePackage" in nexus
    ),
    "Active numbered Target markers remain passive; the NX core fires the sequence": (
        "FLAG_NOT_TOUCHABLE" in nexus
        and "bubble.setOnClickListener { fireSequence() }" in nexus
    ),
    "Nexus gives each injected touch a release-settling gap": (
        "INTER_TARGET_GAP_MS" in engine
        and "TAP_HOLD_MS = 52" in (JAVA / "NexusModels.kt").read_text()
        and "INTER_TARGET_GAP_MS = 48" in (JAVA / "NexusModels.kt").read_text()
    ),
}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + name)
if failed:
    raise SystemExit(f"{len(failed)}/{len(checks)} Theme Studio and Nexus checks failed")
print(f"\nPASS: all {len(checks)} Theme Studio and Nexus checks")
