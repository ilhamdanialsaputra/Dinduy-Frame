# Rombakan v1.1.0: ringan, Material 3 Expressive, ala CapCut

Dibuat tanpa bisa meng-compile di sini (tidak ada Gradle/Android SDK/internet), jadi SEMUA kode baru belum pernah dibuild.
Kalau CI merah, salin baris `e:` dari log, itu cukup untuk perbaikan cepat.

## Kenapa terasa berat (akar masalah yang ditemukan)
1. APK **debug** dipakai harian. Compose di debug 3-5x lebih lambat. Release sekarang ditandatangani dengan debug key jika tidak ada keystore CI, jadi **APK release bisa langsung dipasang**. Pasang yang release.
2. Preview selalu dirender di resolusi penuh (sampai 1080 px) di CPU lalu diunggah ke GPU tiap frame.
3. Konversi YUV->RGB melakukan pembagian Long per piksel.
4. Efek warna menyalin layer ke bitmap lain dulu.
5. Bar keyframe recompose tiap frame saat playback.
6. 10 varian font variabel 3,9 MB dimuat saat start; Morph dihitung ulang tiap tombol.

## Perbaikan performa
- Preview adaptif: 600 px (HP kuat) / 400 px (HP lemah) saat main/scrub, otomatis tajam (1080/720) 160 ms setelah diam.
- `YuvConverter`: tabel koordinat + tabel warna.
- Efek warna/filter lewat satu `saveLayer` berfilter (Skia), tanpa bitmap perantara.
- `derivedStateOf` di bar keyframe; indikator toolbar via `graphicsLayer` (tanpa relayout); cache Morph; font 6 varian bukan 10.
- Proxy preview (Media3 Transformer): video > 1280 px dibuatkan salinan H.264 <= 960 px di latar belakang. Hanya dipakai preview, export tetap file asli. Proxy ditolak otomatis kalau rasio/durasi tidak cocok.
- ABI hanya arm64-v8a, R8 tidak lagi men-keep seluruh Media3.

## Fitur baru
- **Filter** (12 preset, intensitas): panel Filter. Murni ColorMatrix (konsep GPUImage), nol dependency native.
- **Transisi** (18 shader, masuk/keluar per layer): panel Transisi. Shader diporting ke GLSL ES 2.0 dari koleksi GL Transitions (MIT), dijalankan offscreen lewat EGL + FBO. Kalau GL gagal, jatuh ke crossfade.
- **AI hapus latar** (ONNX Runtime, offline, layer gambar): taruh `u2netp.onnx` di `core-engine/src/main/assets/models/` atau impor sekali dari tombol di panel Efek.
- **Lottie**: animasi empty state proyek (`res/raw/lottie_*.json`).
- **Tema**: palet baru "Dinduy Electric" (indigo-violet + magenta), shape lebih besar, motion spring ala Expressive lewat `FrameMotion`. `MaterialExpressiveTheme`/`LoadingIndicator` TIDAK dipakai: di Material3 1.4.0 API itu internal (build gagal), baru publik di 1.5.0-alpha.

## Daftar pustaka: dipakai / tidak
| Pustaka | Status |
|---|---|
| Media3 Transformer | Dipakai (proxy preview) |
| Lottie | Dipakai (UI) |
| GL Transitions | Shader diporting (18 dari 125+) |
| GPUImage Plus | Konsepnya dipakai (filter ColorMatrix), library native tidak dipasang |
| ONNX Runtime | Dipakai (AI hapus latar) |
| ExoPlayerFilter, ShaderView, RedByteFX, Filmstrip, Open-Motion | Tidak dipasang: API/koordinat tidak bisa diverifikasi offline; fungsinya sudah ada di engine (thumbnail, keyframe+kurva, shader sendiri) |

## Yang perlu dicek di HP
1. Putar video 4K: pastikan tidak patah, dan orientasi proxy benar (portrait).
2. Transisi: pasang di layer, scrub dan putar; lalu export dan cek hasil.
3. Filter pada layer video + putar.
4. AI hapus latar pada foto.
