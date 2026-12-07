# Game Suite V2 — Drag Zone Update

Patch ini mengganti sistem Drag Mapper Trigger → Target lama dengan **Drag Zone** baru. Drag berjalan melalui sesi RPC Shizuku ketiga yang di-prewarm di Gate, sedangkan event touchscreen tetap diproses oleh satu native touch owner bersama Sensitivity. Macro tidak diubah.

## Perilaku Drag baru

- Strength: 1–100
- Size: 80–500 dp
- Opacity: 0–100%
- Posisi pusat X/Y: 2–98%
- Profil Drag disimpan per game.
- Tidak ada Trigger/Target mapping, Stable Aim, Fire/Focus Zone, atau Delay pada Drag.
- Stable Aim tetap fitur terpisah dan tidak disentuh.

Drag memperbesar skala perpindahan sentuhan yang dimulai di dalam zona. Sentuhan yang dimulai di luar zona diteruskan tanpa perubahan Drag. Ini adalah engine Game Suite sendiri, bukan binary atau algoritma proprietary Zayon.

## Pasang di Termux

Ekstrak ZIP update ke Download, lalu jalankan installer dari folder `GameSuite-V2` di dalam ZIP:

```bash
cd ~/storage/downloads/GameSuite-V2
bash install_drag_zone_update.sh "$HOME/Daren"
```

Installer membuat backup file yang akan diganti di folder saudara project:
`~/GameSuite-Drag-Zone-Backups/<timestamp>/`

Installer juga menghapus file/backup Drag Mapper lama dari project aktif, tetapi tetap mempertahankan Macro Trigger, Macro runtime, dan gesture drag generik untuk memindahkan overlay.

## Cek sebelum commit

```bash
cd ~/Daren
python3 validate_drag_zone.py
python3 validate_sensitivity_module.py
python3 validate_shizuku_integration.py
python3 validate_gamesuite_flagship_update.py
git diff --check
git status --short
git diff --stat
```

Pastikan perubahan yang tidak berkaitan dengan update ini tidak ikut di-stage. Setelah review, stage file update yang memang diubah/ditambahkan, lalu:

```bash
git diff --cached --check
git diff --cached --stat
git commit -m "Add Shizuku Drag Zone engine"
git push origin main
```

Sesudah push, periksa GitHub Actions dan gunakan APK dari run yang commit-nya cocok.

## Validasi dan batas pengujian

Source-level validator Drag Zone, Sensitivity, Shizuku, Flagship, XML, dan sintaks C++ telah dijalankan pada lingkungan pembuatan paket. Build Gradle penuh dan uji runtime pada Redmi 10 belum dilakukan di lingkungan ini; keduanya tetap harus dikonfirmasi lewat GitHub Actions dan perangkat.
