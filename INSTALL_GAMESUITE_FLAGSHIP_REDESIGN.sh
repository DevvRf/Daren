#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

TARGET="${1:-$HOME/Daren}"
SOURCE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [ ! -f "$TARGET/app/build.gradle.kts" ] || ! grep -q 'applicationId = "com.gamespace.app"' "$TARGET/app/build.gradle.kts"; then
    echo "ERROR: Target bukan project Game Suite (com.gamespace.app): $TARGET" >&2
    exit 1
fi
if [ ! -f "$SOURCE_DIR/validate_floating_panel_flagship.py" ] || [ ! -f "$SOURCE_DIR/app/src/main/java/com/gamespace/app/FloatingControlBubble.kt" ]; then
    echo "ERROR: Folder source update tidak lengkap: $SOURCE_DIR" >&2
    exit 1
fi

STAMP="$(date +%Y%m%d_%H%M%S)"
if [ -d /sdcard/Download ]; then
    BACKUP_FILE="/sdcard/Download/GameSuite-before-Flagship-Redesign-${STAMP}.tar.gz"
else
    BACKUP_FILE="$HOME/GameSuite-before-Flagship-Redesign-${STAMP}.tar.gz"
fi

echo "[1/5] Membuat backup source lama..."
tar -czf "$BACKUP_FILE" \
    --exclude='./.git' --exclude='./.gradle' --exclude='*/build' \
    -C "$TARGET" .
echo "Backup: $BACKUP_FILE"

echo "[2/5] Memasang source flagship..."
cp -a "$SOURCE_DIR/." "$TARGET/"

# Remove any obsolete implementation files left behind by an overlay/unzip install.
find "$TARGET/app/src/main/java/com/gamespace/app" -maxdepth 1 -type f -iname 'drag*.kt' -delete
find "$TARGET/app/src/main/cpp" -maxdepth 1 -type f -iname '*drag*' -delete
rm -f "$TARGET/validate_drag_zone.py" \
      "$TARGET/README-DRAG-ZONE-UPDATE.md" \
      "$TARGET/DEDICATED_DRAG_ENGINE_NOTES.md" \
      "$TARGET/DRAG_ZONE_IMPLEMENTATION_NOTES.md" \
      "$TARGET/gamesuite_macro_trigger_rebuild_legacy.patch"
rm -rf "$TARGET/patches"

echo "[3/5] Menjalankan validasi source..."
cd "$TARGET"
if command -v python3 >/dev/null 2>&1; then
    python3 validate_floating_panel_flagship.py
    python3 validate_sensitivity_module.py
    python3 validate_shizuku_integration.py
    python3 validate_gamesuite_flagship_update.py
else
    echo "WARNING: Python 3 belum terpasang; validasi source akan dijalankan oleh GitHub Actions."
fi

echo "[4/5] Memeriksa whitespace dan menampilkan perubahan..."
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    git diff --check
    git status --short
else
    echo "WARNING: Folder target tidak memiliki metadata Git; source sudah dipasang, tetapi tidak dapat menampilkan git status."
fi

echo "[5/5] Selesai. Belum ada commit atau push yang dilakukan."
echo "Backup: $BACKUP_FILE"
echo "Lanjutkan review, stage, commit, lalu push dengan: git push origin main"
