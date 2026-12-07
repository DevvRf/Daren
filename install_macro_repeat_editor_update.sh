#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$PWD"
if [[ ! -f "$PROJECT_ROOT/settings.gradle.kts" ]]; then
  if [[ -f "$SCRIPT_DIR/settings.gradle.kts" ]]; then
    PROJECT_ROOT="$SCRIPT_DIR"
  else
    echo "ERROR: Jalankan installer dari root project Game Suite (folder yang berisi settings.gradle.kts)."
    exit 1
  fi
fi

PATCH_ROOT="$SCRIPT_DIR/patches"
if [[ ! -d "$PATCH_ROOT" ]]; then
  echo "ERROR: Folder patches tidak ditemukan: $PATCH_ROOT"
  exit 1
fi

FILES=(
  "app/src/main/java/com/gamespace/app/MacroModels.kt"
  "app/src/main/java/com/gamespace/app/MacroShizukuClient.kt"
  "app/src/main/java/com/gamespace/app/MacroShellEngine.kt"
  "app/src/main/java/com/gamespace/app/MacroTriggerOverlay.kt"
)
STAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP_ROOT="$PROJECT_ROOT/backups_macro_repeat_editor_$STAMP"

for REL in "${FILES[@]}"; do
  SRC="$PATCH_ROOT/$REL"
  DST="$PROJECT_ROOT/$REL"
  if [[ ! -f "$SRC" ]]; then
    echo "ERROR: File patch tidak ditemukan: $SRC"
    exit 1
  fi
  if [[ ! -f "$DST" ]]; then
    echo "ERROR: File source project tidak ditemukan: $DST"
    exit 1
  fi
  SRC_REAL="$(readlink -f "$SRC")"
  DST_REAL="$(readlink -f "$DST")"
  if [[ "$SRC_REAL" == "$DST_REAL" ]]; then
    echo "ERROR: Source patch dan target adalah file yang sama: $REL"
    exit 1
  fi
  mkdir -p "$BACKUP_ROOT/$(dirname "$REL")" "$(dirname "$DST")"
  cp -p "$DST" "$BACKUP_ROOT/$REL"
  install -m 0644 "$SRC" "$DST"
  echo "PATCHED: $REL"
done

python3 - "$PROJECT_ROOT" <<'PY'
from pathlib import Path
import re
import sys
root = Path(sys.argv[1])
checks = {
    "MacroModels.kt": root / "app/src/main/java/com/gamespace/app/MacroModels.kt",
    "MacroShizukuClient.kt": root / "app/src/main/java/com/gamespace/app/MacroShizukuClient.kt",
    "MacroShellEngine.kt": root / "app/src/main/java/com/gamespace/app/MacroShellEngine.kt",
    "MacroTriggerOverlay.kt": root / "app/src/main/java/com/gamespace/app/MacroTriggerOverlay.kt",
}
for name, path in checks.items():
    if not path.is_file():
        raise SystemExit(f"FAIL: {name} tidak ditemukan")
models = checks["MacroModels.kt"].read_text()
client = checks["MacroShizukuClient.kt"].read_text()
engine = checks["MacroShellEngine.kt"].read_text()
overlay = checks["MacroTriggerOverlay.kt"].read_text()
client_code = "\n".join(line.split("//", 1)[0] for line in client.splitlines())
assert not re.search(r"\.isAlive\b|\bexitValue\s*\(", client_code), "MacroShizukuClient masih memanggil isAlive/exitValue"
assert "repeatPressDurationMs: Int = 40" in models, "Default Repeat duration belum benar"
assert "repeatPressDurationMs.coerceIn(30, safeRepeatDurationMax)" in models, "Sanitasi Repeat lama belum terpasang"
assert "repeatFailures[triggerId]" in engine, "Pelaporan error Repeat belum terpasang"
assert "INJECT_MODE_WAIT_FOR_RESULT = 1" in engine, "Mode injeksi WAIT_FOR_RESULT belum terpasang"
assert "private fun minimizeEditor()" in overlay, "Tombol minimize editor belum terpasang"
assert 'getSharedPreferences("gamesuite_floating_panel"' in overlay, "Preferensi Theme Studio belum terhubung"
assert "shape = GradientDrawable.OVAL" in overlay and 'text = ""' in overlay, "Bubble Trigger polos bulat belum terpasang"
print("PASS: Validasi patch Macro selesai.")
PY

if [[ -d "$PROJECT_ROOT/.git" ]]; then
  git -C "$PROJECT_ROOT" diff --check
  echo "PASS: git diff --check"
fi

echo
echo "Selesai. Backup source lama: $BACKUP_ROOT"
echo "Belum build APK atau push GitHub."
