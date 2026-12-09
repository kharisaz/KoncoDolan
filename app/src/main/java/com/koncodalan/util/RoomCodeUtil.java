package com.koncodalan.util;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RoomCodeUtil {

    // Hindari karakter ambigu (0/O, 1/I/L) agar mudah dibaca & disebutkan lewat suara
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern VALID_CODE_PATTERN = Pattern.compile("^[A-Z0-9]{6}$");
    private static final Pattern INVITE_URL_CODE_PATTERN = Pattern.compile("(?i)(?:[?&]code=|/join/)([A-Z0-9]{6})\\b");
    private static final Pattern INVITE_LABEL_CODE_PATTERN = Pattern.compile("(?i)kode\\s*room\\s*[:\\-]?\\s*([A-Z0-9]{6})\\b");
    private static final Pattern STANDALONE_CODE_PATTERN = Pattern.compile("\\b([A-Z0-9]{6})\\b");

    private RoomCodeUtil() {}

    public static String generateCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            int idx = SECURE_RANDOM.nextInt(ALPHABET.length());
            sb.append(ALPHABET.charAt(idx));
        }
        return sb.toString();
    }

    public static String normalize(String rawCode) {
        if (rawCode == null) return "";
        return rawCode.trim().toUpperCase(Locale.US).replaceAll("[^A-Z0-9]", "");
    }

    public static boolean isValid(String rawCode) {
        String normalized = normalize(rawCode);
        return VALID_CODE_PATTERN.matcher(normalized).matches();
    }

    /**
     * Ekstrak kode room 6 karakter dari clipboard yang bisa berisi kode mentah,
     * URL undangan (https://koncodalan.app/join?code=KNC482), atau teks undangan lengkap.
     */
    public static String extractInviteCode(String rawClipboard) {
        if (rawClipboard == null) return "";
        String trimmed = rawClipboard.trim();
        if (trimmed.isEmpty()) return "";

        Matcher urlMatcher = INVITE_URL_CODE_PATTERN.matcher(trimmed);
        if (urlMatcher.find() && urlMatcher.group(1) != null) {
            return urlMatcher.group(1).toUpperCase(Locale.US);
        }
        Matcher labelMatcher = INVITE_LABEL_CODE_PATTERN.matcher(trimmed);
        if (labelMatcher.find() && labelMatcher.group(1) != null) {
            return labelMatcher.group(1).toUpperCase(Locale.US);
        }
        String norm = normalize(trimmed);
        if (VALID_CODE_PATTERN.matcher(norm).matches()) {
            return norm;
        }
        // Cari token 6 karakter yang mengandung minimal 1 angka (pola kode room)
        Matcher tokenMatcher = STANDALONE_CODE_PATTERN.matcher(trimmed.toUpperCase(Locale.US));
        String firstToken = "";
        while (tokenMatcher.find()) {
            String candidate = tokenMatcher.group(1);
            if (candidate == null) continue;
            if (firstToken.isEmpty()) firstToken = candidate;
            if (candidate.matches(".*\\d.*")) {
                return candidate;
            }
        }
        return firstToken;
    }

    /**
     * Menghitung jarak Haversine (meter) antara 2 koordinat.
     */
    public static float distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double earthRadius = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return (float) (2.0 * earthRadius * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a)));
    }

    /**
     * Filter lonjakan GPS untuk akumulasi jarak tempuh aktual.
     * Mengembalikan jarak hop dalam meter jika valid, atau 0 jika noise/teleport.
     */
    public static float validGpsHopMeters(double prevLat, double prevLng,
                                          double newLat, double newLng,
                                          float accuracyMeters) {
        if (accuracyMeters > Constants.MAX_VALID_GPS_ACCURACY_METERS) {
            return 0f;
        }
        float hop = distanceMeters(prevLat, prevLng, newLat, newLng);
        if (hop < 3f || hop > Constants.MAX_VALID_GPS_HOP_METERS) {
            return 0f;
        }
        return hop;
    }

    public static String formatDistance(float meters) {
        if (meters >= 1000f) {
            return String.format(Locale.getDefault(), "%.1f km", meters / 1000f);
        }
        return Math.round(meters) + " m";
    }
}
