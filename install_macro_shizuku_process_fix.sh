#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PKG="$ROOT/app/src/main/java/com/gamespace/app"
TARGET="$PKG/MacroShizukuClient.kt"
SOURCE="$ROOT/app/src/main/java/com/gamespace/app/MacroShizukuClient.kt"
if [[ ! -f "$ROOT/app/build.gradle.kts" || ! -f "$TARGET" ]]; then
  echo "ERROR: Jalankan dari root project Game Suite (folder yang berisi app/build.gradle.kts dan MacroShizukuClient.kt)."
  exit 1
fi
STAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP="$ROOT/backups_macro_shizuku_process_fix_$STAMP"
mkdir -p "$BACKUP"
cp -p "$TARGET" "$BACKUP/MacroShizukuClient.kt"
cp "$SOURCE" "$TARGET"
python3 - "$TARGET" <<'PYVALIDATE'
from pathlib import Path
import re, sys
source = Path(sys.argv[1]).read_text()
code = "\n".join(line.split("//", 1)[0] for line in source.splitlines())
if re.search(r"\.isAlive\b|\bexitValue\s*\(", code):
    raise SystemExit("ERROR: Masih ada pemanggilan status proses yang tidak aman.")
if "ShizukuRemoteProcess.isAlive delegates to exitValue" not in source:
    raise SystemExit("ERROR: Penanda patch tidak ditemukan.")
PYVALIDATE
echo "PASS: Semua pemanggilan Process.isAlive/exitValue di MacroShizukuClient dihapus."
echo "Backup: $BACKUP"
echo "Lanjut build dan uji Macro Editor serta Floating Panel."
