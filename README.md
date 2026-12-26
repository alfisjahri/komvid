# Komvid (Video Compressor)

![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Version](https://img.shields.io/badge/Version-0.1.2-blue?style=flat-square)
![Status](https://img.shields.io/badge/Status-Stable-success?style=flat-square)

**Komvid** adalah aplikasi kompresi video Android super efisien yang dirancang khusus untuk memaksimalkan **Hardware Encoder (SoC/GPU)** bawaan HP. Menggunakan **Google Media3 Transformer**, Komvid menghasilkan kompresi video ultra cepat, hemat baterai, dan beroperasi penuh di latar belakang secara aman.

<p align="center">
  <img src="screenshots/283925_5_6ftk.jpg" alt="Komvid v0.1.1 — Neobrutalism UI dengan codec selector" width="320">
</p>

---

## 🔥 Fitur Unggulan v0.1.2

* ✂️ **Trimming (Baru):** Potong durasi video sebelum dikompres dengan range slider — atur titik awal dan akhir, estimasi ukuran mengikuti durasi hasil trim.
* 🎞️ **Codec Selector H.264 / H.265 (Baru):** Pilih codec encoder hardware. Opsi yang tidak didukung SoC HP otomatis di-disable dengan keterangan.
* 📐 **Estimasi Ukuran Terkalibrasi (Baru):** Estimasi hasil kompresi akurat (target error <5%) untuk kedua codec, memperhitungkan durasi trim dan resolusi target.
* 🎨 **Neobrutalism UI (Baru):** Desain ulang total — latar krem hangat, border tebal, hard shadow, sudut rounded 8–12dp. Jauh dari tampilan gelap v1.1.
* ⚡ **100% Hardware Accelerated:** Menggunakan chip akselerasi hardware HP. Perangkat tetap dingin dan baterai hemat.
* 🔇 **Mute Audio Option:** Pilihan untuk membisukan/menghapus track suara video agar ukuran file menyusut lebih drastis.
* ✖ **Batal Kompresi Kapan Saja:** Kendali penuh untuk membatalkan proses kompresi secara instan melalui aplikasi atau laci Notifikasi.
* ℹ️ **Detail Metadata Video:** Menampilkan resolusi asli, durasi terformat, ukuran file, dan estimasi hasil kompresi.
* ⚠️ **Layar Error (Baru):** Kegagalan encoding kini tampil di layar dengan detail error dan saran perbaikan, bukan lagi diam-diam kembali ke awal.
* 📉 **Smart Downscaling & Bitrate Control:** Penyesuaian otomatis resolusi (4K ➔ 2K ➔ 1080p ➔ 720p) tanpa membuat video kabur.
* 🛡️ **True Background Service & Wakelock:** Aman ditinggal multitasking (buka TikTok, IG, dll) karena berjalan di *Foreground Service* dengan proteksi *Wakelock*.
* ⏳ **Real-Time ETA & Progress:** Estimasi waktu tersisa dan persentase progress terpusat dengan indikator visual modern.
* 📁 **Direct MediaStore Export:** Otomatis menyimpan hasil kompresi di folder `Movies/Komvid` dan langsung muncul di Galeri HP.
* 📦 **Super Lightweight APK:** Ukuran APK Release hanya **~1,5 MB** berkat optimasi R8 Code & Resource Shrinking.

---

## 🛠 Changelog v0.1.2 (26 Desember 2026)

Update perbaikan stabilitas (bugfix), tanpa fitur baru:

* 🐛 **Perbaikan kompatibilitas Android 14:** tipe *foreground service* kini dipilih per versi Android — fitur API 35 (`mediaProcessing`) tidak lagi dipanggil di Android 14, yang di kode lama bisa memicu *force close* saat kompresi dimulai (sesuai laporan pengguna Infinix Hot 50 Pro).
* 🔁 **Mitigasi crash encoder (laporan Tecno Pova 5 Pro, Android 13):** kemampuan encoder dicek sebelum mulai; kalau codec pilihan gagal, Komvid mencoba codec lain lalu mode aman *software* H.264 (bisa lebih lambat), dan masuk *safe mode* otomatis pada run berikutnya bila sempat crash.
* 📐 **Resolusi sama lebih ringan:** tahap ubah skala dilewati bila resolusi target sama dengan video asli (sebelumnya error di sebagian HP, mis. Redmi 7A).
* 🎞️ **Batas 30 FPS:** video 60 fps dibatasi ke maksimal 30 fps demi stabilitas encoder.
* ⚠️ **Pengguna v0.1.1 wajib uninstall sekali** sebelum install v0.1.2 karena tanda tangan berpindah dari kunci debug ke keystore resmi (kalau tidak, Android menampilkan "Aplikasi tidak terinstal"). Video hasil kompresi di galeri (`Movies/Komvid`) tetap aman; yang hilang hanya data/setting aplikasi. Update setelah v0.1.2 bisa langsung timpa.
* ℹ️ **Status pengujian:** baru teruji langsung di 1 perangkat (Redmi 7A) oleh pengembang. Belum teruji langsung di perangkat Android 13/14 maupun MediaTek/Mali-G57, termasuk Pova 5 Pro dan Hot 50 Pro — laporan hasil tes dari pengguna HP tersebut sangat membantu.

---

## 🛠 Tech Stack & Library

* **Language:** Kotlin
* **Minimum SDK:** API 24 (Android 7.0)
* **Target SDK:** API 37
* **UI Framework:** Jetpack Compose (Material Design 3)
* **Video Engine:** AndroidX Media3 Transformer & Effect (ClippingConfiguration untuk trimming)
* **Concurrency:** Kotlin Coroutines & StateFlow
* **Background Task:** Android Foreground Services
* **Storage:** MediaStore API (Scoped Storage Compatible)

---

## 📦 Cara Build APK

1. Clone repositori ini:
   ```bash
   git clone https://github.com/alfisjahri/komvid.git
   cd komvid
   ```
2. Pastikan file `local.properties` menunjuk ke lokasi Android SDK Anda:
   ```properties
   sdk.dir=/path/to/android/sdk
   ```
3. Build **Release APK**:
   ```bash
   ./gradlew assembleRelease
   ```
4. File APK dapat ditemukan di `app/build/outputs/apk/release/app-release.apk`.

---

## 📥 Download

APK release tersedia di [GitHub Releases](https://github.com/alfisjahri/komvid/releases).
