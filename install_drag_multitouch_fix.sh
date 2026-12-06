#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="${1:-$HOME/Daren}"
APP_SRC="$PROJECT_ROOT/app/src/main/java/com/gamespace/app"

if [[ ! -d "$APP_SRC" ]]; then
  echo "ERROR: folder source Game Suite tidak ditemukan: $APP_SRC" >&2
  echo "Jalankan script dengan argumen path project, contoh: bash $0 \"$HOME/Daren\"" >&2
  exit 1
fi

FILES=(
  "app/src/main/java/com/gamespace/app/DragBubbleOverlay.kt"
  "app/src/main/java/com/gamespace/app/TouchscreenInputMonitor.kt"
  "app/src/main/java/com/gamespace/app/DragShellEngine.kt"
  "validate_drag_v3.py"
  "validate_drag_multitouch_fix.py"
  "DRAG_V2_V4_FIX_NOTES.md"
  "README-DRAG-MULTITOUCH-FIX.md"
  "install_drag_multitouch_fix.sh"
)

for rel in "${FILES[@]}"; do
  if [[ ! -f "$SCRIPT_DIR/$rel" ]]; then
    echo "ERROR: file patch hilang: $SCRIPT_DIR/$rel" >&2
    exit 1
  fi
done

STAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP_DIR="$PROJECT_ROOT/backups_drag_multitouch_$STAMP"
mkdir -p "$BACKUP_DIR"

for rel in "${FILES[@]}"; do
  dest="$PROJECT_ROOT/$rel"
  mkdir -p "$(dirname "$dest")"
  if [[ -f "$dest" ]]; then
    backup="$BACKUP_DIR/$rel"
    mkdir -p "$(dirname "$backup")"
    cp -p "$dest" "$backup"
  fi
  cp "$SCRIPT_DIR/$rel" "$dest"
done

chmod +x "$PROJECT_ROOT/install_drag_multitouch_fix.sh"

if command -v python3 >/dev/null 2>&1; then
  echo "== Drag V3 regression checks =="
  python3 "$PROJECT_ROOT/validate_drag_v3.py"
  echo "== Drag multitouch/hold checks =="
  python3 "$PROJECT_ROOT/validate_drag_multitouch_fix.py"
else
  echo "WARNING: python3 tidak ditemukan; jalankan validator manual setelah memasang Python." >&2
fi

echo
echo "Patch Drag berhasil disalin ke: $PROJECT_ROOT"
echo "Backup source lama: $BACKUP_DIR"
echo "Berikutnya periksa git diff --check dan git status --short sebelum commit/push."
