# LiveLingo

**Real-Time Subtitle Translator for Android**  
Aplikasi Android untuk menangkap audio internal dari aplikasi lain, mengenali ucapan secara real-time, menerjemahkannya, lalu menampilkan hasil sebagai subtitle mengambang (*floating overlay*).

> **Status:** Beta awal — Phase 0 (Audio Capture PoC)  
> **Fokus pengujian:** membuktikan apakah audio playback dari aplikasi lain dapat ditangkap secara konsisten melalui Android `MediaProjection` dan `AudioPlaybackCapture`.

---

## Daftar Isi

- [Tentang Proyek](#tentang-proyek)
- [Tujuan dan Fitur](#tujuan-dan-fitur)
- [Keputusan Teknis Final](#keputusan-teknis-final)
- [Arsitektur Sistem](#arsitektur-sistem)
- [Struktur Repository](#struktur-repository)
- [Persyaratan Pengembangan](#persyaratan-pengembangan)
- [Build dan Menjalankan](#build-dan-menjalankan)
- [Pengujian Phase 0](#pengujian-phase-0)
- [Batasan dan Risiko](#batasan-dan-risiko)
- [Roadmap](#roadmap)
- [Panduan untuk Claude — Handover Phase Berikutnya](#panduan-untuk-claude--handover-phase-berikutnya)
- [Identitas Visual dan App Icon](#identitas-visual-dan-app-icon)

---

## Tentang Proyek

LiveLingo ditujukan untuk pengguna yang menonton video, siaran langsung (LIVE), atau konten multimedia dalam bahasa asing. Prioritas awal adalah menerjemahkan percakapan **bahasa Thailand ke bahasa Indonesia**.

Aplikasi dirancang agar pengguna tetap berada di aplikasi sumber—misalnya TikTok, YouTube, atau browser—sementara LiveLingo memproses audio dan menampilkan subtitle di atas layar.

LiveLingo bukan modifikasi Gemini atau aplikasi Google. Gemini akan digunakan melalui API resmi yang diakses secara aman melalui backend milik proyek.

## Tujuan dan Fitur

### Target produk

- Menangkap audio internal dari aplikasi lain yang mengizinkan playback capture.
- Mendeteksi bahasa ucapan secara otomatis.
- Melakukan speech-to-text (STT) secara streaming.
- Menerjemahkan hasil transkripsi ke bahasa Indonesia.
- Menampilkan subtitle melalui floating overlay.
- Menyediakan jalur penerjemahan lokal sebagai fallback offline.
- Memisahkan capture, STT, translation, orchestration, dan UI agar tiap komponen dapat diganti secara independen.

### Fitur yang direncanakan

| Fitur | Rencana |
|---|---|
| Internal audio capture | `MediaProjection` + `AudioPlaybackCapture` |
| Audio reader | `AudioRecord` |
| Bahasa prioritas | Thai → Indonesia |
| Deteksi bahasa | Otomatis, dengan opsi pemilihan manual |
| Cloud STT | Gemini API melalui backend |
| Cloud translation | Gemini API melalui backend |
| Offline translation | ML Kit Translation |
| Offline STT | Belum menjadi persyaratan versi awal |
| Subtitle | Floating overlay |
| Riwayat | Room, pada fase integrasi aplikasi |
| Pengaturan tampilan | Posisi, ukuran, warna, transparansi |
| Mode subtitle | Terjemahan saja atau teks sumber + terjemahan |

---

## Keputusan Teknis Final

| Parameter | Keputusan |
|---|---|
| Nama proyek | LiveLingo |
| Application ID | `id.livelingo.app` |
| Platform | Android native |
| Minimum Android | Android 10 (API 29) |
| Target SDK awal | API 35; evaluasi ulang terhadap persyaratan rilis terbaru |
| Bahasa utama | Kotlin |
| UI | Jetpack Compose |
| Audio capture | MediaProjection + AudioPlaybackCapture |
| Audio reader | AudioRecord |
| Format capture awal | PCM 16-bit, mono, 48 kHz |
| Audio DSP | Kotlin pada PoC; C++/Oboe hanya jika profiling membuktikan perlu |
| Cloud STT | Gemini API melalui backend |
| Cloud translation | Gemini API melalui backend |
| Offline translation | ML Kit Translation |
| Database | Room |
| Overlay | Android WindowManager |
| Bahasa prioritas | Thai → Indonesia |
| Desain subtitle | Floating overlay |
| Arsitektur | Modular, cloud + local |

**Catatan:** format 48 kHz mono PCM 16-bit adalah konfigurasi eksperimen Phase 0, bukan jaminan bahwa semua perangkat akan menyediakan format tersebut. Implementasi harus memeriksa hasil `AudioRecord.getMinBufferSize()` dan status inisialisasi. Konversi/resampling ke format model STT ditangani pada Phase 1.

## Arsitektur Sistem

```text
Aplikasi sumber
(TikTok / YouTube / Browser / Media Player)
                  |
                  v
          MediaProjection
                  |
                  v
       AudioPlaybackCapture
                  |
                  v
              AudioRecord
                  |
                  v
          PCM Audio Buffer
                  |
                  v
       Audio Processing Layer
       (resampling / VAD / chunking)
                  |
                  v
          AI Orchestrator
             /       \
            v         v
       Gemini Cloud  Local Engine
       (STT + MT)    (MT offline)
            \         /
             v       v
        Subtitle Segment Manager
                  |
                  v
          Floating Subtitle UI
```

### Batas tanggung jawab modul

- **Capture:** permission, MediaProjection lifecycle, AudioPlaybackCapture, AudioRecord.
- **Audio processing:** PCM buffer, sample-rate conversion, VAD, chunking.
- **Transcription:** speech-to-text dan pengelolaan partial/final transcript.
- **Translation:** kontrak engine penerjemahan cloud dan lokal.
- **AI orchestration:** pemilihan engine, fallback, retry, dan pengelolaan sesi.
- **Subtitle:** segmentasi, sinkronisasi, revisi partial/final, dan rendering overlay.
- **History:** penyimpanan riwayat dan preferensi.

Jangan menggabungkan seluruh fungsi tersebut ke satu Activity atau Service.

## Struktur Repository

Struktur Phase 0 yang diharapkan:

```text
LiveLingo/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       └── main/
│           ├── AndroidManifest.xml
│           └── java/
│               └── id/livelingo/app/
│                   ├── MainActivity.kt
│                   └── capture/
│                       ├── AudioCaptureService.kt
│                       ├── CaptureConfig.kt
│                       └── AudioMeter.kt
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── README.md
```

Struktur target setelah aplikasi berkembang:

```text
LiveLingo/
├── app/
├── core/
│   ├── common/
│   ├── model/
│   ├── audio/
│   ├── network/
│   └── database/
├── feature/
│   ├── home/
│   ├── settings/
│   ├── language/
│   ├── subtitle/
│   └── history/
├── domain/
│   ├── capture/
│   ├── transcription/
│   ├── translation/
│   └── orchestration/
├── data/
│   ├── local/
│   ├── remote/
│   └── repository/
├── platform/
│   ├── projection/
│   ├── foreground/
│   └── overlay/
├── backend/
└── README.md
```

Jangan membuat semua modul target sekaligus. Tambahkan modul ketika ada implementasi nyata yang membutuhkan pemisahan tersebut.

## Persyaratan Pengembangan

- Android Studio versi stabil yang mendukung proyek.
- JDK yang sesuai dengan versi Android Gradle Plugin proyek.
- Android SDK Platform dan Build Tools untuk compile SDK proyek.
- Perangkat Android 10 (API 29) atau lebih baru untuk pengujian nyata.
- ADB untuk membaca log dan memasang APK.

Versi Gradle, Android Gradle Plugin, Kotlin, Compose, dan dependency harus mengikuti konfigurasi yang benar-benar ada di repository. Jangan menaikkan versi secara massal tanpa memeriksa kompatibilitas.

## Build dan Menjalankan

Buka repository melalui Android Studio, tunggu Gradle Sync selesai, lalu jalankan:

```bash
./gradlew :app:assembleDebug
```

APK debug biasanya berada di:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Pasang melalui ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Periksa log Phase 0:

```bash
adb logcat -c
adb logcat -s LiveLingoCapture:I
```

Jika tag log berbeda pada repository aktual, gunakan tag yang benar-benar dipakai implementasi.

## Pengujian Phase 0

### Tujuan

Membuktikan bahwa LiveLingo dapat menerima PCM audio dari aplikasi lain melalui mekanisme capture Android. Phase 0 **belum** menguji Gemini, transkripsi, penerjemahan, atau subtitle.

### Skenario uji

1. Jalankan LiveLingo.
2. Tekan **Start Audio Capture**.
3. Berikan izin `RECORD_AUDIO` jika diminta.
4. Setujui dialog MediaProjection.
5. Putar audio dari aplikasi sumber.
6. Periksa log dan nilai RMS/dBFS.
7. Hentikan audio sumber dan amati level sinyal.
8. Tekan Stop atau cabut izin capture.
9. Pastikan AudioRecord, MediaProjection, thread, dan foreground service berhenti dengan benar.

### Matriks aplikasi sumber

| Aplikasi/sumber | Hasil | Catatan |
|---|---|---|
| TikTok LIVE / Thai PBS | Belum diisi | Isi berdasarkan pengujian nyata |
| YouTube | Belum diisi | Isi berdasarkan pengujian nyata |
| Browser | Belum diisi | Isi berdasarkan pengujian nyata |
| Music player | Belum diisi | Isi berdasarkan pengujian nyata |

### Checklist kelulusan

- [ ] Proyek berhasil di-build.
- [ ] Izin `RECORD_AUDIO` berhasil diminta.
- [ ] Persetujuan MediaProjection berhasil diperoleh.
- [ ] AudioRecord berhasil diinisialisasi.
- [ ] PCM benar-benar diterima.
- [ ] RMS/dBFS berubah mengikuti suara.
- [ ] Audio diam menghasilkan level mendekati noise floor.
- [ ] TikTok LIVE berhasil diuji pada perangkat target.
- [ ] Stop, pencabutan izin, dan lifecycle ditangani dengan benar.
- [ ] Tidak ada crash, thread tertinggal, atau resource leak selama pengujian.

**Penting:** notifikasi foreground service yang aktif bukan bukti bahwa audio berhasil ditangkap. Bukti kelulusan adalah data PCM yang benar-benar diterima dan berubah mengikuti audio sumber.

## Batasan dan Risiko

1. **Playback capture tidak universal.** Aplikasi sumber dapat menonaktifkan capture melalui kebijakan audio, dan Android hanya mengizinkan capture untuk konfigurasi/usage tertentu.
2. **MediaProjection memerlukan persetujuan pengguna.** Sesi dapat dihentikan oleh pengguna atau sistem. Implementasi harus menangani callback penghentian dan membersihkan seluruh resource.
3. **Android 14+ memiliki aturan MediaProjection yang lebih ketat.** Persetujuan dan token sesi tidak boleh dipakai ulang sembarangan. Ikuti dokumentasi platform sesuai target SDK.
4. **AudioRecord dapat gagal diinisialisasi.** Periksa format yang didukung, buffer minimum, status recorder, dan error saat membaca.
5. **Gemini membutuhkan jaringan dan biaya API.** Kredensial permanen tidak boleh ditanamkan di APK. Backend mengelola kredensial dan sesi.
6. **ML Kit Translation membutuhkan model bahasa.** Unduh model yang diperlukan dan ukur kualitas Thai → Indonesia; jangan menganggap kualitasnya setara dengan cloud.
7. **Privasi.** Jangan menyimpan atau mengirim audio mentah tanpa kebutuhan dan persetujuan yang jelas. Berikan indikator sesi capture dan kontrol Stop yang mudah ditemukan.

## Roadmap

| Fase | Ruang lingkup | Status |
|---|---|---|
| Phase 0 | Audio Capture PoC, PCM, RMS/dBFS, lifecycle | Beta / menunggu hasil uji |
| Phase 1 | Buffer, resampling, VAD, chunking | Direncanakan |
| Phase 2 | Gemini STT streaming, deteksi bahasa, transcript partial/final | Direncanakan |
| Phase 3 | Gemini Translation + ML Kit offline translation | Direncanakan |
| Phase 4 | Floating subtitle, sinkronisasi, pengaturan tampilan | Direncanakan |
| Phase 5 | Dashboard, settings, history, session management | Direncanakan |
| Phase 6 | Latensi, CPU, RAM, baterai, stabilitas, fallback | Direncanakan |
| Phase 7 | Pengujian lintas aplikasi dan beta release | Direncanakan |

---

## Panduan untuk Claude — Handover Phase Berikutnya

Dokumen ini menjadi konteks proyek ketika repository dan bukti pengujian Phase 0 diberikan kepada Claude.

### Instruksi kerja

Kamu bertindak sebagai **senior Android engineer dan reviewer arsitektur** untuk proyek LiveLingo. Lakukan analisis repository yang diberikan berdasarkan kode aktual, bukan berdasarkan asumsi dari dokumen ini.

Ketika menerima repository dan screenshot/foto/log hasil pengujian:

1. **Audit repository terlebih dahulu.**
   - Periksa struktur folder, Gradle, manifest, Kotlin source, dependency, dan konfigurasi SDK.
   - Identifikasi kode yang benar-benar ada, kode yang belum selesai, serta perbedaan dari README.
   - Jangan menganggap checklist Phase 0 sudah lulus hanya karena README menyatakannya.

2. **Evaluasi hasil pengujian.**
   - Baca logcat, screenshot, error, dan hasil matriks aplikasi sumber.
   - Tentukan apakah PCM benar-benar diterima.
   - Bedakan kegagalan permission, MediaProjection, AudioPlaybackCapture policy, AudioRecord, dan lifecycle.
   - Jangan menyimpulkan kompatibilitas TikTok/YouTube tanpa bukti pengujian.

3. **Lakukan code review.**
   - Periksa thread safety, lifecycle, cleanup, callback MediaProjection, error handling, foreground service, buffer management, dan kemungkinan memory/resource leak.
   - Periksa kompatibilitas Android 10 hingga versi Android yang diuji.
   - Tandai masalah kritis sebelum menambahkan fitur baru.

4. **Tentukan kesiapan Phase 0.**
   - Buat daftar PASS, FAIL, BLOCKED, dan NOT TESTED.
   - Jelaskan bukti untuk setiap status.
   - Jika Phase 0 belum lulus, prioritaskan perbaikan Phase 0; jangan melompat ke Phase 1.

5. **Rancang Phase 1 berdasarkan kondisi aktual.**
   - Definisikan pipeline PCM.
   - Tentukan format internal audio dan kebutuhan resampling.
   - Rancang buffer bounded agar tidak terjadi pertumbuhan memori tanpa batas.
   - Evaluasi VAD dan chunking.
   - Tentukan metrik latency, dropped frames, CPU, RAM, dan stabilitas.
   - Pertahankan interface modular agar integrasi STT berikutnya tidak mengikat audio capture ke provider tertentu.

6. **Implementasikan secara bertahap.**
   - Berikan daftar file yang akan dibuat/diubah.
   - Jelaskan alasan teknis setiap perubahan.
   - Berikan kode lengkap untuk file yang diubah, bukan potongan yang tidak dapat dirakit.
   - Jangan menghapus fitur atau mengubah konfigurasi yang sudah bekerja tanpa alasan.
   - Jalankan build/test yang tersedia dan laporkan hasil sebenarnya.
   - Jangan mengklaim build berhasil jika belum dijalankan.

7. **Perbarui dokumentasi.**
   - Perbarui README, status roadmap, instruksi build, dan checklist berdasarkan implementasi aktual.
   - Catat keputusan arsitektur baru dan alasan perubahan.

### Batasan keputusan

- Platform tetap Android native, minimum API 29.
- Kotlin tetap menjadi bahasa utama.
- Prioritas bahasa tetap Thai → Indonesia.
- Cloud Gemini tetap melalui backend.
- ML Kit tetap menjadi jalur offline untuk translation.
- UI akhir tetap menggunakan floating subtitle.
- Jangan menambahkan Rust, Oboe, atau framework lain tanpa kebutuhan yang terbukti melalui profiling.
- Jangan menaruh Gemini API key permanen di aplikasi Android.
- Jangan mengirim audio mentah ke backend sebelum desain privasi, keamanan, dan kebutuhan teknisnya jelas.

### Format laporan yang diharapkan

```text
1. Ringkasan kondisi repository
2. Struktur dan komponen yang ditemukan
3. Hasil build dan test
4. Evaluasi bukti Phase 0
5. Daftar PASS / FAIL / BLOCKED / NOT TESTED
6. Bug dan risiko teknis berdasarkan prioritas
7. Rekomendasi perubahan
8. Rancangan Phase 1
9. File yang akan dibuat/diubah
10. Langkah implementasi dan verifikasi
```

**Jangan mulai Phase 1 sebelum audit repository dan hasil pengujian Phase 0 selesai.** Jika bukti belum cukup, minta artefak yang spesifik dan jelaskan apa yang masih perlu diuji.

---

## Identitas Visual dan App Icon

Nama: **LiveLingo**  
Tagline: **Real-Time Subtitle Translator**

Arah visual:
- Latar gelap dengan aksen biru, cyan, dan ungu.
- Simbol percakapan dan gelombang audio.
- Elemen bahasa/terjemahan yang sederhana dan mudah dikenali.
- Tetap terbaca pada ukuran launcher kecil.

Simpan aset ikon Android di lokasi standar:

```text
app/src/main/res/
├── mipmap-mdpi/
├── mipmap-hdpi/
├── mipmap-xhdpi/
├── mipmap-xxhdpi/
├── mipmap-xxxhdpi/
└── mipmap-anydpi-v26/
```

Gunakan Android Studio **Image Asset Studio** untuk menghasilkan launcher icon, adaptive icon foreground/background, dan varian density dari master artwork. Jangan menggunakan screenshot README sebagai app icon.

---

## Referensi Teknis

- [Android Audio Playback Capture](https://developer.android.com/media/platform/av-capture)
- [AudioPlaybackCaptureConfiguration](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration)
- [MediaProjection](https://developer.android.com/reference/android/media/projection/MediaProjection)
- [Foreground services](https://developer.android.com/develop/background-work/services/foreground-services)
- [ML Kit Translation](https://developers.google.com/ml-kit/language/translation/android)
- [Gemini API documentation](https://ai.google.dev/gemini-api/docs)

---

**Catatan status:** README ini adalah spesifikasi dan dokumen handover. Status fitur, hasil pengujian, versi dependency, serta kompatibilitas perangkat harus diperbarui berdasarkan repository dan pengujian aktual.

## Status terbaru (26-12-2026)
Phase 0: audio TikTok LIVE tertangkap di ASUS_AI2201 (API 33); uji cabut izin belum dilakukan. Phase 1 (resampling 16 kHz, antrean bounded, VAD energi, segmen maks 6 s): kode ditulis, belum diuji.

## Audit Phase 1 (26-12-2026)
Shutdown race diperbaiki (PcmQueue, cleanup di luar main thread), unit test dan instrumentasi ditambahkan. Build, test, dan uji perangkat versi 0.3 belum dijalankan. VAD belum diubah. Jangan mulai Phase 2 sebelum kriteria Phase 1 lulus.

0.4: segmen 6 s dipotong di frame paling pelan dalam 1,5 s terakhir (belum diuji).

0.5 (Phase 2 awal): STT + terjemahan per segmen lewat 9router di 127.0.0.1:20128. Belum di-build atau diuji.

0.5 teruji: STT + terjemahan jalan di ASUS_AI2201. 0.6: subtitle mengambang, filter <noise>, konteks 2 kalimat (belum diuji).

0.7: CSV latensi, log 2000 baris, buang tugas tercatat, Stop membatalkan terjemahan (belum di-build/diuji).

0.8: worker STT/MT terpisah, batas segmen 4/5/6 s, jeda pendek setelah 2,5 s (belum di-build/diuji).

0.9: 9router diganti Gemini Interactions API langsung (1 request per segmen). Key diisi pengguna di aplikasi. Belum di-build/diuji.
