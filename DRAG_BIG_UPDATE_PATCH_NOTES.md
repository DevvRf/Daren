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

## Input engine (arsitektur terbaru)

Implementasi Accessibility lama sudah diganti. Game Suite tidak lagi mendaftarkan `AccessibilityService`, tidak lagi menampilkan tombol Accessibility di onboarding, dan tidak meminta pengguna mengaktifkan Accessibility untuk Drag.

Drag menggunakan Shizuku UserService yang berjalan dengan identitas shell (UID 2000) saat Shizuku dimulai melalui ADB/Wireless debugging. UserService memanggil Android platform command `/system/bin/input touchscreen swipe` menggunakan argumen numerik langsung. Satu sentuhan pengguna pada bubble mengirim satu swipe vertikal ke atas.

Shizuku tetap harus berjalan dan pengguna harus memberikan izin Game Suite dari aplikasi Shizuku. Izin overlay tetap diperlukan untuk menampilkan bubble.

## Cara menerapkan di Termux

Ekstrak isi patch ke direktori project yang sudah ada (jangan hapus folder `.git`):

```sh
cd ~/Daren
tar -xzf ~/storage/downloads/Daren-Drag-Shizuku-patch.tar.gz -C ~/Daren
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
- Manifest dan permission gate telah diperiksa; tidak ada lagi deklarasi Accessibility service atau referensi runtime Drag Accessibility.
- Signature AIDL baru dicocokkan dengan implementasi `UserServiceImpl`.
- Pemeriksaan compile Android penuh belum dapat dijalankan di lingkungan pembuat patch ini karena Gradle/Gradle wrapper JAR dan Android SDK tidak tersedia.
- Karena itu, build APK dan uji sentuhan nyata tetap harus dilakukan pada runner Android/GitHub Actions dan perangkat Android. Jangan anggap patch ini sudah lolos build fisik sebelum hasil tersebut diperiksa.
