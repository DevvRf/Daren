#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PACKAGE_DIR="$ROOT/app/src/main/java/com/gamespace/app"

if [[ ! -f "$ROOT/app/build.gradle.kts" || ! -d "$PACKAGE_DIR" ]]; then
  echo "ERROR: Jalankan installer ini dari root project Game Suite."
  exit 1
fi

# Pastikan seluruh implementasi Macro recorder lama benar-benar hilang.
rm -f "$PACKAGE_DIR/MacroUserService.kt"
rm -rf "$ROOT/app/src/main/aidl"
rm -f "$ROOT/app/src/main/res/drawable/ic_macro_record_notification.xml"

# Pastikan konfigurasi build tidak mengaktifkan compiler AIDL untuk fitur lama.
if grep -Eq '^[[:space:]]*aidl[[:space:]]*=[[:space:]]*true' "$ROOT/app/build.gradle.kts"; then
  echo "ERROR: app/build.gradle.kts masih mengaktifkan AIDL. Periksa file update."
  exit 1
fi

echo "Macro Trigger → Target berhasil dipasang ke source project."
echo "Macro recorder, file AIDL, dan ikon recording lama telah dibersihkan."
echo "Konfigurasi rekaman lama akan dibersihkan otomatis saat aplikasi pertama kali menjalankan MacroStore versi baru."
