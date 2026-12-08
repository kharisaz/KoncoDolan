# KoncoDalan

**Platform Navigasi Peta Multiplayer dan Pemantauan Rombongan Kendaraan secara Real-Time Berbasis GPS, Sensor Perangkat, dan AI Co-Pilot.**

KoncoDalan dirancang untuk menggantikan cara koordinasi konvoi konvensional (seperti bolak-balik mengecek *Share Live Location* WhatsApp atau menelepon saat rombongan terputus) menjadi satu layar peta bersama dengan pemantauan status otomatis, pengaturan titik transit, dan koordinasi *hands-free*.

---

## 1. Konsep Produk & Arsitektur 3-Lapis

Aplikasi ini bekerja layaknya aplikasi peta reguler yang memiliki mode kolaboratif terintegrasi di balik akun pengguna:

1. **Lapis 1 — Peta Reguler (Default / Guest Mode)**
   Saat aplikasi dibuka, pengguna langsung melihat peta OpenStreetMap, titik lokasi GPS saat ini, kotak pencarian alamat, dan rute solo sederhana tanpa wajib login.
2. **Lapis 2 — Auth Gate (Pintu Masuk KoncoDalan)**
   Di layar peta utama terdapat tombol/tab **KoncoDalan**. Jika pengguna belum login, muncul *Bottom Sheet* untuk **Login dengan Google**. Jika sudah login, panel KoncoDalan langsung terbuka (menu *Buat Konvoi*, *Gabung via Kode/Link*, dan *Riwayat Perjalanan*).
3. **Lapis 3 — Mode Konvoi (On-Trip Layer)**
   Saat perjalanan dimulai, aplikasi tidak berpindah ke komponen peta baru, melainkan mengaktifkan **Layer KoncoDalan** di atas peta utama. Kotak pencarian berganti menjadi bar status rombongan, pin GPS seluruh anggota muncul *real-time*, serta tombol besar **Push-to-Talk (PTT)**, **Transit/Istirahat**, dan **SOS** tampil di layar.

---

## 2. Pemetaan Cakupan Materi Pemrograman Mobile

Rancangan fitur disusun agar mencakup seluruh komponen inti pengembangan Android Native (Java):

| Cakupan Materi | Implementasi di KoncoDalan |
| :--- | :--- |
| **UI/UX & Layout** | XML Layout, `ConstraintLayout`, `BottomSheetDialog`, `FloatingActionButton`, tema dinamis (Light/Dark). |
| **Hardware Sensors (4 Sensor)** | GPS, Accelerometer + Gyroscope, Ambient Light Sensor, dan Magnetometer (Kompas). |
| **Networking (REST API)** | Retrofit2 + Gson untuk pencarian alamat (Nominatim), routing multi-waypoint (OSRM), dan Mini-Backend AI. |
| **Real-Time DB & Auth** | Firebase Auth (Google Sign-In) & Firebase Realtime Database untuk sinkronisasi koordinat, status, dan transit. |
| **Local Storage** | Room Database (SQLite) untuk riwayat perjalanan (*Post-Trip*) & *cache offline*, serta `SharedPreferences` untuk pengaturan. |
| **Background Processing** | `ForegroundService` + Notifikasi permanen agar GPS dan deteksi benturan tetap hidup saat layar HP dimatikan. |
| **Speech & Audio** | Android `SpeechRecognizer` (STT) untuk tombol PTT dan `TextToSpeech` (TTS) untuk instruksi suara AI & info grup. |
| **Deep Linking** | Implicit Intent / App Links agar tautan undangan *room* dari WhatsApp langsung membuka aplikasi ke *lobby*. |

---

## 3. Hak Akses, Alur Kerja & Fitur Transit

### A. Hak Akses di Dalam Room
* **Host (Road Captain):** Membuat *room* (mendapat kode 6 karakter + tautan undangan), memilih jenis kendaraan (`MOTOR` / `MOBIL`) dan tujuan utama, memulai/mengakhiri konvoi, mengatur titik transit secara langsung, serta menyetujui/menolak *request* istirahat dari anggota maupun rekomendasi AI.
* **Anggota:** Bergabung via kode/tautan, memantau posisi dan urutan rombongan, menggunakan PTT untuk melapor atau berkomunikasi, mengirim *request* istirahat/transit, menandai hambatan jalan (*macet/lubang/hujan*), dan memicu status darurat.

### B. Alur Perjalanan (End-to-End)
1. **Pre-Trip (Lobby):** Host menentukan tujuan utama dan jenis kendaraan. Anggota bergabung memakai kode (misal `KNC482`) atau *deep link*. Host menekan **"Mulai Konvoi"** untuk mengunci rute bersama.
2. **On-Trip (Navigasi Aktif):**
   * Koordinat anggota diperbarui setiap 3–5 detik (atau jika berpindah > 10 meter).
   * Jika sinyal anggota terputus > 1 menit, penandanya tidak dihapus melainkan berubah menjadi abu-abu dengan label *Last Known Location* beserta waktunya.
   * **Komunikasi PTT + Log Chat:** Pengguna menekan 1 tombol besar mikrofon lalu berbicara. Suara diubah menjadi teks oleh HP, masuk ke panel *Log Chat*, dianalisis AI untuk menentukan apakah ada kendala/permintaan, lalu dibacakan ke seluruh anggota via TTS.
3. **Post-Trip (Ringkasan):** Saat Host mengakhiri konvoi, ringkasan perjalanan (total jarak, durasi, titik singgah, jumlah anggota, dan log kejadian) otomatis disimpan ke Room Database lokal.

### C. Fitur Request Istirahat & Atur Transit (Multi-Waypoint)
Rombongan dapat menyisipkan titik singgah sementara (SPBU, Masjid, Rest Area/Parkir Luas, Tempat Makan) tanpa menghapus tujuan utama:
1. **Request dari Anggota:** Anggota menekan tombol cepat **Request Singgah** (pilih kategori) atau bicara lewat PTT (*"Cari masjid dulu buat sholat"* / *"Bensin tinggal 1 bar"*). Sistem mencarikan 1 lokasi terbaik searah rute lalu mengirim **Approval Card** ke layar Host.
2. **Atur Langsung oleh Host:** Host menekan tombol **Tambah Transit** dan memilih kategori tempat. AI mempertimbangkan jenis dan jumlah kendaraan (misal untuk rombongan mobil, diprioritaskan SPBU besar atau masjid dengan parkir luas).
3. **Broadcast & Update Rute Serentak:** Begitu Host menyetujui/memilih titik transit:
   * Rute OSRM di peta seluruh anggota otomatis berubah menjadi rute bertingkat: `Posisi Sekarang -> Titik Transit -> Tujuan Utama`.
   * Pin transit khusus muncul di peta dan **TTS semua anggota** membacakan: *"Info dari Host: Rombongan akan singgah di [Nama Tempat], [Jarak] di depan. Rute diperbarui."*
   * Setelah selesai istirahat, Host menekan **"Lanjut ke Tujuan Utama"** untuk menghapus *waypoint* transit.

### D. Manajemen Izin (Runtime Permissions Bertahap)
* **Masuk Peta Reguler:** Minta izin `ACCESS_FINE_LOCATION`.
* **Tekan "Mulai Konvoi":** Minta izin `POST_NOTIFICATIONS` dan `ACCESS_BACKGROUND_LOCATION`.
* **Pertama Kali Tekan PTT:** Minta izin `RECORD_AUDIO`.

---

## 4. Spesifikasi 4 Sensor & Aturan Pemicu (Trigger Logic)

| Sensor | Fungsi di Aplikasi | Ambang Batas (Trigger) & Aksi Sistem |
| :--- | :--- | :--- |
| **1. GPS (Location)** | Pelacakan posisi, kecepatan, dan jarak pisah antar kendaraan. | • Kirim koordinat tiap 3–5 detik atau pindah > 10 m.<br>• **Terpisah:** Jarak anggota ke Host > 500 m selama > 30 detik -> pemicu *AI Group Strategist*.<br>• **Berhenti Mendadak:** Kecepatan = 0 km/jam selama > 2 menit saat rombongan melaju -> status kuning (*Berhenti*) + notifikasi suara ke Host. |
| **2. Accelerometer + Gyroscope** | Deteksi pengereman mendadak (*hard braking*) dan jatuh/benturan (*crash detection*). | • Jika resultan percepatan melewati ambang G-force ekstrem (misal > 2.8 G) diikuti orientasi miring/diam -> munculkan **dialog hitung mundur 10 detik** (*"Anda baik-baik saja? [Ya, Batalkan]"*).<br>• Jika tidak dibatalkan dalam 10 detik -> status berubah merah (**SOS**) di peta semua anggota + alarm TTS. |
| **3. Ambient Light Sensor** | Penyesuaian kenyamanan layar saat masuk terowongan atau malam hari. | • Jika intensitas cahaya < 20 lux secara konsisten selama 3 detik -> tema peta dan UI otomatis beralih ke **Dark Mode**.<br>• Kembali ke Light Mode saat cahaya > 50 lux. |
| **4. Magnetometer (Kompas)** | Menentukan arah hadap (*bearing*) kendaraan di peta. | • Nilai azimuth (0°–360°) dikirim bersama koordinat GPS agar ikon panah setiap anggota menghadap arah gerak sebenarnya di peta. |

---

## 5. Arsitektur Teknis & Tech Stack (Android Java)

### A. Pilihan Teknologi (100% Gratis / Tanpa Billing Kartu Kredit)

| Lapisan | Teknologi | Peran |
| :--- | :--- | :--- |
| **Mobile App** | **Android Native (Java 11/17 + XML)** | Implementasi UI, 4 sensor, `ForegroundService`, STT/TTS bawaan Android. |
| **Peta & Routing** | **OSMDroid + OSRM + Nominatim** | Peta OpenStreetMap, *geocoding* pencarian alamat, dan rute *multi-waypoint*. |
| **Auth & Real-Time** | **Firebase Auth (Google) + Firebase RTDB** | Login akun Google dan sinkronisasi koordinat/status latensi rendah. |
| **Local Storage** | **Room (SQLite) + SharedPreferences** | Riwayat perjalanan *Post-Trip*, *cache* saat *offline*, dan pengaturan jarak pisah. |
| **Networking** | **Retrofit2 + Gson** | Panggilan REST API asinkron ke OSRM, Nominatim, dan Mini-Backend AI. |
| **Mini-Backend AI** | **FastAPI (Python)** atau **Express (Node.js)** + **Gemini API** + **Overpass API** | Otak *cloud-centric* yang mengambil data POI nyata lalu meminta AI memilih rekomendasi terbaik. |

### B. Struktur Package Android (`com.koncodalan`)

```text
com.koncodalan
├── ui/                 # MainActivity (Peta + Layer Konvoi), AuthBottomSheet, LobbyBottomSheet, HistoryActivity
├── map/                # OsmMapHelper, RouteManager (OSRM Multi-Waypoint), MockGpsSimulator
├── sensor/             # ConvoyForegroundService, CrashDetector, LightSensorHelper, CompassHelper
├── voice/              # VoicePttHelper (SpeechRecognizer), TtsManager (TextToSpeech)
└── data/
    ├── local/          # AppDatabase, TripHistoryDao, TripHistoryEntity (Room SQLite)
    └── remote/         # FirebaseRoomManager, AiApiService, RetrofitClient, model/ (POJO)
```

### C. Dependensi Utama (`app/build.gradle`)

```gradle
dependencies {
    // UI & Material
    implementation 'com.google.android.material:material:1.12.0'
    implementation 'androidx.constraintlayout:constraintlayout:2.1.4'

    // Peta OpenStreetMap
    implementation 'org.osmdroid:osmdroid-android:6.1.18'

    // Lokasi GPS
    implementation 'com.google.android.gms:play-services-location:21.3.0'

    // Firebase (Auth Google + Realtime DB)
    implementation platform('com.google.firebase:firebase-bom:33.5.1')
    implementation 'com.google.firebase:firebase-auth'
    implementation 'com.google.firebase:firebase-database'
    implementation 'com.google.android.gms:play-services-auth:21.2.0'

    // Networking (OSRM, Nominatim, Mini-Backend AI)
    implementation 'com.squareup.retrofit2:retrofit:2.11.0'
    implementation 'com.squareup.retrofit2:converter-gson:2.11.0'

    // Local Storage (Room - Java menggunakan annotationProcessor)
    def room_version = "2.6.1"
    implementation "androidx.room:room-runtime:$room_version"
    annotationProcessor "androidx.room:room-compiler:$room_version"
}
```

### D. Catatan Teknis Khusus Java
1. **OSMDroid User-Agent:** Wajib panggil `Configuration.getInstance().setUserAgentValue(getPackageName());` sebelum `setContentView()` agar peta tidak tampil kotak abu-abu.
2. **Room Threading:** Semua operasi `insert`/`query` ke Room wajib dijalankan di *background thread* via `Executors.newSingleThreadExecutor()`, lalu kembalikan pembaruan UI melalui `runOnUiThread()`.
3. **Lifecycle & Memory Leak:** Lepas `ValueEventListener` Firebase dan hentikan `ConvoyForegroundService` saat keluar *room*. Daftarkan *Ambient Light* dan *Magnetometer* di `onResume()` dan lepas di `onPause()`.

---

## 6. Skema Database

### A. Firebase Realtime Database (Live Sync)

```json
{
  "rooms": {
    "KNC482": {
      "meta": {
        "hostId": "uid_host",
        "status": "ACTIVE",
        "vehicleType": "MOTOR",
        "destination": { "name": "Alun-Alun Batu, Malang", "lat": -7.8711, "lng": 112.5269 },
        "maxDistanceMeter": 500,
        "createdAt": 1733570000
      },
      "members": {
        "uid_host": {
          "name": "Aris",
          "photoUrl": "https://...",
          "lat": -7.2819,
          "lng": 112.7953,
          "bearing": 180.5,
          "speedKmh": 45,
          "condition": "OK",
          "lastUpdated": 1733570015
        }
      },
      "hazards": {
        "hz_01": {
          "type": "MACET",
          "lat": -7.3500,
          "lng": 112.7200,
          "reportedBy": "Aris",
          "timestamp": 1733570100
        }
      },
      "transitPoint": {
        "poiName": "SPBU Pertamina 54.612.11",
        "category": "SPBU",
        "lat": -7.4120,
        "lng": 112.7110,
        "requestedBy": "Alfa",
        "reason": "Bensin Alfa menipis, SPBU searah 1,2 km di depan.",
        "voiceText": "Info dari Host: Rombongan akan singgah di SPBU Pertamina 1,2 kilometer di depan. Rute diperbarui.",
        "status": "APPROVED"
      },
      "logs": {
        "log_01": { "sender": "AI", "text": "Konvoi dimulai menuju Batu.", "timestamp": 1733570000 }
      }
    }
  }
}
```
*Keterangan nilai `transitPoint.status`:* `REQUESTED` (menunggu persetujuan Host), `APPROVED` (aktif menjadi *waypoint* di rute semua anggota), `COMPLETED` (selesai istirahat, kembali ke rute utama).

### B. Local Storage — Room Database (`trip_history`)
* `id` (`int`, Primary Key AutoGenerate)
* `roomCode` (`String`)
* `destinationName` (`String`)
* `startTime` (`long`)
* `endTime` (`long`)
* `totalDistanceKm` (`double`)
* `memberCount` (`int`)
* `logSummaryJson` (`String` — menyimpan ringkasan transit dan kejadian penting selama perjalanan)

---

## 7. Kontrak Mini-Backend AI & Anti-Halusinasi

Prinsip kerja AI adalah **Server-Fetch dulu, baru AI memilih**. LLM tidak pernah menebak nama tempat dari memorinya, melainkan memilih 1 lokasi terbaik dari daftar POI nyata yang diambil server melalui **Overpass API**.

### A. Endpoint REST API
1. **`POST /api/voice-dispatch`**
   * **Input:** `roomCode`, `senderName`, `transcript` (hasil STT), `memberLatLng`, `vehicleType`, `memberCount`.
   * **Proses:** AI mengklasifikasikan *intent* (`LOW_FUEL`, `FLAT_TIRE`, `REQUEST_REST`, `HAZARD`, `STATUS_CHECK`, atau `GENERAL_CHAT`). Jika butuh lokasi singgah, server *query* Overpass API radius 3 km searah rute.
   * **Output JSON:** `{ "intent", "newCondition", "transitSuggestion": { "poiName", "category", "lat", "lng", "reason" }, "voiceResponse" }`.
2. **`POST /api/transit/recommend`**
   * **Input:** `hostLatLng`, `destLatLng`, `category` (`SPBU`, `MASJID`, `REST_AREA`, `MAKAN`), `vehicleType`, `memberCount`, `triggerReason` (misal `"REGROUP"` saat ada anggota tertinggal atau `"HOST_MANUAL"`).
   * **Proses:** Server *query* Overpass API sesuai kategori, lalu AI memilih 1 titik paling aman dan searah.
   * **Output JSON:** `{ "poiName", "category", "lat", "lng", "reason", "voiceText" }`.

### B. Pemetaan Kategori ke Tag Overpass API
* **SPBU:** `amenity=fuel`
* **Masjid / Mushola:** `amenity=place_of_worship`
* **Rest Area / Parkir Luas:** `highway=rest_area` atau `amenity=parking`
* **Tempat Makan:** `amenity=restaurant` atau `amenity=cafe`

### C. Routing Multi-Waypoint OSRM
Saat `transitPoint.status == "APPROVED"`, Android cukup memanggil endpoint OSRM dengan menyisipkan koordinat transit di tengah:
```text
https://router.project-osrm.org/route/v1/driving/{startLng},{startLat};{transitLng},{transitLat};{destLng},{destLat}?overview=full&geometries=polyline
```

### D. Template System Prompt AI Co-Pilot
```text
Kamu adalah AI Co-Pilot untuk aplikasi konvoi kendaraan KoncoDalan.
Tugasmu:
1. Analisis transkrip suara pengendara atau kondisi rombongan.
2. Jika daftar kandidat tempat (POI) diberikan, WAJIB pilih HANYA dari daftar tersebut berdasarkan kesesuaian jenis kendaraan, jumlah anggota, dan posisi searah rute. Jangan mengarang nama tempat.
3. Balas HANYA dalam format JSON valid sesuai skema yang diminta tanpa teks tambahan.
4. Buat field "voiceResponse" dalam Bahasa Indonesia yang santai, jelas, dan maksimal 2 kalimat pendek agar aman didengarkan saat berkendara.
```

---

## 8. Pembagian Tugas Tim (3 Orang) & Alur Kerja Paralel

Proyek ini **tidak dikerjakan secara tunggu-tungguan**, melainkan **paralel** dengan memisahkan *package* dan mengunci kontrak data (POJO + *interface*) sejak hari pertama.

### Ringkasan Peran

| Anggota | Fokus Peran | Area Kerja (*Package*) | Cara Tes Mandiri (Tanpa Menunggu Tim Lain) |
| :--- | :--- | :--- | :--- |
| **Orang 1** | Map, UI Utama & Mode Demo | `ui/`, `map/` | Pakai data *dummy* (3 koordinat *hardcoded*) untuk mengetes *marker*, rute OSRM, dan transisi UI. |
| **Orang 2** | Sensor, Background Service & Local DB | `sensor/`, `data/local/` | Pakai `Activity` tes sementara & `Logcat` untuk menguji 4 sensor, dialog SOS 10 detik, dan Room DB. |
| **Orang 3** | Firebase, Voice & Mini-Backend AI | `voice/`, `data/remote/`, + *Backend* | Tes API Gemini + Overpass via Postman/Thunder Client; tes Login, RTDB, & STT/TTS di layar tes sederhana. |

---

### Detail Jobdesc Per Anggota

#### Orang 1 — Map, UI Utama & Mode Simulasi
* Setup **OSMDroid** di `MainActivity` (Peta Reguler, tombol *re-center* GPS, pencarian alamat via Nominatim, dan gambar *polyline* rute solo via OSRM).
* Membangun transisi UI dari **Peta Reguler -> Mode Konvoi** (bar status urutan rombongan & jarak pisah, tombol besar PTT, tombol Request/Atur Transit, tombol SOS, *Approval Card* untuk Host, dan panel *Log Chat*).
* Implementasi *routing* **OSRM Multi-Waypoint** ketika `transitPoint` berstatus `APPROVED` beserta *marker* khusus titik transit dan *hazards*.
* Merender *marker* seluruh anggota secara *real-time* (foto/inisial, rotasi arah hadap dari kompas, perubahan warna status: Biru/Hijau = OK, Kuning = Berhenti/Kendala, Merah = SOS, Abu-abu = Sinyal Hilang).
* Membangun **Mode Simulasi (Mock GPS)** berisi 2–3 bot bergerak otomatis menyusuri rute + tombol pemicu skenario demo di dalam kelas.

#### Orang 2 — Sensor, Background Service & Local Storage
* Membangun **`ConvoyForegroundService`** + notifikasi permanen agar `FusedLocationProviderClient` (GPS) tetap aktif saat layar HP dikunci, lengkap dengan *throttling* (3–5 detik / pindah > 10 m).
* Implementasi **Accelerometer + Gyroscope (`CrashDetector`)**: mendeteksi benturan/rem mendadak ekstrem dan memicu *callback* dialog hitung mundur **10 detik** sebelum mengirim status SOS.
* Implementasi **Ambient Light Sensor (`LightSensorHelper`)** untuk *auto Dark Mode* dan **Magnetometer (`CompassHelper`)** untuk mengambil nilai *bearing* (azimuth).
* Menangani alur **Runtime Permissions** secara bertahap (Lokasi, Background Location, Notifikasi, Mikrofon).
* Setup **Room Database (`SQLite`)** untuk menyimpan riwayat perjalanan (*Post-Trip*) dan *cache* lokasi terakhir saat *offline*, serta membangun layar **Riwayat Perjalanan (`HistoryActivity`)**.

#### Orang 3 — Cloud Sync, Voice & Mini-Backend AI
* Setup **Firebase Auth (Google)** dan *Auth Gate* saat menekan menu KoncoDalan.
* Setup **Firebase Realtime Database (`FirebaseRoomManager`)**: pembuatan *room* (generate kode 6 karakter), gabung *room* via kode atau **Deep Link**, serta *listener* untuk `members`, `hazards`, `transitPoint`, dan `logs`.
* Implementasi **Voice PTT (`SpeechRecognizer`)** dan **TTS (`TextToSpeech`)** agar hasil AI maupun info transit dari Host otomatis dibacakan melalui speaker HP.
* Membangun dan men-*deploy* **Mini-Backend** (FastAPI atau Express.js di Render/Railway) dengan 2 endpoint (`/api/voice-dispatch` dan `/api/transit/recommend`) yang terhubung ke **Overpass API** dan **Gemini API**.
* Setup **Retrofit2** di Android agar aplikasi dapat memanggil Mini-Backend AI.

---

### Aturan Git & Sinkronisasi (Anti Merge Conflict)
1. **Kontrak Hari Pertama:** Sebelum berpisah *branch*, susun dan *push* bersama di `main`: `build.gradle`, `AndroidManifest.xml`, serta kelas model POJO (`Member.java`, `RoomMeta.java`, `TransitPoint.java`, `AiResponse.java`).
2. **Isolasi `MainActivity.java`:** Hanya **Orang 1** yang mengubah layout utama (`activity_main.xml`). Orang 2 dan Orang 3 menyediakan kelas *helper* berbasis *interface/callback* (misal `onLocationChanged()`, `onCrashDetected()`, `onLightModeChanged(boolean)`, `onTransitUpdated(TransitPoint)`), lalu Orang 1 memasangkannya ke UI.
3. **Jadwal 3 Fase Merge:**
   * **Fase 1 (Pondasi):** Peta OSM jalan + GPS Service jalan + Auth Google & Firebase Room jalan -> *Merge 1* (2 HP bisa saling melihat posisi di peta).
   * **Fase 2 (Fitur Inti):** UI Konvoi & Multi-Waypoint + 3 sensor lain & Room DB + PTT/TTS & Backend AI -> *Merge 2* (seluruh fitur utama dan transit berjalan).
   * **Fase 3 (Finishing & Demo):** Mode Simulasi Mock GPS + uji *offline cache* & *false alarm* + *tuning prompt* AI & Deep Link -> *Merge Final*.

---

## 9. Strategi Demo di Dalam Kelas (Anti Gagal)

Karena sinyal GPS sering meleset di dalam ruangan, siapkan tombol tersembunyi **Demo Mode** untuk mendemonstrasikan seluruh fitur secara langsung di hadapan dosen:

1. **Skenario 1 — Peta Reguler ke Konvoi:** Tunjukkan peta reguler -> klik **KoncoDalan** -> login Google -> buat *room* -> HP kedua gabung via kode/link -> kedua pin langsung muncul di peta yang sama.
2. **Skenario 2 — Mode Simulasi Tertinggal (AI Strategist):** Aktifkan 2 bot bergerak menyusuri rute Surabaya–Malang. Klik tombol simulasi *"Buat Bot Tertinggal > 500m"*. Sistem otomatis memanggil backend AI, memilih 1 SPBU/rest area searah, dan membacakan instruksinya via TTS.
3. **Skenario 3 — Request Istirahat & Transit:** Dari HP Anggota, tekan tombol **PTT** lalu ucapkan *"Cari masjid terdekat buat istirahat"*. *Approval Card* muncul di HP Host -> Host klik **Setujui** -> rute OSRM di kedua HP langsung berbelok melewati masjid sebelum ke tujuan utama + TTS berbunyi.
4. **Skenario 4 — Bukti Sensor Fisik Langsung:**
   * **Ambient Light:** Tutup bagian atas layar HP dengan tangan -> tema peta otomatis berubah ke **Dark Mode**.
   * **Accelerometer + Gyroscope:** Goyangkan/hentakkan HP dengan keras -> dialog hitung mundur 10 detik muncul -> biarkan habis -> status berubah merah (**SOS**) di peta HP lain.
   * **Magnetometer:** Putar arah HP -> ikon panah di peta ikut berputar.
   * **Local Storage:** Akhiri konvoi -> buka menu **Riwayat Perjalanan** untuk menunjukkan data tersimpan di Room SQLite.
