package com.koncodalan.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koncodalan.data.local.TripHistoryEntity;
import java.util.Locale;

/**
 * Kalkulator deterministik lokal untuk 3 Pilar Skor Konvoi (Ritme, Kekompakan, Keselamatan)
 * serta fallback offline untuk Briefing Pra-Perjalanan & Debrief Pasca-Perjalanan.
 */
public final class TripDebriefCalculator {

    public static final class Scores {
        public final int paceScore;
        public final int cohesionScore;
        public final int safetyScore;

        public Scores(int paceScore, int cohesionScore, int safetyScore) {
            this.paceScore = paceScore;
            this.cohesionScore = cohesionScore;
            this.safetyScore = safetyScore;
        }
    }

    private TripDebriefCalculator() {}

    public static Scores computeScores(TripHistoryEntity trip) {
        if (trip == null) return new Scores(85, 85, 90);

        // 1. Ritme & Kecepatan (stabil jika puncak tidak terlalu jauh di atas rata-rata)
        int pace = 94;
        float spread = Math.max(0f, trip.maxSpeedKmh - trip.avgSpeedKmh);
        if (spread > 50f) pace -= 22;
        else if (spread > 35f) pace -= 12;
        else if (spread > 22f) pace -= 6;
        if (trip.maxSpeedKmh > 100f) pace -= 12;
        else if (trip.maxSpeedKmh > 85f) pace -= 6;
        pace = Math.max(45, Math.min(98, pace));

        // 2. Kekompakan Formasi
        int cohesion = 92;
        if (trip.memberCount >= 3 && trip.durationMinutes >= 15) cohesion = 90;
        if (trip.sosCount > 0) cohesion -= 15;
        if (trip.hazardCount > 2) cohesion -= 5;
        cohesion = Math.max(50, Math.min(98, cohesion));

        // 3. Keselamatan & Koordinasi
        int safety = 96;
        if (trip.sosCount > 0) safety -= Math.min(35, trip.sosCount * 20);
        if (trip.maxSpeedKmh > 95f) safety -= 10;
        safety = Math.max(40, Math.min(99, safety));

        return new Scores(pace, cohesion, safety);
    }

    public static String translateWmoWeatherCode(int code) {
        if (code == 0) return "Cerah";
        if (code == 1 || code == 2) return "Cerah Berawan";
        if (code == 3) return "Berawan";
        if (code == 45 || code == 48) return "Berkabut";
        if (code >= 51 && code <= 57) return "Gerimis";
        if (code >= 61 && code <= 65) return "Hujan";
        if (code >= 66 && code <= 67) return "Hujan Dingin";
        if (code >= 80 && code <= 82) return "Hujan Lokal";
        if (code >= 95) return "Hujan Petir";
        return "Berawan";
    }

    public static JsonObject buildOfflineBriefing(String destName, String vehicleType, int memberCount,
                                                  double distanceKm, double durationMin, String timeOfDay) {
        return buildOfflineBriefing(destName, vehicleType, memberCount, distanceKm, durationMin, timeOfDay, null);
    }

    public static JsonObject buildOfflineBriefing(String destName, String vehicleType, int memberCount,
                                                  double distanceKm, double durationMin, String timeOfDay,
                                                  String liveWeatherSummary) {
        boolean isNight = timeOfDay != null && timeOfDay.toLowerCase(Locale.ROOT).contains("malam");
        boolean hasLiveWeather = liveWeatherSummary != null && !liveWeatherSummary.trim().isEmpty();
        boolean isRain = hasLiveWeather && (liveWeatherSummary.toLowerCase(Locale.ROOT).contains("hujan")
                || liveWeatherSummary.toLowerCase(Locale.ROOT).contains("gerimis")
                || liveWeatherSummary.toLowerCase(Locale.ROOT).contains("petir"));
        boolean isCar = "MOBIL".equalsIgnoreCase(vehicleType);
        int recGap = (isNight || isRain) ? 300 : (memberCount >= 5 ? 350 : 500);
        String paceRange = isRain ? "35–45 km/j (jalan licin)"
                : (isNight ? "40–50 km/j (visibilitas malam)"
                : (isCar ? "50–65 km/j" : "45–55 km/j"));
        String sweeperNote = memberCount >= 3 ? " Tunjuk 1 Sweeper di barisan belakang." : "";
        String restPlan = distanceKm >= 50.0
                ? String.format(Locale.getDefault(), "Rute %.1f km disarankan 1 kali singgah SPBU/Restoran di tengah jalan.", distanceKm)
                : String.format(Locale.getDefault(), "Rute %.1f km (±%d mnt) cukup ditempuh langsung tanpa jeda panjang.",
                distanceKm, Math.max(1, Math.round(durationMin)));

        JsonObject obj = new JsonObject();
        obj.addProperty("headline", "Briefing " + memberCount + (isCar ? " Mobil" : " Motor") + " ke " + destName);
        obj.addProperty("weather_summary", hasLiveWeather ? liveWeatherSummary.trim() : "Mode Offline • Periksa cuaca lokal");
        obj.addProperty("pace_advice", "Jaga tempo stabil " + paceRange + " dengan jarak pisah " + recGap + " m." + sweeperNote);
        obj.addProperty("recommended_gap_meters", recGap);
        obj.addProperty("rest_plan", restPlan);
        JsonArray checklist = new JsonArray();
        checklist.add(isCar ? "Cek BBM, rem & air radiator" : "Cek BBM, rem & tekanan ban");
        checklist.add(isNight ? "Pastikan lampu utama & rem menyala" : "Pastikan spion & klakson normal");
        checklist.add(isRain ? "Siapkan jas hujan & jaga jarak rem" : "Aktifkan GPS & volume suara PTT");
        obj.add("checklist", checklist);
        String weatherPrefix = hasLiveWeather ? ("Cuaca tujuan " + liveWeatherSummary.trim() + ". ") : "";
        obj.addProperty("tts_script", weatherPrefix + "Briefing menuju " + destName + ": jaga kecepatan " + paceRange
                + " dan jarak pisah " + recGap + " meter." + sweeperNote);
        return obj;
    }

    public static JsonObject buildOfflineDebrief(TripHistoryEntity trip, Scores scores) {
        String dest = trip.destinationName != null ? trip.destinationName : "Tujuan";
        String vehLabel = "MOBIL".equalsIgnoreCase(trip.vehicleType) ? "mobil" : "motor";
        String role = trip.role != null ? trip.role : "HOST";
        int avgAll = Math.round((scores.paceScore + scores.cohesionScore + scores.safetyScore) / 3f);
        String verdict = avgAll >= 85 ? "Formasi Solid & Aman"
                : (avgAll >= 70 ? "Perjalanan Terkendali" : "Perlu Evaluasi Tempo");
        String stops = (trip.transitSummary != null && !trip.transitSummary.isEmpty())
                ? trip.transitSummary : "Langsung tanpa singgah";

        String summary = String.format(Locale.getDefault(),
                "Perjalanan %d %s menuju %s sejauh %.1f km selesai dalam %d menit dengan rata-rata %d km/j.",
                Math.max(1, trip.memberCount), vehLabel, dest, trip.totalDistanceKm,
                Math.max(1L, trip.durationMinutes), Math.round(trip.avgSpeedKmh));
        String paceNote = (trip.maxSpeedKmh > trip.avgSpeedKmh + 35f)
                ? String.format(Locale.getDefault(), "Kecepatan puncak %d km/j cukup jauh di atas rata-rata; jaga tarikan lebih halus.", Math.round(trip.maxSpeedKmh))
                : String.format(Locale.getDefault(), "Ritme kecepatan cukup stabil dengan puncak %d km/j.", Math.round(trip.maxSpeedKmh));
        String cohesionNote = scores.cohesionScore >= 80
                ? "Jarak antar anggota terjaga rapi sepanjang perjalanan."
                : "Tunggu barisan belakang setelah persimpangan agar formasi tetap menyatu.";
        String safetyNote = trip.sosCount == 0
                ? "Zero SOS — seluruh rombongan tiba dengan aman."
                : "Tercatat " + trip.sosCount + " kejadian darurat SOS; evaluasi kesiapan sebelum touring berikutnya.";
        String roleTip = "HOST".equalsIgnoreCase(role)
                ? "Sebagai Road Captain, pertahankan tempo konstan setelah lampu merah agar ekor rombongan cepat menyatu."
                : ("SWEEPER".equalsIgnoreCase(role)
                ? "Sebagai Sweeper, terus laporkan posisi ekor rombongan saat melewati persimpangan padat."
                : "Pertahankan jarak aman dan segera beri kabar lewat PTT jika butuh jeda istirahat.");

        String shareText = String.format(Locale.getDefault(),
                "📍 Laporan Konvoi KoncoDalan — %s\nPredikat: %s\n• %.1f km | %d mnt | %d %s\n• Rata-rata %d km/j (Puncak %d km/j)\n• Skor: Ritme %d • Kekompakan %d • Keselamatan %d\n• Singgah: %s",
                dest, verdict, trip.totalDistanceKm, Math.max(1L, trip.durationMinutes),
                Math.max(1, trip.memberCount), vehLabel,
                Math.round(trip.avgSpeedKmh), Math.round(trip.maxSpeedKmh),
                scores.paceScore, scores.cohesionScore, scores.safetyScore, stops);

        JsonObject obj = new JsonObject();
        obj.addProperty("verdict", verdict);
        obj.addProperty("summary", summary);
        obj.addProperty("pace_note", paceNote);
        obj.addProperty("cohesion_note", cohesionNote);
        obj.addProperty("safety_note", safetyNote);
        obj.addProperty("role_tip", roleTip);
        obj.addProperty("share_text", shareText);
        return obj;
    }
}
