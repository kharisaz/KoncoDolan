package com.koncodalan.util;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Pattern;

public final class RoomCodeUtil {

    // Hindari karakter ambigu (0/O, 1/I/L) agar mudah dibaca & disebutkan lewat suara
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern VALID_CODE_PATTERN = Pattern.compile("^[A-Z0-9]{6}$");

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
