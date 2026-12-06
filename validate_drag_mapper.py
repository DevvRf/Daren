#!/usr/bin/env python3
from pathlib import Path
import sys

root = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parent
src = root / "app/src/main/java/com/gamespace/app"
old = [
    "DragSettings.kt", "DragBubbleOverlay.kt", "DragEditorOverlay.kt",
    "DragInputController.kt", "DragShellEngine.kt", "DragShellMain.kt",
    "DragShizukuClient.kt", "TouchscreenInputMonitor.kt",
]
new = [
    "DragMappingModels.kt", "DragRuntimeEngine.kt", "DragRuntimeMain.kt",
    "DragRuntimeClient.kt", "DragMappingOverlay.kt", "DragStudioOverlay.kt",
]
missing_old = [name for name in old if (src / name).exists()]
missing_new = [name for name in new if not (src / name).is_file()]
legacy_names = [name[:-3] for name in old]
references = []
for path in (root / "app/src/main").rglob("*"):
    if path.is_file() and path.suffix in {".kt", ".java", ".xml"}:
        text = path.read_text(errors="ignore")
        for name in legacy_names:
            if name in text:
                references.append(f"{path.relative_to(root)}: {name}")
if missing_old or missing_new or references:
    print("FAIL")
    if missing_old: print("Old Drag files still present:", ", ".join(missing_old))
    if missing_new: print("New Drag files missing:", ", ".join(missing_new))
    if references: print("Legacy references:", " | ".join(references))
    raise SystemExit(1)
print("PASS: old Drag active source removed; new Drag Mapper files present; no legacy class references in app/src/main")
