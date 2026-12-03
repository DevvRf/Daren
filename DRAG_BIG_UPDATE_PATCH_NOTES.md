# Game Suite — Big Update 1: Drag Bubble

Patch ini menambahkan satu Drag bubble ke Floating Panel Game Suite.

## Perilaku

- **Quick Tools**: hanya toggle Drag ON/OFF.
- **Advanced Tools**: membuka Drag Editor langsung sebagai overlay di atas game; tidak membuka Activity atau kembali ke halaman utama Game Suite.
- **Editor**: satu bubble bisa dipindahkan, dengan pengaturan kecepatan Drag (5–100%), ukuran lingkaran (48–180 dp), dan opacity (0–100%).
- **Save**: menyimpan pengaturan dan posisi. Dalam mode normal bubble terkunci dan hanya area lingkarannya yang menerima sentuhan.
- **Cancel**: membatalkan perubahan editor dan mengembalikan pengaturan sebelumnya.
- **Overlay lain**: panel Quick Tools/header dan HUD Crosshair/Stats yang aktif disembunyikan sementara selama editor, lalu dipulihkan setelah Save/Cancel.
- **Gesture**: satu swipe vertikal ke atas dipicu oleh sentuhan pengguna pada area bubble. Tidak ada deteksi target atau pelacakan musuh.

## Izin awal

Accessibility ditambahkan ke `PermissionGateActivity` yang dibuka setelah splash screen, bersama izin awal lain. Layar utama hanya dibuka setelah semua akses wajib aktif. Pada peluncuran berikutnya, `SplashActivity` memeriksa status izin sebenarnya dan langsung masuk jika semuanya masih aktif. Jika izin dicabut dari pengaturan Android, gate akan muncul lagi karena fitur yang memerlukannya tidak bisa berjalan tanpa izin tersebut.

Accessibility service ini memakai `canPerformGestures=true` dan `canRetrieveWindowContent=false`; callback event tidak membaca isi layar.

## Cara menerapkan di Termux

Ekstrak isi patch ke direktori project yang sudah ada (jangan hapus folder `.git`):

```sh
cd ~/Daren
 tar -xzf ~/storage/downloads/Daren_Drag_BigUpdate1_patch.tar.gz -C ~/Daren
```

Lalu cek perubahan:

```sh
cd ~/Daren
git diff --check
git status --short
```

Jika Gradle dan Android SDK tersedia di lingkungan build:

```sh
gradle assembleDebug --no-daemon
```

Atau commit dan push ke GitHub agar workflow Actions project menjalankan build.

## Status verifikasi

- Semua file XML di `app/src/main` berhasil diparse.
- Manifest, deklarasi Accessibility service, konfigurasi service, dan ID kontrol pada permission gate telah diperiksa secara statis.
- Kotlin parser check tidak menemukan kesalahan sintaks. Pemeriksaan compile Android penuh belum dapat dijalankan di lingkungan pembuat patch ini karena Android SDK, `android.jar`, Gradle, dan Gradle wrapper tidak tersedia.
- Karena itu, build APK dan uji sentuhan nyata tetap harus dilakukan pada runner Android/GitHub Actions dan perangkat Android. Jangan anggap patch ini sudah lolos build fisik sebelum hasil tersebut diperiksa.
