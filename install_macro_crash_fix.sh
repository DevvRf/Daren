#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PKG="$ROOT/app/src/main/java/com/gamespace/app"
FILES=(OverlayService.kt MacroTriggerOverlay.kt FloatingControlBubble.kt)
if [[ ! -f "$ROOT/app/build.gradle.kts" || ! -d "$PKG" ]]; then
  echo "ERROR: Jalankan dari root project Game Suite (folder yang berisi app/build.gradle.kts)."
  exit 1
fi
STAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP="$ROOT/backups_macro_crash_fix_$STAMP"
mkdir -p "$BACKUP"
for file in "${FILES[@]}"; do
  if [[ ! -f "$PKG/$file" ]]; then
    echo "ERROR: File source tidak ditemukan: $PKG/$file"
    exit 1
  fi
  cp -p "$PKG/$file" "$BACKUP/$file"
done
python3 - <<'PY'
from pathlib import Path
root=Path('.')
base=root/'app/src/main/java/com/gamespace/app'
checks={
 'OverlayService.kt': ['Macro Editor gagal dibuka:', 'controlBubble.restoreAfterMacroEdit()'],
 'MacroTriggerOverlay.kt': ['private fun failEditorOpen(error: Throwable)', 'onEditorClosed(false)'],
 'FloatingControlBubble.kt': ['Recovery is intentionally idempotent', '}, 1000L)'],
}
for name, needles in checks.items():
    text=(base/name).read_text()
    missing=[needle for needle in needles if needle not in text]
    if missing:
        raise SystemExit(f'ERROR: {name} belum berisi patch lengkap: {missing}')
print('PASS: Macro crash recovery dan Floating Panel recovery terpasang.')
PY
printf '\nBackup source sebelumnya: %s\n' "$BACKUP"
printf 'Selesai. Lanjut build dan uji di perangkat.\n'
