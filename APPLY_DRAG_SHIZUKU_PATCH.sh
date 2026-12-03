#!/data/data/com.termux/files/usr/bin/bash
set -eu

PROJECT_ROOT="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
cd "$PROJECT_ROOT"

if [ ! -f "app/src/main/AndroidManifest.xml" ] || [ ! -d "app/src/main/java/com/gamespace/app" ]; then
  echo "ERROR: Jalankan script ini dari root project Daren yang sudah diekstrak."
  exit 1
fi

# Remove the old Accessibility-based Drag service and its metadata.
rm -f "app/src/main/java/com/gamespace/app/GameSuiteAccessibilityService.kt"
rm -f "app/src/main/res/xml/drag_accessibility_service.xml"

if grep -R -n -E 'BIND_ACCESSIBILITY_SERVICE|GameSuiteAccessibilityService|drag_accessibility_service' \
  app/src/main/AndroidManifest.xml app/src/main/java app/src/main/res 2>/dev/null; then
  echo "ERROR: Masih ditemukan deklarasi/referensi Accessibility Drag. Periksa hasil ekstraksi."
  exit 1
fi

echo "Patch Drag via Shizuku berhasil diterapkan."
echo "Lanjutkan dengan: git diff --check && git status --short"
