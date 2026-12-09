package com.koncodalan.util;

public final class Constants {

    private Constants() {}

    // URL layanan peta & routing (dapat dioverride di gradle.properties via BuildConfig)
    public static final String OSRM_BASE_URL = com.koncodalan.BuildConfig.OSRM_BASE_URL;
    public static final String NOMINATIM_BASE_URL = com.koncodalan.BuildConfig.NOMINATIM_BASE_URL;
    public static final String OVERPASS_BASE_URL = com.koncodalan.BuildConfig.OVERPASS_BASE_URL;
    public static final String PHOTON_BASE_URL = com.koncodalan.BuildConfig.PHOTON_BASE_URL;
    public static final String OSM_TILE_URL = com.koncodalan.BuildConfig.OSM_TILE_URL;
    public static final String NOMINATIM_USER_AGENT = "KoncoDalanApp/2.0 (https://koncodalan.app)";

    // Deep link & App link
    public static final String DEEP_LINK_SCHEME = "koncodalan";
    public static final String DEEP_LINK_HOST = "join";
    public static final String APP_LINK_BASE_URL = "https://koncodalan.app/join?code=";

    // Status room & anggota
    public static final String ROOM_WAITING = "WAITING";
    public static final String ROOM_ACTIVE = "ACTIVE";
    public static final String ROOM_FINISHED = "FINISHED";

    public static final String STATUS_OK = "OK";
    public static final String STATUS_STOPPED = "STOPPED";
    public static final String STATUS_LOW_FUEL = "LOW_FUEL";
    public static final String STATUS_REST_REQ = "REST_REQ";
    public static final String STATUS_SOS = "SOS";

    // Ambang batas sensor & konvoi
    public static final float DEFAULT_SEPARATION_METERS = 1000f;
    public static final long SEPARATION_DURATION_MS = 30_000L;
    public static final long STOPPED_DURATION_MS = 120_000L;
    public static final long SIGNAL_LOST_MS = 60_000L;
    public static final long HOST_OFFLINE_TAKEOVER_MS = 120_000L;
    public static final long ALERT_COOLDOWN_MS = 60_000L;

    // Mode berkendara & GPS
    public static final float DRIVING_MODE_SPEED_KMH = 20f;
    public static final float CRASH_MIN_PRIOR_SPEED_KMH = 15f;
    public static final float MAX_VALID_GPS_HOP_METERS = 250f;
    public static final float MAX_VALID_GPS_ACCURACY_METERS = 50f;
    public static final long LOCATION_CACHE_THROTTLE_MS = 30_000L;
    public static final float LOCATION_CACHE_MIN_DISTANCE_METERS = 50f;
    public static final long ROUTE_RECALC_DEBOUNCE_MS = 2_500L;
    public static final float OFF_ROUTE_THRESHOLD_METERS = 120f;
    public static final long OFF_ROUTE_COOLDOWN_MS = 30_000L;

    // SOS
    public static final long SOS_COUNTDOWN_MS = 10_000L;
    public static final String SOS_SOURCE_CRASH = "CRASH";
    public static final String SOS_SOURCE_MANUAL = "MANUAL";

    // Default koordinat awal (Surabaya)
    public static final double DEFAULT_LAT = -7.282356;
    public static final double DEFAULT_LNG = 112.794925;
    public static final double DEFAULT_DEST_LAT = -7.291347;
    public static final double DEFAULT_DEST_LNG = 112.739821;
    public static final String DEFAULT_DEST_NAME = "Taman Bungkul Surabaya";
}
