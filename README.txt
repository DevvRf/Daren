GAME SUITE - MACRO SHIZUKU PROCESS FIX

Root cause:
ShizukuRemoteProcess.isAlive memanggil exitValue(). Pada implementasi Shizuku yang digunakan,
exitValue() melempar IllegalArgumentException("process hasn't exited") saat proses masih berjalan.
Karena itu MacroShizukuClient.stopAll() crash ketika memeriksa process?.isAlive.

Fix:
- Tidak lagi memanggil Process.isAlive atau exitValue pada ShizukuRemoteProcess.
- Kanal RPC (process/writer/responses) dipakai sebagai indikator handle lokal yang tersedia.
- Jika proses remote sudah mati, kegagalan write/read ditangani oleh request() dan handle stale dibersihkan.
- stopAll() menangkap Throwable agar cleanup tidak menjatuhkan OverlayService.
- shutdown() mengirim shutdown secara best-effort tanpa memanggil isAlive.
- Tidak mengubah Macro mode, trigger/target, atau Shizuku transport.

Install dari root repository:
  tar -xzf /sdcard/Download/GameSuite-Macro-Shizuku-Process-Fix.tar.gz
  bash install_macro_shizuku_process_fix.sh

Installer membuat backup MacroShizukuClient.kt sebelum menggantinya.
Build dan uji pada perangkat diperlukan; patch ini belum diuji pada perangkat fisik.
