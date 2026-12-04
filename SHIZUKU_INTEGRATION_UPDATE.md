# Game Suite — Shizuku (versi sederhana)

Fitur **Drag dihapus** dan Shizuku dikembalikan ke alur sederhana:

1. Aktifkan Shizuku (Wireless debugging / root).
2. Tekan **Aktifkan Shizuku** di Game Suite, lalu **Allow**.
3. Selesai. Status `READY` = Binder Shizuku hidup + izin Game Suite diberikan.

## Perubahan teknis

- Tidak ada `UserService`, AIDL, atau proses terpisah lagi (penyebab error "tidak mengirim Binder dalam 35 detik").
- Perintah shell (`ShizukuManager.exec`) berjalan lewat `Shizuku.newProcess` (reflection, method private di API 13),
  timeout 5 detik, output dibatasi 64 KiB.
- Dihapus: `UserServiceImpl`, `IUserService.aidl`, `RawTouchscreenMonitor`, `UniversalDrag*`, kode drag di
  `OverlayService`, `FloatingControlBubble`, `AccessManager`.
- API lama (`ensureServiceBound`, `rebindUserService`, `awaitServiceReady`, `execWhenReady`) dipertahankan
  sebagai pembungkus supaya layar lain tidak berubah.

## Verifikasi

`python validate_shizuku_integration.py` (cek source saja). Build Gradle dan tes di HP tetap diperlukan.
