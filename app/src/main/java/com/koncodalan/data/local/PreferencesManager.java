package com.koncodalan.data.local;

import android.content.Context;
import android.content.SharedPreferences;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

public class PreferencesManager {

    public static final int THEME_AUTO = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private static final String PREFS_NAME = "koncodalan_prefs";
    private static final String KEY_LAST_LAT = "last_lat";
    private static final String KEY_LAST_LNG = "last_lng";
    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_EMERGENCY_CONTACT = "emergency_contact";
    private static final String KEY_EMERGENCY_NAME = "emergency_name";
    private static final String KEY_MAP_THEME_MODE = "map_theme_mode";
    private static final String KEY_SEPARATION_METERS = "separation_meters";
    private static final String KEY_AUTO_DRIVING_MODE = "auto_driving_mode";
    private static final String KEY_AUTO_OFFLINE_MAP_CACHE = "auto_offline_map_cache";
    private static final String KEY_FALSE_ALARM_COUNT = "false_alarm_count";
    private static final String KEY_PENDING_SOS_ROOM = "pending_sos_room";
    private static final String KEY_PENDING_SOS_LAT = "pending_sos_lat";
    private static final String KEY_PENDING_SOS_LNG = "pending_sos_lng";
    private static final String KEY_PENDING_SOS_SOURCE = "pending_sos_source";
    private static final String KEY_RECENT_PLACES = "recent_places_json";
    private static final String KEY_FAVORITE_PLACES = "favorite_places_json";
    private static final int MAX_RECENT_PLACES = 5;

    private final SharedPreferences prefs;
    private final Gson gson = new Gson();
    private final Type placeListType = new TypeToken<List<PlaceResult>>() {}.getType();
    private long lastLocationSavedAt = 0L;
    private double lastSavedLat = Double.NaN;
    private double lastSavedLng = Double.NaN;

    public PreferencesManager(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public double getLastLat() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_LAST_LAT, Double.doubleToLongBits(Constants.DEFAULT_LAT)));
    }

    public double getLastLng() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_LAST_LNG, Double.doubleToLongBits(Constants.DEFAULT_LNG)));
    }

    /**
     * Hemat I/O: hanya simpan koordinat ke disk maksimal setiap 30 detik atau jika berpindah > 50 meter.
     */
    public void saveLastLocationThrottled(double lat, double lng) {
        long now = System.currentTimeMillis();
        boolean timeReady = (now - lastLocationSavedAt) >= Constants.LOCATION_CACHE_THROTTLE_MS;
        boolean movedEnough = Double.isNaN(lastSavedLat)
                || RoomCodeUtil.distanceMeters(lastSavedLat, lastSavedLng, lat, lng)
                >= Constants.LOCATION_CACHE_MIN_DISTANCE_METERS;

        if (timeReady || movedEnough) {
            lastLocationSavedAt = now;
            lastSavedLat = lat;
            lastSavedLng = lng;
            prefs.edit()
                    .putLong(KEY_LAST_LAT, Double.doubleToLongBits(lat))
                    .putLong(KEY_LAST_LNG, Double.doubleToLongBits(lng))
                    .apply();
        }
    }

    public void clearCachedLocation() {
        prefs.edit().remove(KEY_LAST_LAT).remove(KEY_LAST_LNG).apply();
        lastSavedLat = Double.NaN;
        lastSavedLng = Double.NaN;
    }

    public boolean isOnboardingDone() {
        return prefs.getBoolean(KEY_ONBOARDING_DONE, false);
    }

    public void setOnboardingDone(boolean done) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply();
    }

    public String getEmergencyContactPhone() {
        return prefs.getString(KEY_EMERGENCY_CONTACT, "");
    }

    public String getEmergencyContactName() {
        return prefs.getString(KEY_EMERGENCY_NAME, "");
    }

    public void setEmergencyContact(String name, String phone) {
        prefs.edit()
                .putString(KEY_EMERGENCY_NAME, name != null ? name.trim() : "")
                .putString(KEY_EMERGENCY_CONTACT, phone != null ? phone.trim() : "")
                .apply();
    }

    public int getMapThemeMode() {
        return prefs.getInt(KEY_MAP_THEME_MODE, THEME_AUTO);
    }

    public void setMapThemeMode(int mode) {
        prefs.edit().putInt(KEY_MAP_THEME_MODE, mode).apply();
    }

    public float getSeparationThresholdMeters() {
        return prefs.getFloat(KEY_SEPARATION_METERS, Constants.DEFAULT_SEPARATION_METERS);
    }

    public void setSeparationThresholdMeters(float meters) {
        prefs.edit().putFloat(KEY_SEPARATION_METERS, meters).apply();
    }

    public boolean isAutoDrivingModeEnabled() {
        return prefs.getBoolean(KEY_AUTO_DRIVING_MODE, true);
    }

    public void setAutoDrivingModeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_DRIVING_MODE, enabled).apply();
    }

    public boolean isAutoOfflineMapCacheEnabled() {
        return prefs.getBoolean(KEY_AUTO_OFFLINE_MAP_CACHE, true);
    }

    public void setAutoOfflineMapCacheEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_OFFLINE_MAP_CACHE, enabled).apply();
    }

    public void savePendingSos(String roomCode, double lat, double lng, String source) {
        if (roomCode == null) return;
        prefs.edit()
                .putString(KEY_PENDING_SOS_ROOM, roomCode)
                .putLong(KEY_PENDING_SOS_LAT, Double.doubleToLongBits(lat))
                .putLong(KEY_PENDING_SOS_LNG, Double.doubleToLongBits(lng))
                .putString(KEY_PENDING_SOS_SOURCE, source != null ? source : Constants.SOS_SOURCE_MANUAL)
                .apply();
    }

    public boolean hasPendingSosForRoom(String roomCode) {
        if (roomCode == null) return false;
        return roomCode.equals(prefs.getString(KEY_PENDING_SOS_ROOM, ""));
    }

    public double getPendingSosLat() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_PENDING_SOS_LAT, Double.doubleToLongBits(getLastLat())));
    }

    public double getPendingSosLng() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_PENDING_SOS_LNG, Double.doubleToLongBits(getLastLng())));
    }

    public String getPendingSosSource() {
        return prefs.getString(KEY_PENDING_SOS_SOURCE, Constants.SOS_SOURCE_MANUAL);
    }

    public void clearPendingSos() {
        prefs.edit()
                .remove(KEY_PENDING_SOS_ROOM)
                .remove(KEY_PENDING_SOS_LAT)
                .remove(KEY_PENDING_SOS_LNG)
                .remove(KEY_PENDING_SOS_SOURCE)
                .apply();
    }

    public void recordFalseAlarmFeedback() {
        int current = prefs.getInt(KEY_FALSE_ALARM_COUNT, 0);
        prefs.edit().putInt(KEY_FALSE_ALARM_COUNT, current + 1).apply();
    }

    public void resetFalseAlarmCalibration() {
        prefs.edit().putInt(KEY_FALSE_ALARM_COUNT, 0).apply();
    }

    public int getFalseAlarmCount() {
        return prefs.getInt(KEY_FALSE_ALARM_COUNT, 0);
    }

    public List<PlaceResult> getRecentPlaces() {
        return readPlaceList(KEY_RECENT_PLACES);
    }

    public void addRecentPlace(PlaceResult place) {
        if (place == null) return;
        List<PlaceResult> list = readPlaceList(KEY_RECENT_PLACES);
        String key = place.getStableKey();
        list.removeIf(p -> p != null && key.equals(p.getStableKey()));
        list.add(0, place);
        if (list.size() > MAX_RECENT_PLACES) {
            list = new ArrayList<>(list.subList(0, MAX_RECENT_PLACES));
        }
        prefs.edit().putString(KEY_RECENT_PLACES, gson.toJson(list)).apply();
    }

    public List<PlaceResult> getFavoritePlaces() {
        return readPlaceList(KEY_FAVORITE_PLACES);
    }

    public boolean isFavoritePlace(PlaceResult place) {
        if (place == null) return false;
        String key = place.getStableKey();
        for (PlaceResult p : readPlaceList(KEY_FAVORITE_PLACES)) {
            if (p != null && key.equals(p.getStableKey())) return true;
        }
        return false;
    }

    public boolean toggleFavoritePlace(PlaceResult place) {
        if (place == null) return false;
        List<PlaceResult> list = readPlaceList(KEY_FAVORITE_PLACES);
        String key = place.getStableKey();
        boolean removed = list.removeIf(p -> p != null && key.equals(p.getStableKey()));
        if (!removed) {
            list.add(0, place);
        }
        prefs.edit().putString(KEY_FAVORITE_PLACES, gson.toJson(list)).apply();
        return !removed;
    }

    private List<PlaceResult> readPlaceList(String prefKey) {
        String raw = prefs.getString(prefKey, "");
        if (raw == null || raw.isEmpty()) return new ArrayList<>();
        try {
            List<PlaceResult> parsed = gson.fromJson(raw, placeListType);
            return parsed != null ? new ArrayList<>(parsed) : new ArrayList<>();
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }
}
