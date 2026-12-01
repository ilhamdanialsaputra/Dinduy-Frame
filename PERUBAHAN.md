# Perubahan besar (rombak UI Clipa + perbaikan bug)

> Dikerjakan tanpa Android SDK / compiler di lingkungan ini, jadi belum dikompilasi. Build dengan `./gradlew assembleDebug`
> dan kirim pesan error kalau ada yang nyangkut (kemungkinan kecil, hanya typo/import).

## Bug yang ketemu dan sudah diperbaiki
1. **Estimasi "ratusan MB" untuk 1 gambar**: rumus dibagi `8_000_000_000` padahal sudah dalam bit x mikrodetik -> 1000x kebesaran.
   Sekarang `ExportSettings.estimatedBytes()` (bitrate x detik / 8, ditambah audio).
2. **Simpan ke galeri gagal di semua resolusi**: ekspor lama memakai Media3 Transformer dengan trik gambar PNG 2x2 + overlay bitmap
   (rapuh, tidak pernah teruji). Diganti encoder sendiri: `Mp4Encoder.kt` (MediaCodec surface + EGL + MediaMuxer, audio AAC
   di-mux dalam satu berkas). Ada fallback otomatis: HEVC -> H.264, ukuran kelipatan 16, lalu 75% / 50% kalau encoder menolak.
   `MediaStoreSaver` juga diperkuat (fallback folder, cek izin Android 9-, media scan).
3. **Resolusi**: sekarang 720p/1080p/2K/4K berdasarkan sisi PENDEK (1080p untuk 9:16 = 1080x1920, bukan 1920x1920 untuk 1:1).
4. **Video bikin force close**: semua pekerjaan latar (audio cache, thumbnail, impor) sekarang tidak bisa menjatuhkan aplikasi
   (`SafeHandler`, catch Throwable). Peta thumbnail/waveform tidak lagi balapan antar-thread. Kalau decoder hardware menolak
   video, otomatis pakai `MediaMetadataRetriever` (lebih lambat tapi kompatibel) alih-alih crash/kotak abu-abu.
5. Ekspor: notifikasi progres di-throttle (sebelumnya tiap frame), `largeHeap` untuk video 4K.
6. Ruler timeline tidak lagi menggambar label waktu negatif.

## Keyframe: tidak ada yang otomatis lagi
- Mengubah nilai TIDAK PERNAH membuat titik sendiri. Titik hanya dari: tombol **+** (strip di atas timeline), berlian per properti
  (Ukuran, Rotasi, Transparansi, Posisi, Volume, Efek), atau preset Animasi yang kamu pilih sendiri.
- Tombol **+** memberi titik untuk posisi, ukuran, rotasi, transparansi (dan volume untuk suara) di playhead. Ketuk lagi untuk menghapus.
  Berlaku untuk video, foto, GIF, teks, bentuk, dan audio.
- Kalau properti sudah beranimasi dan playhead di antara titik, edit diabaikan dan muncul pesan dengan tombol "Tambah titik".
- Setelan "Auto Motion" dihapus. Saran otomatis "Animasi masuk / pudar" juga dihapus.

## UI gaya Clipa / CapCut
- Palet Clipa (biru slate), editor selalu gelap (`ClipaEditorTheme`).
- Playhead tetap di tengah, klip meluncur di bawahnya; geser = seek. Pin kiri (bisukan klip) dan kanan (+ tambah media).
- Top bar: tutup, nama proyek, chip kualitas (720p/1080p/2K/4K), tombol Ekspor.
- Strip titik gerak: sebelumnya / + / berikutnya.
- Bahasa Indonesia lengkap (`values-in`), Inggris tetap bawaan.

## Putaran 2
- **Crash video (native) + crash berulang tiap buka app**: jalur decode lama memakai `ImageReader` sebagai surface decoder yang bisa
  abort native di banyak chipset (tidak bisa ditangkap try/catch), dan Beranda merender thumbnail proyek berisi video saat app dibuka.
  Sekarang decode berbasis buffer (`getOutputImage`) tanpa ImageReader, dan ada "sekring" `DecoderGuard`: kalau proses mati saat decoder
  berjalan, app berikutnya otomatis mematikan jalur itu (MediaCodec -> MediaMetadataRetriever -> placeholder) dan tidak crash lagi. Reset sendiri setelah update app.
- **Kurva antar titik gerak** (gaya CapCut/Alight Motion): tombol "Kurva" di strip titik gerak membuka panel preset + kurva bezier + pegas
  untuk celah di bawah playhead. Berlaku untuk SEMUA properti beranimasi (posisi, ukuran, rotasi, transparansi, volume). Zoom tidak mengubahnya.
- Diamond titik gerak di timeline diperbesar, plus garis penghubung antar titik (celahnya kelihatan).
- Tombol zoom in/out di timeline (playhead tetap di tengah).
- "Mode ringan/performa" dihapus (otomatis di belakang layar). Pilihan Sederhana/Pro dihapus (selalu lengkap).
- Beranda ala Clipa: bar merek, sapaan, kartu "Proyek baru" besar + aksi cepat, mulai cepat per rasio, template, grid proyek terbaru.
