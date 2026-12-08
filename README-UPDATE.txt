GAME SUITE — BLACK HOLE / SWIPE TO DEPLOY CORRECTION

KOREKSI NAVIGASI
- Klik Game Card sekarang membuka RunDashboardActivity.
- RunDashboardActivity adalah halaman yang memuat kontrol SWIPE TO DEPLOY.
- Game Card tidak lagi dikirim ke GameCustomizeActivity (Additional Game Settings).
- ID profil game yang dipilih tetap diteruskan melalui intent.

TRANSISI
- Animasi transisi diganti menjadi visual black-hole berbasis shader open-source MIT.
- Visual mencakup gravitational lensing, event-horizon shadow, accretion disk yang bergerak,
  starfield, dan cincin power-wrap sci-fi merah/sian.
- Durasi dikunci menggunakan SystemClock.elapsedRealtime() selama 5.000 ms nyata.
  Ini menghindari ValueAnimator duration scale Android yang dapat membuat 5 detik terasa 2,5 detik.
- Render menggunakan OpenGL ES 2 dengan surface setengah resolusi dan sekitar 35 FPS untuk
  membatasi beban GPU di perangkat kelas menengah/bawah.
- Efek menghilang menuju frame hitam; setelah frame final diberi waktu tampil, Activity Swipe to
  Deploy dibuka langsung dan dashboard melakukan fade-in.
- Audio power-wrap PCM tetap tepat 5,000 detik; suara selector retro-pixel tetap terpisah.

SENSITIVITY DAN LIBRARY
- Paket tetap membawa perbaikan reveal overlay Sensitivity Advanced/Focus dari update sebelumnya.
- Perbaikan clipping Game Card, layout Library, dan teks System Status dari update sebelumnya tetap
  dipertahankan.
- Kode Shizuku newProcess Reflection, RPC, native loader, dan permission flow tidak diubah.

SUMBER OPEN-SOURCE
- Shader dasar: vivekg006/Blackhole-sim-v1, file blackhole_mobile.frag.
- Lisensi: MIT; atribusi dan teks lisensi ikut berada di THIRD_PARTY_NOTICES.md.
- File turunan/hasil adaptasi: app/src/main/res/raw/blackhole_transition.frag.

VALIDASI SOURCE
- validate_swipe_deploy_blackhole_fix.py: 13/13.
- validate_gamesuite_flagship_update.py: 81/81.
- Ini adalah validasi statis source/resource, bukan bukti build APK atau uji render GPU perangkat.
- Build APK masih perlu dijalankan GitHub Actions dari repository pengguna.
