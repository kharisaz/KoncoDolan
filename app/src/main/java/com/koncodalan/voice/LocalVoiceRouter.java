package com.koncodalan.voice;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Router perintah suara lokal berkecepatan tinggi (0 ms, tanpa AI) menggunakan strategi
 * 3-Bucket Ringkas + Confidence Gate (filter negasi/lampau & batas <= 8 kata).
 *
 * Perintah singkat & lugas dieksekusi instan di HP; kalimat santai, panjang, mengandung negasi,
 * atau butuh penalaran otomatis diteruskan ke AI Co-Pilot.
 */
public final class LocalVoiceRouter {

    public enum Action {
        FIND_POI,
        REPORT_HAZARD,
        STATUS_BRIEFING,
        ROUTE_TO_AI
    }

    public static final class Decision {
        public final Action action;
        public final String category;

        public Decision(Action action, String category) {
            this.action = action;
            this.category = category;
        }
    }

    private static final int MAX_LOCAL_WORDS = 8;

    private static final Set<String> GUARD_WORDS = new HashSet<>(Arrays.asList(
            "sudah", "udah", "tadi", "kemarin", "jangan", "nggak", "gak", "ga", "tidak", "bukan", "belum",
            "apakah", "apa", "gimana", "bagaimana", "cuaca", "prakiraan", "suhu", "ramalan"
    ));

    private static final Set<String> ACTION_WORDS = new HashSet<>(Arrays.asList(
            "cari", "carikan", "cariin", "butuh", "mau", "ingin", "pengen", "isi", "habis", "mepet",
            "tipis", "menipis", "terdekat", "depan", "ada", "lapor", "hati", "awas", "berapa", "sisa", "kapan"
    ));

    private static final Set<String> SPBU_WORDS = new HashSet<>(Arrays.asList(
            "spbu", "bensin", "bbm", "pertamina", "pertalite", "pertamax", "solar"
    ));
    private static final Set<String> MASJID_WORDS = new HashSet<>(Arrays.asList(
            "masjid", "mushola", "musholla", "sholat", "salat", "solat"
    ));
    private static final Set<String> RESTORAN_WORDS = new HashSet<>(Arrays.asList(
            "makan", "restoran", "resto", "warung", "lapar", "laper", "kopi", "kafe", "ngopi"
    ));
    private static final Set<String> BENGKEL_WORDS = new HashSet<>(Arrays.asList(
            "bengkel", "bocor", "mogok", "tambal", "servis", "service", "dealer"
    ));
    private static final Set<String> STATUS_WORDS = new HashSet<>(Arrays.asList(
            "menit", "km", "jarak", "sampai", "nyampe", "tiba", "eta"
    ));

    private LocalVoiceRouter() {}

    public static Decision route(String rawTranscript) {
        if (rawTranscript == null || rawTranscript.trim().isEmpty()) {
            return new Decision(Action.ROUTE_TO_AI, "");
        }
        String normalized = rawTranscript.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s-]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.isEmpty()) {
            return new Decision(Action.ROUTE_TO_AI, "");
        }

        String[] tokens = normalized.split(" ");
        // Kalimat panjang (> 8 kata) -> serahkan ke AI Co-Pilot agar dipahami natural
        if (tokens.length > MAX_LOCAL_WORDS) {
            return new Decision(Action.ROUTE_TO_AI, "");
        }

        Set<String> tokenSet = new HashSet<>();
        for (String t : tokens) {
            // Pisahkan kata ber-strip seperti "hati-hati"
            for (String sub : t.split("-")) {
                if (!sub.isEmpty()) tokenSet.add(sub);
            }
        }

        // Guard: jika ada kata negasi/lampau ("tadi udah isi bensin", "jangan berhenti"), serahkan ke AI
        for (String g : GUARD_WORDS) {
            if (tokenSet.contains(g)) {
                return new Decision(Action.ROUTE_TO_AI, "");
            }
        }

        boolean hasAction = intersects(tokenSet, ACTION_WORDS);

        // 1. Lapor Hambatan (jelas)
        if (hasAction || tokens.length <= 4) {
            if (tokenSet.contains("lubang") || tokenSet.contains("berlubang")) {
                return new Decision(Action.REPORT_HAZARD, "LUBANG");
            }
            if (tokenSet.contains("macet") || tokenSet.contains("padat")) {
                return new Decision(Action.REPORT_HAZARD, "MACET");
            }
            if (tokenSet.contains("hujan") || tokenSet.contains("banjir")) {
                return new Decision(Action.REPORT_HAZARD, "HUJAN");
            }
        }

        // 2. Cari Singgah (wajib ada kata Aksi/Niat + Objek agar tidak salah picu)
        if (hasAction) {
            if (intersects(tokenSet, SPBU_WORDS)) {
                return new Decision(Action.FIND_POI, "SPBU");
            }
            if (intersects(tokenSet, MASJID_WORDS)) {
                return new Decision(Action.FIND_POI, "MASJID");
            }
            if (intersects(tokenSet, BENGKEL_WORDS)) {
                return new Decision(Action.FIND_POI, "BENGKEL");
            }
            if (intersects(tokenSet, RESTORAN_WORDS)) {
                return new Decision(Action.FIND_POI, "REST_AREA");
            }
            // 3. Cek ETA & Sisa Jarak
            if (intersects(tokenSet, STATUS_WORDS)) {
                return new Decision(Action.STATUS_BRIEFING, "ETA");
            }
        }

        // Default: kalimat santai/bebas/spesifik -> AI Co-Pilot
        return new Decision(Action.ROUTE_TO_AI, "");
    }

    private static boolean intersects(Set<String> a, Set<String> b) {
        for (String s : a) {
            if (b.contains(s)) return true;
        }
        return false;
    }
}
