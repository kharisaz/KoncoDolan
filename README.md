# KoncoDalan

Aplikasi Android native untuk navigasi peta dan koordinasi rombongan kendaraan (*convoy*) secara *real-time*. KoncoDalan menggabungkan peta OpenStreetMap, sinkronisasi lokasi antar anggota lewat Firebase Realtime Database, pembacaan 4 sensor perangkat di *background*, serta asisten suara (*AI Co-Pilot*) dalam satu antarmuka yang tetap bisa dipakai secara solo maupun berkelompok.

---

## Anggota Kelompok

| Nama | NRP |
| :--- | :--- |
| Zaenal Mustofa | `5027241018` |
| Khumaidi Kharis Az Zacky | `5027241049` |
| Dimas Muhammad Putra | `5027241076` |

---

## Ringkasan Fitur

### 1. Navigasi & Pencarian Lokasi (Mode Solo)
- **Peta OpenStreetMap (OSMDroid)** dengan kontrol *zoom in/out*, *re-center* GPS, serta 3 mode tampilan peta (**Auto** berbasis sensor cahaya, **Terang**, dan **Gelap**).
- **Pencarian Lokasi Cepat & Detail:**
  - *Live autocomplete* via Photon API dengan riwayat pencarian dan tempat favorit lokal.
  - Pencarian cepat kategori (**SPBU**, **Masjid**, **Rest Area**, **Bengkel**) menggunakan *parallel race* Overpass API + Nominatim *bounded viewbox* dan *cache* lokal. Hasil disebar sebagai pin di peta dengan penanda lokasi terdekat (`Terdekat`) serta informasi tambahan OSM (merek, jam buka, fasilitas).
  - Tekan tahan (*long-press*) pada peta untuk menjatuhkan pin dan mengambil alamat otomatis (*reverse geocoding*).
- **Alur Konfirmasi Rute:** Memilih lokasi menampilkan kartu pratinjau tempat terlebih dahulu, dilanjutkan pratinjau rute OSRM (estimasi waktu **Motor vs Mobil** dan jarak) sebelum masuk ke navigasi *turn-by-turn*.

### 2. Mode Konvoi (*Real-Time*)
- **Autentikasi Google** (Firebase Auth) dengan pemisahan jelas antara halaman **Profil Akun** dan **Pengaturan Aplikasi**.
- **Pembuatan & Gabung Room Terpisah:**
  - **Host** membuat room dengan kode unik 6 karakter (transaksi atomik di RTDB), menentukan tujuan lewat pencarian peta, jenis kendaraan, dan batas jarak pisah.
  - **Anggota** bergabung menggunakan kode room atau *deep link* (`https://koncodalan.app/join` / `koncodalan://join`).
- **Dua Tahap Konvoi:**
  - **Lobi Persiapan:** Berbagi kode/tautan undangan dan menunggu anggota berkumpul sebelum Host menekan *Mulai Perjalanan*.
  - **Cockpit Berkendara:** Pelacakan posisi dan arah hadap seluruh anggota secara *real-time*, deteksi status *offline/stale* (*last known location*), daftar rombongan (*rider roster*), penandaan hambatan jalan (*macet, lubang, hujan*), pesan cepat, dan pengajuan titik singgah (*multi-waypoint transit*).
- **Riwayat Perjalanan:** Ringkasan jarak tempuh aktual, durasi, kecepatan rata-rata/maksimum, dan jumlah anggota disimpan otomatis ke Room Database lokal setelah perjalanan selesai.

### 3. Sensor Perangkat & Keselamatan
- **GPS (`FusedLocationProviderClient`):** Berjalan di dalam `ConvoyForegroundService` (`START_REDELIVER_INTENT`) dengan *adaptive polling* agar pelacakan tetap aktif saat layar terkunci.
- **Accelerometer + Gyroscope (`CrashDetector`):** Mendeteksi benturan ekstrem saat kendaraan bergerak (`>= 15 km/jam`), memicu hitung mundur darurat 10 detik dengan alarm/getar sebelum mengirim status **SOS** otomatis jika tidak dibatalkan.
- **Ambient Light Sensor (`LightSensorHelper`):** Mengganti tema peta otomatis saat mode tampilan disetel ke **Auto**.
- **Magnetometer (`CompassHelper`):** Mengirim nilai *azimuth* untuk rotasi ikon arah kendaraan.

### 4. Komunikasi Suara & Batas Penggunaan AI
- **Push-to-Talk (PTT) & TTS:** Menggunakan `SpeechRecognizer` dan `TextToSpeech` bawaan Android dengan *audio focus ducking* serta antrean suara (`QUEUE_ADD`).
- **Batas Peran AI:** AI (Gemini via `backend-ai`) **hanya** digunakan untuk memproses perintah/pertanyaan suara atau teks pada fitur **AI Co-Pilot**. Pencarian POI terdekat, *routing* OSRM, pemantauan jarak rombongan (`ConvoyMonitor`), dan deteksi benturan seluruhnya berjalan dengan algoritma lokal/spasial tanpa bergantung pada LLM.

### 5. Lab Simulasi Offline
- Mode simulasi (`OfflineDemoEngine` + `DemoControlSheet`) terisolasi sepenuhnya dari data produksi Firebase dan hanya diakses melalui **Pengaturan → Lab Simulasi Offline**. Digunakan untuk menguji skenario rombongan tertinggal, pesan darurat, dan transisi UI di dalam ruangan tanpa GPS riil.

---

## Arsitektur & Tech Stack

| Komponen | Teknologi | Keterangan |
| :--- | :--- | :--- |
| **Client Android** | Java 11, XML + ViewBinding, Material 3 | `minSdk 26`, `compileSdk/targetSdk 37`, AGP 9.3.3, Gradle 9.5.0 |
| **Peta & Spasial** | OSMDroid, OSRM, Overpass, Nominatim, Photon | Rendering peta, *routing* multi-waypoint, *geocoding*, dan POI |
| **Backend Sync & Auth** | Firebase Auth (Google) + Firebase RTDB | Manajemen room, *presence* (`onDisconnect`), dan *broadcast* |
| **Penyimpanan Lokal** | Room SQLite (v5, `MIGRATION_3_4`, `MIGRATION_4_5`) + SharedPreferences | Riwayat perjalanan, jejak rute (`routeTraceJson`), cache evaluasi AI, tempat favorit/terbaru, dan konfigurasi |
| **Networking** | Retrofit 2 + OkHttp + Gson | Klien HTTP asinkron dengan batas *timeout* terpisah untuk POI |
| **Backend AI** | Node.js (ESM), Express 4, `@google/genai` | Proxy aman ke Gemini API + fallback Overpass + *rate limiter* |

---

## Struktur Direktori

```text
KoncoDalan/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── java/com/koncodalan/
│       │   │   ├── MainActivity.java            # Controller utama peta, navigasi, dan state konvoi
│       │   │   ├── data/
│       │   │   │   ├── local/                   # AppDatabase, TripHistoryDao/Entity, PreferencesManager
│       │   │   │   └── remote/                  # FirebaseRoomManager, RetrofitClient, AiApiService
│       │   │   ├── demo/                        # OfflineDemoEngine, DemoControlSheet (terisolasi)
│       │   │   ├── map/                         # OsmMapHelper, RouteManager
│       │   │   ├── model/                       # Member, RoomMeta, TransitPoint, Hazard, PlaceResult, AiResponse
│       │   │   ├── sensor/                      # ConvoyForegroundService, ConvoyMonitor, CrashDetector, Compass/Light
│       │   │   ├── ui/                          # HistoryActivity & 14 Material 3 BottomSheet
│       │   │   ├── util/                        # Constants, RoomCodeUtil
│       │   │   ├── viewmodel/                   # ConvoyViewModel
│       │   │   └── voice/                       # VoicePttHelper, TtsManager
│       │   └── res/                             # Layout portrait/landscape, tema Light/Dark, font Plus Jakarta Sans
│       └── test/java/com/koncodalan/            # Unit test ConvoyMonitor, CrashDetector, RoomCodeUtil
├── backend-ai/
│   ├── index.js                                 # Express server untuk AI Co-Pilot
│   ├── index.test.js                            # Unit & integration test backend (node:test)
│   ├── package.json
│   └── .env.example
├── database.rules.json                          # Security rules Firebase Realtime Database
└── gradle/libs.versions.toml                    # Version catalog dependensi Android
```

---

## Prasyarat & Cara Menjalankan

### 1. Aplikasi Android
**Prasyarat:**
- Android Studio terbaru dengan JDK 11+ dan Android SDK 37.
- Proyek Firebase dengan **Authentication (Google Sign-In)** dan **Realtime Database** aktif.

**Langkah Setup:**
1. Letakkan file `google-services.json` dari Firebase Console ke dalam direktori `app/`.
2. Terapkan aturan keamanan database dari [database.rules.json](database.rules.json) ke Firebase Realtime Database.
3. (Opsional) Atur URL backend AI di `gradle.properties` bila tidak memakai default emulator (`http://10.0.2.2:8000/`):
   ```properties
   KONCODALAN_AI_URL_DEBUG=http://10.0.2.2:8000/
   KONCODALAN_AI_URL_RELEASE=https://api.koncodalan.app/
   ```
4. Build APK debug:
   ```bash
   ./gradlew assembleDebug
   ```

### 2. Backend AI (`backend-ai/`)
**Prasyarat:** Node.js 18+ dan API Key dari Google AI Studio.

```bash
cd backend-ai
cp .env.example .env
# Isi GEMINI_API_KEY (dan FIREBASE_PROJECT_ID jika REQUIRE_AUTH=true)
npm install
npm start
```

**Variabel Lingkungan Utama (`.env`):**
| Variabel | Default | Deskripsi |
| :--- | :--- | :--- |
| `GEMINI_API_KEY` | *(wajib)* | API key Google AI Studio |
| `GEMINI_MODEL` | `gemini-2.5-flash` | Model Gemini yang digunakan |
| `PORT` | `8000` | Port HTTP server |
| `OVERPASS_API_URL` | `https://overpass-api.de/api/interpreter` | Endpoint Overpass untuk data POI |
| `REQUIRE_AUTH` | `false` | Set `true` di produksi untuk verifikasi RS256 Firebase ID Token |
| `FIREBASE_PROJECT_ID` | *(kosong)* | Project ID Firebase saat `REQUIRE_AUTH=true` |
| `RATE_LIMIT_MAX` | `30` | Maksimum request per jendela waktu per pengguna/IP |
| `RATE_LIMIT_WINDOW_MS` | `60000` | Durasi jendela *rate limit* (ms) |
| `ALLOWED_ORIGINS` | *(kosong)* | Daftar origin CORS (dipisah koma) |

---

## Skema Data & Endpoint

### Firebase Realtime Database
```text
rooms/
└── {roomCode}/
    ├── meta/          # roomCode, hostUid, status (WAITING/ACTIVE/FINISHED), destinationName, destLat/Lng, separationThresholdMeters, sweeperUid
    ├── members/       # Hanya dapat dibaca anggota room (privasi lokasi)
    │   └── {uid}/     # uid, name, vehicleType, lat, lng, bearing, speed, status, online, lastUpdated (ServerValue.TIMESTAMP)
    ├── transits/      # Titik singgah (PENDING / APPROVED / REJECTED / COMPLETED)
    ├── hazards/       # Laporan hambatan jalan (type, lat, lng, reportedBy, timestamp)
    └── broadcasts/    # Antrean pesan suara/teks append-only
```

### Room Database (`trip_history`, v5)
Menyimpan `roomCode`, `destinationName`, `timestamp`, `totalDistanceKm`, `durationMinutes`, `avgSpeedKmh`, `maxSpeedKmh`, `memberCount`, `sosCount`, `hazardCount`, `role`, `vehicleType`, `transitSummary`, `aiDebriefJson` (cache evaluasi AI lokal), dan `routeTraceJson` (jejak rute aktual untuk Kartu Story PNG di `StoryPreviewActivity`).

### Endpoint Backend AI
- `GET /` — *Health check* status layanan dan model aktif.
- `POST /ask-copilot` *(alias: `/api/voice-dispatch`)* — Memproses kalimat bebas/kompleks PTT (`temperature: 0.2`) dan mengembalikan respons terstruktur JSON siap TTS.
- `POST /find-transit` *(alias: `/api/transit/recommend`)* — Mencari POI nyata terdekat via Overpass/Nominatim (mengembalikan `404` bila tidak ditemukan, tidak pernah mengarang koordinat).
- `POST /api/convoy-briefing` — Briefing pra-perjalanan di lobi dilengkapi cuaca tujuan *real-time* dari Open-Meteo.
- `POST /api/trip-debrief` — Evaluasi pasca-perjalanan berbasis 3 pilar skor lokal, peran pengendara, dan ringkasan siap bagikan.

---

## Pengujian (*Testing*)

### Android Unit & Instrumented Tests
Mencakup pengujian formasi konvoi & celah berurutan (`ConvoyMonitorTest`, `ConvoyViewModelTest`), ambang batas & *cooldown* deteksi benturan (`CrashDetectorTest`), validasi kode room & deep link (`RoomCodeUtilTest`), pemecahan rute 2-segmen & filter koridor sejalur (`RouteManagerTest`), navigasi progresif (`TurnByTurnTrackerTest`), *Confidence Gate* suara lokal (`LocalVoiceRouterTest`), kalkulasi debrief (`TripDebriefCalculatorTest`), Lab Simulasi Offline (`OfflineDemoEngineTest`), model alur pengguna (`UserFlowModelsTest`), serta ekspor Story Card PNG (`StoryExportTest`):
```bash
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
```

### Backend AI & Firebase Functions Tests
Mencakup validasi sanitasi *prompt*, *rate limiter*, verifikasi RS256, CORS, pengujian HTTP endpoint (`ask-copilot`, `find-transit`, `convoy-briefing`, `trip-debrief`), serta TTL cleanup & kontrak `database.rules.json`:
```bash
npm --prefix backend-ai test
npm --prefix firebase-functions test
```

---

## Catatan Keamanan, Izin & Produksi
- **Privasi Lokasi RTDB:** Akses baca non-anggota di [database.rules.json](database.rules.json) dibatasi hanya pada node `meta` untuk proses gabung room; node `members`, `transits`, `hazards`, dan `broadcasts` hanya dapat dibaca anggota room.
- **Izin Runtime Minimalis:** Lokasi (`ACCESS_FINE_LOCATION`) diminta saat membuka peta; notifikasi (`POST_NOTIFICATIONS`) saat masuk mode konvoi (`ForegroundService` bertipe `location` tanpa perlu `ACCESS_BACKGROUND_LOCATION`); mikrofon (`RECORD_AUDIO`) saat pertama kali menggunakan PTT.
- **Autentikasi & Proxy Server:** Saat `REQUIRE_AUTH=true`, server mewajibkan `FIREBASE_PROJECT_ID` (fail-closed) dan mengaktifkan `trust proxy` agar *rate limiter* membaca IP klien asli di belakang reverse proxy.
- **Layanan Peta Publik:** Endpoint publik OSRM/Nominatim/Overpass/Photon/OSM Tile cocok untuk pengembangan & skala terbatas; untuk produksi skala besar disarankan memakai *self-hosted* OSRM/tile server atau penyedia komersial.
