# Instalasi Game Suite V2 — Drag Multi-touch Fix

Paket ini adalah **patch source**, bukan APK. Terapkan ke source project aktif `~/Daren`, lalu push agar GitHub Actions membangun APK.

## 1. Ekstrak paket

```bash
mkdir -p /sdcard/Download/GameSuite-Drag-MultiTouch-Fix
tar -xzf /sdcard/Download/GameSuite-V2-Drag-MultiTouch-Fix-20261206.tar.gz \
  -C /sdcard/Download/GameSuite-Drag-MultiTouch-Fix
```

## 2. Pasang patch

```bash
cd ~/Daren
bash /sdcard/Download/GameSuite-Drag-MultiTouch-Fix/install_drag_multitouch_fix.sh "$HOME/Daren"
```

Script membuat backup tiga file Kotlin yang diganti di `~/Daren/backups_drag_multitouch_<timestamp>/`, lalu menyalin patch dan menjalankan validator.

## 3. Periksa perubahan

```bash
cd ~/Daren
python3 validate_drag_v3.py
python3 validate_drag_multitouch_fix.py
git diff --check
git status --short
git diff --stat
```

Validator yang diharapkan: **26/26** dan **10/10**.

## 4. Commit dan push

Hanya stage file yang memang bagian dari patch supaya perubahan lokal lain tidak ikut:

```bash
cd ~/Daren
git add \
  app/src/main/java/com/gamespace/app/DragBubbleOverlay.kt \
  app/src/main/java/com/gamespace/app/TouchscreenInputMonitor.kt \
  app/src/main/java/com/gamespace/app/DragShellEngine.kt \
  validate_drag_v3.py \
  validate_drag_multitouch_fix.py \
  DRAG_V2_V4_FIX_NOTES.md \
  README-DRAG-MULTITOUCH-FIX.md \
  install_drag_multitouch_fix.sh
git commit -m "Fix Drag multitouch and hold reliability"
git push origin main
```

Setelah push, buka tab GitHub Actions untuk memeriksa hasil workflow. Gunakan APK dari run yang commit-nya cocok dengan commit patch ini.

## 5. Pengujian di Redmi 10

1. Aktifkan Shizuku dan Drag seperti biasa.
2. Tahan bubble Drag terlebih dahulu (jadikan kontak pertama).
3. Dengan jari kedua, operasikan joystick dan arahkan kamera.
4. Lepaskan jari pemicu Drag sementara jari kedua masih menyentuh layar.
5. Pastikan Drag berhenti saat jari bubble dilepas, bukan menunggu semua jari terangkat.
6. Ulangi aktivasi beberapa kali berurutan untuk memeriksa bug pola berhasil/gagal selang-seling.
7. Tahan lebih lama dari 3 detik untuk memeriksa bahwa sesi tidak mati sendiri.

Pada perangkat multitouch, patch ini menganggap sentuhan pertama yang memulai bubble memakai slot 0. Karena itu urutan tesnya: tahan bubble dulu, baru sentuh joystick/kamera dengan jari lain. Jika kamu menekan joystick lebih dulu sebelum bubble, pemetaan slot tersebut belum dijamin. Jika hasil slot touchscreen di Redmi berbeda dari asumsi slot 0, kirim log `GameSuiteDrag` dan hasil `getevent` yang relevan (jangan sertakan data pribadi). Build Gradle penuh dan pengujian perangkat belum dilakukan dari lingkungan pembuatan patch ini.
