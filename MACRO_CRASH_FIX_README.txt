GAME SUITE — MACRO EDITOR CRASH + FLOATING PANEL RECOVERY FIX

File yang diperbarui:
- OverlayService.kt
- MacroTriggerOverlay.kt
- FloatingControlBubble.kt

Perbaikan:
1. Macro Editor menangani kegagalan layout/WindowManager saat dibuka agar exception tidak menjatuhkan OverlayService.
2. Semua jalur gagal saat membuka editor mengembalikan status editor dan memulihkan Floating Panel.
3. Pemulihan Floating Panel dibuat idempotent dan mencoba memasang kembali edge indicator setelah 350 ms dan 1000 ms bila WindowManager sempat menolak addView.
4. Kegagalan runtimeInfo Shizuku ditangani dan ditampilkan sebagai pesan, bukan membiarkan worker mati tanpa pemulihan UI.
5. Perilaku empat mode Trigger/Target tidak diubah oleh patch ini.

PEMASANGAN TERMUX
1. Simpan GameSuite-Macro-Crash-Fix.tar.gz di Download.
2. Jalankan:

cd ~/Daren
tar -xzf /sdcard/Download/GameSuite-Macro-Crash-Fix.tar.gz
bash install_macro_crash_fix.sh

3. Build dan tes APK. Patch ini belum diuji pada perangkat fisik; mohon cek logcat bila crash masih terjadi.
4. Jika tes lolos:

git status
git add -A
git commit -m "Fix macro editor crash and floating panel recovery"
git push origin main

Installer membuat backup tiga source lama di folder backups_macro_crash_fix_<timestamp>.
