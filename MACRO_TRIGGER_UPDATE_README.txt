GAME SUITE — MACRO TRIGGER → TARGET
===================================

PERUBAHAN UTAMA
---------------
Macro lama diganti total. Tidak ada lagi fitur recorder, playback, Macro Library,
repeat count, loop delay, pause/resume playback, maupun pencatatan getevent.

Macro baru adalah sistem pemetaan sentuhan:
- Trigger: tombol virtual yang disentuh/ditekan pemain.
- Target: koordinat tombol game yang akan disentuh otomatis oleh sistem.
- Maksimal 2 Trigger per profil/game.
- Posisi, ukuran, visibilitas, mode, dan pengaturan setiap Trigger disimpan per game.
- Tidak ada Premium, tier, atau pembatasan fitur.
- Tidak memakai root, libsu, AIDL, UserService, atau Accessibility Service.

EMPAT MODE
----------
1. TAP
   Sekali tap ke Target saat Trigger disentuh. Durasi tekan dapat diatur.

2. ULANG
   Mengirim tap berulang ke Target selama Trigger ditahan. Begitu jari dilepas,
   pengulangan dihentikan dan sentuhan yang sedang berlangsung dilepas.
   Interval dan durasi tekan dapat diatur masing-masing.

3. DOBEL
   Mengirim dua tap ke Target dengan jeda antar-tap yang dapat diatur.
   Durasi tekan juga dapat diatur.

4. LEPAS
   Mengirim satu tap ke Target setelah jari dilepas dari Trigger. Dapat diatur
   waktu tunda setelah lepas dan durasi tekan.

ALUR PAKAI
----------
1. Jalankan game melalui Library agar profil game aktif.
2. Aktifkan Macro dari Quick Toggles.
3. Buka Advanced Tools > Macro Trigger > OPEN TRIGGER EDITOR.
4. Tekan TAMBAH TRIGGER.
5. Geser lingkaran Trigger ke posisi yang nyaman, misalnya dekat tombol scope.
6. Pilih Trigger tersebut, lalu tekan PASANG TARGET.
7. Ketuk tombol game yang ingin dijalankan otomatis, misalnya tombol tembak.
8. Buka ikon ⚙ pada Trigger, pilih TAP / ULANG / DOBEL / LEPAS, dan atur waktunya.
9. Tekan SIMPAN (✓). Floating Panel akan dipulihkan setelah editor ditutup.
10. Saat Macro ON, tekan/ tahan Trigger yang muncul di atas game.

CONTOH
------
Letakkan Target di atas tombol tembak dan Trigger di dekat tombol scope.
Atur Trigger ke ULANG. Saat pemain menahan Trigger dekat scope, Game Suite
mengetuk Target tembak berulang kali. Ketika jari dilepas, pengulangan berhenti.

PERSYARATAN RUNTIME
-------------------
- Android 8.0+ (minSdk project saat ini adalah API 26).
- Izin tampil di atas aplikasi (Draw over other apps).
- Shizuku berjalan melalui Wireless Debugging/ADB shell dan izin Game Suite
  sudah diberikan.
- Runtime memeriksa UID 2000. Macro menolak proses selain ADB shell; root/libsu
  sengaja tidak digunakan.
- Izin injection sentuhan ditentukan oleh firmware Android. Bila firmware
  menolak InputManager.injectInputEvent, runtime akan menampilkan error dan
  Macro tidak akan bisa mengirim sentuhan pada firmware tersebut.

PEMBERSIHAN MACRO LAMA
----------------------
Installer menghapus MacroUserService.kt, direktori AIDL lama, dan ikon notifikasi
recording. Saat aplikasi menggunakan MacroStore baru pertama kali, data preferensi
Macro lama dibersihkan (status Quick Toggle enabled_* dipertahankan) dan folder
files/macro_library lama dihapus.

BUILD & VALIDASI
----------------
Jalankan validator project:
  python3 validate_shizuku_integration.py

Build debug jika Gradle dan Android SDK sudah tersedia:
  gradle clean assembleDebug --no-daemon

CATATAN PEMERIKSAAN PAKET
-------------------------
Validasi source-level Shizuku project berhasil. APK tidak dibangun di lingkungan
pembuatan paket ini karena Gradle/Android SDK dan skrip gradlew tidak tersedia
pada arsip source yang diperiksa. Setelah update dipasang, lakukan build dan
uji sentuhan pada perangkat asli sebelum mengandalkan Macro dalam permainan.
