package com.koncodalan.map;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koncodalan.data.remote.RetrofitClient;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RouteStep;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.osmdroid.util.GeoPoint;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class RouteManager {

    public interface RouteCallback {
        void onRouteReady(List<GeoPoint> routePoints, double distanceKm, double durationMin, String nextTurnInstruction);
        default void onRouteStepsReady(List<RouteStep> steps) {}
        void onError(String message);
    }

    public interface PlaceListCallback {
        void onPlacesFound(List<PlaceResult> places);
        void onError(String message);
        default void onFallbackToNearest() {}
    }

    private static class CachedPoiEntry {
        final double lat;
        final double lng;
        final long timestampMs;
        final List<PlaceResult> results;

        CachedPoiEntry(double lat, double lng, long timestampMs, List<PlaceResult> results) {
            this.lat = lat;
            this.lng = lng;
            this.timestampMs = timestampMs;
            this.results = results;
        }
    }

    private static final long POI_CACHE_TTL_MS = 180_000L; // 3 menit
    private static final float POI_CACHE_MAX_SHIFT_METERS = 250f;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, CachedPoiEntry> poiCache = new HashMap<>();
    private long lastNominatimCallMs = 0L;
    private Call<JsonObject> activeRouteCall;
    private Call<JsonObject> activeOverpassCall;
    private Call<JsonObject> activeAlongRouteCall;
    private Call<JsonArray> activeNominatimPoiCall;
    private Call<JsonObject> activePhotonPoiCall;
    private Call<JsonObject> activePhotonCall;
    private Runnable pendingNominatimRunnable;

    private void cancelActivePoiCalls() {
        if (activeOverpassCall != null && !activeOverpassCall.isCanceled()) activeOverpassCall.cancel();
        if (activeAlongRouteCall != null && !activeAlongRouteCall.isCanceled()) activeAlongRouteCall.cancel();
        if (activeNominatimPoiCall != null && !activeNominatimPoiCall.isCanceled()) activeNominatimPoiCall.cancel();
        if (activePhotonPoiCall != null && !activePhotonPoiCall.isCanceled()) activePhotonPoiCall.cancel();
        if (pendingNominatimRunnable != null) {
            mainHandler.removeCallbacks(pendingNominatimRunnable);
            pendingNominatimRunnable = null;
        }
    }

    public void fetchRoute(List<GeoPoint> waypoints, RouteCallback callback) {
        if (waypoints == null || waypoints.size() < 2) {
            callback.onError("Minimal butuh 2 titik koordinat.");
            return;
        }
        if (activeRouteCall != null && !activeRouteCall.isCanceled()) {
            activeRouteCall.cancel();
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < waypoints.size(); i++) {
            GeoPoint p = waypoints.get(i);
            if (p == null || !Double.isFinite(p.getLatitude()) || !Double.isFinite(p.getLongitude())) {
                callback.onError("Koordinat rute tidak valid.");
                return;
            }
            sb.append(p.getLongitude()).append(",").append(p.getLatitude());
            if (i < waypoints.size() - 1) sb.append(";");
        }

        activeRouteCall = RetrofitClient.getOsrmService()
                .getOsrmRoute(sb.toString(), "full", "geojson", true);
        activeRouteCall.enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                if (call.isCanceled()) return;
                if (!response.isSuccessful() || response.body() == null) {
                    callback.onError("Gagal mengambil rute dari server peta.");
                    return;
                }
                try {
                    JsonArray routes = response.body().getAsJsonArray("routes");
                    if (routes == null || routes.size() == 0) {
                        callback.onError("Rute tidak ditemukan.");
                        return;
                    }
                    JsonObject route = routes.get(0).getAsJsonObject();
                    double distKm = route.get("distance").getAsDouble() / 1000.0;
                    double durMin = route.get("duration").getAsDouble() / 60.0;

                    JsonArray coords = route.getAsJsonObject("geometry").getAsJsonArray("coordinates");
                    List<GeoPoint> points = new ArrayList<>();
                    for (int i = 0; i < coords.size(); i++) {
                        JsonArray c = coords.get(i).getAsJsonArray();
                        points.add(new GeoPoint(c.get(1).getAsDouble(), c.get(0).getAsDouble()));
                    }
                    List<RouteStep> steps = extractRouteSteps(route);
                    String nextTurn = extractNextTurnInstruction(route);
                    callback.onRouteStepsReady(steps);
                    callback.onRouteReady(points, distKm, durMin, nextTurn);
                } catch (Exception e) {
                    callback.onError("Gagal membaca data rute.");
                }
            }

            @Override
            public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                if (call.isCanceled()) return;
                callback.onError("Koneksi ke layanan rute bermasalah.");
            }
        });
    }

    /**
     * Cari POI terdekat (SPBU, MASJID, REST_AREA, BENGKEL) secara cepat & lengkap:
     * 1. Cek cache lokal (0 ms jika posisi bergeser < 250 m dalam 3 menit).
     * 2. Jalankan Overpass (seluruh ikon OSM sekitar 3.5 km), Photon (cepat ~300ms), dan Nominatim bounded
     *    secara paralel TANPA saling membatalkan — hasil digabung (progressive merge), dideduplikasi,
     *    dan diurutkan ulang berdasarkan jarak terdekat sebenarnya.
     */
    public void findNearestPois(String category, double userLat, double userLng, PlaceListCallback callback) {
        String normCat = category != null ? category.trim().toUpperCase(Locale.US) : "SPBU";

        // 1. Cache instan jika posisi masih di area yang sama
        CachedPoiEntry cached = poiCache.get(normCat);
        long now = System.currentTimeMillis();
        if (cached != null
                && (now - cached.timestampMs) <= POI_CACHE_TTL_MS
                && RoomCodeUtil.distanceMeters(cached.lat, cached.lng, userLat, userLng) <= POI_CACHE_MAX_SHIFT_METERS
                && !cached.results.isEmpty()) {
            callback.onPlacesFound(new ArrayList<>(cached.results));
            return;
        }

        // Batalkan pencarian POI lama jika user cepat ganti chip
        cancelActivePoiCalls();

        final List<PlaceResult> mergedPool = new ArrayList<>();
        final AtomicBoolean hasDeliveredAny = new AtomicBoolean(false);
        final AtomicInteger completedSources = new AtomicInteger(0);
        final int totalSources = 3;

        PlaceListCallback mergeSink = new PlaceListCallback() {
            @Override
            public void onPlacesFound(List<PlaceResult> places) {
                List<PlaceResult> snapshot = null;
                synchronized (mergedPool) {
                    if (places != null && !places.isEmpty()) {
                        mergedPool.addAll(places);
                        mergedPool.sort(Comparator.comparingDouble(PlaceResult::getDistanceMeters));
                        snapshot = deduplicateAndSpread(mergedPool, 18);
                    }
                }
                int done = completedSources.incrementAndGet();
                if (snapshot != null && !snapshot.isEmpty()) {
                    hasDeliveredAny.set(true);
                    poiCache.put(normCat, new CachedPoiEntry(userLat, userLng, System.currentTimeMillis(), snapshot));
                    callback.onPlacesFound(snapshot);
                } else if (done >= totalSources && !hasDeliveredAny.get()) {
                    callback.onError("Tidak ditemukan " + categoryDisplayLabel(normCat)
                            + " di sekitarmu. Periksa koneksi internet.");
                }
            }

            @Override
            public void onError(String message) {
                if (completedSources.incrementAndGet() >= totalSources && !hasDeliveredAny.get()) {
                    callback.onError("Tidak ditemukan " + categoryDisplayLabel(normCat)
                            + " di sekitarmu. Periksa koneksi internet.");
                }
            }
        };

        // 2. Jalankan Overpass (paling lengkap sesuai ikon peta OSM) + Photon (instan) + Nominatim secara paralel
        int overpassRadius = "BENGKEL".equals(normCat) ? 5500 : 3500;
        queryOverpassByRadius(normCat, userLat, userLng, overpassRadius, mergeSink);
        queryPhotonPoi(normCat, userLat, userLng, mergeSink);
        queryNominatimBoundedPoi(normCat, userLat, userLng, mergeSink);
    }

    /**
     * Cari POI yang SEJALUR DENGAN RUTE aktif di depan pengendara (Algoritma Spasial Murni — Tanpa AI).
     * Mengambil koridor rute hingga ~10 km ke depan, lalu memfilter POI dengan deviasi <= 600 m dari garis rute.
     */
    public void findPoisAlongRoute(String category, double userLat, double userLng,
                                   List<GeoPoint> routePoints, PlaceListCallback callback) {
        String normCat = category != null ? category.trim().toUpperCase(Locale.US) : "SPBU";
        cancelActivePoiCalls();
        if (routePoints == null || routePoints.size() < 2) {
            callback.onFallbackToNearest();
            findNearestPois(normCat, userLat, userLng, callback);
            return;
        }

        // 1. Cari indeks titik rute terdekat dari posisi pengendara saat ini
        int startIdx = 0;
        float minStartDist = Float.MAX_VALUE;
        for (int i = 0; i < routePoints.size(); i++) {
            GeoPoint p = routePoints.get(i);
            float d = RoomCodeUtil.distanceMeters(userLat, userLng, p.getLatitude(), p.getLongitude());
            if (d < minStartDist) {
                minStartDist = d;
                startIdx = i;
            }
        }

        // 2. Ambil segmen rute ke depan (maks 10 km) & hitung bounding box koridor
        List<GeoPoint> ahead = new ArrayList<>();
        double north = -90, south = 90, east = -180, west = 180;
        float accumMeters = 0f;
        GeoPoint prev = routePoints.get(startIdx);
        ahead.add(prev);
        north = Math.max(north, prev.getLatitude());
        south = Math.min(south, prev.getLatitude());
        east = Math.max(east, prev.getLongitude());
        west = Math.min(west, prev.getLongitude());

        for (int i = startIdx + 1; i < routePoints.size(); i++) {
            GeoPoint cur = routePoints.get(i);
            accumMeters += RoomCodeUtil.distanceMeters(
                    prev.getLatitude(), prev.getLongitude(), cur.getLatitude(), cur.getLongitude());
            ahead.add(cur);
            north = Math.max(north, cur.getLatitude());
            south = Math.min(south, cur.getLatitude());
            east = Math.max(east, cur.getLongitude());
            west = Math.min(west, cur.getLongitude());
            prev = cur;
            if (accumMeters >= 10_000f) break;
        }

        if (ahead.size() < 2) {
            callback.onFallbackToNearest();
            findNearestPois(normCat, userLat, userLng, callback);
            return;
        }

        double pad = 0.008; // ~900 m padding di sekitar koridor rute
        String bbox = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f",
                south - pad, west - pad, north + pad, east + pad);
        String query = buildOverpassQueryForBbox(normCat, bbox);

        activeAlongRouteCall = RetrofitClient.getOverpassService()
                .queryOverpass(Constants.NOMINATIM_USER_AGENT, query);
        activeAlongRouteCall.enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (call.isCanceled()) return;
                        if (!response.isSuccessful() || response.body() == null) {
                            callback.onFallbackToNearest();
                            findNearestPois(normCat, userLat, userLng, callback);
                            return;
                        }
                        List<PlaceResult> raw = parseOverpassElements(response.body(), normCat, userLat, userLng);
                        List<PlaceResult> onRoute = filterPlacesAlongRoute(raw, ahead, 600f);
                        if (onRoute.isEmpty()) {
                            // Fallback ke terdekat jika di koridor sempit tidak ada POI
                            callback.onFallbackToNearest();
                            findNearestPois(normCat, userLat, userLng, callback);
                        } else {
                            callback.onPlacesFound(deduplicateAndSpread(onRoute, 12));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (call.isCanceled()) return;
                        callback.onFallbackToNearest();
                        findNearestPois(normCat, userLat, userLng, callback);
                    }
                });
    }

    /**
     * Memfilter POI yang benar-benar berada di sepanjang rute ke depan (deviasi <= maxDetourMeters).
     */
    public static List<PlaceResult> filterPlacesAlongRoute(List<PlaceResult> candidates,
                                                           List<GeoPoint> aheadRoute,
                                                           float maxDetourMeters) {
        List<PlaceResult> matched = new ArrayList<>();
        if (candidates == null || aheadRoute == null || aheadRoute.size() < 2) return matched;

        // Precompute jarak kumulatif di sepanjang segmen rute ke depan
        int stride = Math.max(1, aheadRoute.size() / 80);
        List<GeoPoint> sampled = new ArrayList<>();
        List<Float> cumDist = new ArrayList<>();
        float total = 0f;
        GeoPoint last = aheadRoute.get(0);
        sampled.add(last);
        cumDist.add(0f);
        for (int i = stride; i < aheadRoute.size(); i += stride) {
            GeoPoint cur = aheadRoute.get(i);
            total += RoomCodeUtil.distanceMeters(last.getLatitude(), last.getLongitude(),
                    cur.getLatitude(), cur.getLongitude());
            sampled.add(cur);
            cumDist.add(total);
            last = cur;
        }
        GeoPoint tail = aheadRoute.get(aheadRoute.size() - 1);
        if (tail != last) {
            total += RoomCodeUtil.distanceMeters(last.getLatitude(), last.getLongitude(),
                    tail.getLatitude(), tail.getLongitude());
            sampled.add(tail);
            cumDist.add(total);
        }

        for (PlaceResult p : candidates) {
            float minDetour = Float.MAX_VALUE;
            float bestAlong = 0f;
            for (int i = 0; i < sampled.size() - 1; i++) {
                GeoPoint a = sampled.get(i);
                GeoPoint b = sampled.get(i + 1);
                float segLen = Math.max(0.001f, cumDist.get(i + 1) - cumDist.get(i));
                float[] proj = projectPointOntoSegment(p.getLat(), p.getLng(), a, b);
                float d = proj[0];
                float t = proj[1];
                if (d < minDetour) {
                    minDetour = d;
                    bestAlong = cumDist.get(i) + (t * segLen);
                }
            }
            if (minDetour <= maxDetourMeters && bestAlong >= 80f) {
                String detourNote = "Sejalur " + RoomCodeUtil.formatDistance(bestAlong)
                        + " ke depan • +" + Math.round(minDetour) + " m dari rute";
                String addr = p.getAddress() != null && !p.getAddress().isEmpty()
                        ? detourNote + " • " + p.getAddress()
                        : detourNote;
                matched.add(new PlaceResult(
                        p.getName(), addr, p.getCategory(), p.getLat(), p.getLng(),
                        bestAlong, p.getOpeningHours(), p.getBrand(), p.getPhone(), p.getFacilities(), p.getDescription()));
            }
        }
        matched.sort(Comparator.comparingDouble(PlaceResult::getDistanceMeters));
        return matched;
    }

    /**
     * Memecah polyline rute penuh menjadi 2 segmen pada titik singgah pertama:
     * index 0 = Segmen Prioritas (Posisi sekarang -> Singgah),
     * index 1 = Segmen Lanjutan (Singgah -> Tujuan Akhir).
     */
    public static List<List<GeoPoint>> splitRouteAtStop(List<GeoPoint> routePoints, GeoPoint stopPoint) {
        List<List<GeoPoint>> result = new ArrayList<>();
        if (routePoints == null || routePoints.size() < 2 || stopPoint == null) {
            result.add(routePoints != null ? new ArrayList<>(routePoints) : new ArrayList<>());
            result.add(new ArrayList<>());
            return result;
        }
        int splitIdx = -1;
        float minDist = Float.MAX_VALUE;
        for (int i = 1; i < routePoints.size() - 1; i++) {
            GeoPoint p = routePoints.get(i);
            float d = RoomCodeUtil.distanceMeters(
                    stopPoint.getLatitude(), stopPoint.getLongitude(),
                    p.getLatitude(), p.getLongitude());
            if (d < minDist) {
                minDist = d;
                splitIdx = i;
            }
        }
        if (splitIdx <= 0 || splitIdx >= routePoints.size() - 1) {
            result.add(new ArrayList<>(routePoints));
            result.add(new ArrayList<>());
            return result;
        }
        List<GeoPoint> primary = new ArrayList<>(routePoints.subList(0, splitIdx + 1));
        List<GeoPoint> secondary = new ArrayList<>(routePoints.subList(splitIdx, routePoints.size()));
        result.add(primary);
        result.add(secondary);
        return result;
    }

    private String buildOverpassQueryForAround(String normCat, int radiusMeters, double lat, double lng) {
        String loc = String.format(Locale.US, "(around:%d,%.6f,%.6f)", radiusMeters, lat, lng);
        return buildOverpassBody(normCat, loc, 50);
    }

    private String buildOverpassQueryForBbox(String normCat, String bbox) {
        String loc = "(" + bbox + ")";
        return buildOverpassBody(normCat, loc, 60);
    }

    private String buildOverpassBody(String normCat, String locClause, int limit) {
        StringBuilder body = new StringBuilder("[out:json][timeout:8];(");
        switch (normCat) {
            case "MASJID":
                // Tangkap seluruh masjid & mushola di OSM (baik yang punya tag religion=muslim maupun tidak)
                body.append("nwr[\"amenity\"=\"place_of_worship\"][\"religion\"!~\"christian|hindu|buddhist|jewish|sikh|taoist\"]").append(locClause).append(";");
                body.append("nwr[\"building\"=\"mosque\"]").append(locClause).append(";");
                body.append("nwr[\"name\"~\"masjid|mushola|musholla|surau|langgar\",i]").append(locClause).append(";");
                break;
            case "REST_AREA":
                body.append("nwr[\"amenity\"~\"restaurant|cafe|fast_food|food_court\"]").append(locClause).append(";");
                body.append("nwr[\"name\"~\"warung|rumah makan|restoran|resto|kafe|kopi|kuliner|bakso|soto|mie|ayam|bebek|nasi\",i]").append(locClause).append(";");
                break;
            case "BENGKEL":
                // Cakup bengkel umum, dealer resmi motor/mobil, toko ban, sparepart, cuci & servis kendaraan
                body.append("nwr[\"shop\"~\"car_repair|motorcycle_repair|car|motorcycle|tyres|car_parts|bicycle\"]").append(locClause).append(";");
                body.append("nwr[\"craft\"~\"car_repair|motorcycle_repair\"]").append(locClause).append(";");
                body.append("nwr[\"amenity\"~\"car_wash|vehicle_inspection\"]").append(locClause).append(";");
                body.append("nwr[\"name\"~\"bengkel|dealer|ahass|yamaha|honda|suzuki|toyota|daihatsu|mitsubishi|tambal|ban|service|servis|oli|variasi|ac mobil|spooring|cuci motor|cuci mobil\",i]").append(locClause).append(";");
                break;
            default:
                body.append("nwr[\"amenity\"=\"fuel\"]").append(locClause).append(";");
                body.append("nwr[\"name\"~\"SPBU|Pertamina|Shell|Vivo|BP-AKR|Pertashop\",i]").append(locClause).append(";");
                break;
        }
        body.append(");out center ").append(limit).append(";");
        return body.toString();
    }

    private List<PlaceResult> parseOverpassElements(JsonObject body, String normCat,
                                                    double userLat, double userLng) {
        List<PlaceResult> results = new ArrayList<>();
        try {
            JsonArray elements = body.getAsJsonArray("elements");
            if (elements == null) return results;
            for (JsonElement elem : elements) {
                JsonObject el = elem.getAsJsonObject();
                Double lat = null, lng = null;
                if (el.has("lat") && el.has("lon")) {
                    lat = el.get("lat").getAsDouble();
                    lng = el.get("lon").getAsDouble();
                } else if (el.has("center")) {
                    JsonObject center = el.getAsJsonObject("center");
                    if (center.has("lat") && center.has("lon")) {
                        lat = center.get("lat").getAsDouble();
                        lng = center.get("lon").getAsDouble();
                    }
                }
                if (lat == null || lng == null) continue;

                JsonObject tags = el.has("tags") ? el.getAsJsonObject("tags") : null;
                String name = extractTag(tags, "name");
                String brand = extractTag(tags, "brand");
                if (name.isEmpty()) {
                    name = !brand.isEmpty() ? (categoryDisplayLabel(normCat) + " " + brand)
                            : (categoryDisplayLabel(normCat) + " Terdekat");
                }
                String street = extractTag(tags, "addr:street");
                String city = extractTag(tags, "addr:city");
                String addr = !street.isEmpty()
                        ? (city.isEmpty() ? street : street + ", " + city)
                        : categoryDisplayLabel(normCat) + " di sekitar lokasimu";

                float dist = RoomCodeUtil.distanceMeters(userLat, userLng, lat, lng);
                String hours = formatOpeningHours(extractTag(tags, "opening_hours"));
                String phone = extractTag(tags, "phone");
                List<String> facilities = extractFacilities(tags, hours);
                results.add(new PlaceResult(name, addr, normCat, lat, lng, dist,
                        hours, brand, phone, facilities, extractTag(tags, "description")));
            }
            results.sort(Comparator.comparingDouble(PlaceResult::getDistanceMeters));
        } catch (Exception ignored) {}
        return results;
    }

    private void queryOverpassByRadius(String normCat, double userLat, double userLng,
                                       int radiusMeters, PlaceListCallback callback) {
        String query = buildOverpassQueryForAround(normCat, radiusMeters, userLat, userLng);
        activeOverpassCall = RetrofitClient.getOverpassService()
                .queryOverpass(Constants.NOMINATIM_USER_AGENT, query);
        activeOverpassCall.enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (call.isCanceled()) return;
                        if (!response.isSuccessful() || response.body() == null) {
                            callback.onError("Overpass tidak tersedia");
                            return;
                        }
                        List<PlaceResult> results = parseOverpassElements(response.body(), normCat, userLat, userLng);
                        if (results.isEmpty()) {
                            callback.onError("Tidak ditemukan dalam radius " + radiusMeters + "m");
                            return;
                        }
                        callback.onPlacesFound(deduplicateAndSpread(results, 18));
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (call.isCanceled()) return;
                        callback.onError("Timeout Overpass");
                    }
                });
    }

    private void queryPhotonPoi(String normCat, double userLat, double userLng, PlaceListCallback callback) {
        String keyword = searchKeywordForCategory(normCat);
        activePhotonPoiCall = RetrofitClient.getPhotonService()
                .autocompletePhoton(Constants.NOMINATIM_USER_AGENT, keyword, userLat, userLng, 15);
        activePhotonPoiCall.enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                if (call.isCanceled()) return;
                if (!response.isSuccessful() || response.body() == null) {
                    callback.onError("Photon gagal");
                    return;
                }
                try {
                    JsonArray features = response.body().getAsJsonArray("features");
                    List<PlaceResult> list = new ArrayList<>();
                    if (features != null) {
                        for (JsonElement fe : features) {
                            JsonObject obj = fe.getAsJsonObject();
                            JsonArray coords = obj.getAsJsonObject("geometry").getAsJsonArray("coordinates");
                            double lng = coords.get(0).getAsDouble();
                            double lat = coords.get(1).getAsDouble();
                            float dist = RoomCodeUtil.distanceMeters(userLat, userLng, lat, lng);
                            if (dist > 8_000f) continue;

                            JsonObject props = obj.getAsJsonObject("properties");
                            String name = extractTag(props, "name");
                            String street = extractTag(props, "street");
                            String city = extractTag(props, "city");
                            if (name.isEmpty()) name = !street.isEmpty() ? street : categoryDisplayLabel(normCat);
                            String addr = !street.isEmpty()
                                    ? (city.isEmpty() ? street : street + ", " + city)
                                    : (!city.isEmpty() ? city : categoryDisplayLabel(normCat) + " sekitar");
                            list.add(new PlaceResult(name, addr, normCat, lat, lng, dist));
                        }
                    }
                    if (list.isEmpty()) {
                        callback.onError("Kosong");
                    } else {
                        list.sort(Comparator.comparingDouble(PlaceResult::getDistanceMeters));
                        callback.onPlacesFound(deduplicateAndSpread(list, 15));
                    }
                } catch (Exception e) {
                    callback.onError("Gagal membaca Photon");
                }
            }

            @Override
            public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                if (call.isCanceled()) return;
                callback.onError("Photon timeout");
            }
        });
    }

    private String searchKeywordForCategory(String normCat) {
        switch (normCat) {
            case "MASJID": return "masjid";
            case "REST_AREA": return "restoran";
            case "BENGKEL": return "bengkel";
            case "SPBU": return "SPBU";
            default: return normCat;
        }
    }

    private void queryNominatimBoundedPoi(String normCat, double userLat, double userLng,
                                          PlaceListCallback callback) {
        String keyword = searchKeywordForCategory(normCat);
        double delta = 0.06; // ~6.6 km bounding box sekitar posisi user
        String viewbox = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f",
                userLng - delta, userLat + delta, userLng + delta, userLat - delta);

        runNominatimThrottled(() -> {
            activeNominatimPoiCall = RetrofitClient.getNominatimService()
                    .searchPlacesNear(Constants.NOMINATIM_USER_AGENT, keyword, "json", 20, viewbox, 1, "id", 1, 1);
            activeNominatimPoiCall.enqueue(new Callback<JsonArray>() {
                @Override
                public void onResponse(@NonNull Call<JsonArray> call, @NonNull Response<JsonArray> response) {
                    if (call.isCanceled()) return;
                    if (!response.isSuccessful() || response.body() == null || response.body().size() == 0) {
                        callback.onError("Tidak ditemukan " + keyword + " terdekat.");
                        return;
                    }
                    List<PlaceResult> list = parseNominatimArray(response.body(), normCat, userLat, userLng, 10_000f);
                    if (list.isEmpty()) {
                        callback.onError("Tidak ditemukan " + keyword + " terdekat.");
                    } else {
                        callback.onPlacesFound(deduplicateAndSpread(list, 15));
                    }
                }

                @Override
                public void onFailure(@NonNull Call<JsonArray> call, @NonNull Throwable t) {
                    if (call.isCanceled()) return;
                    callback.onError("Gagal mencari " + keyword + " terdekat.");
                }
            });
        });
    }

    /**
     * Pencarian alamat / tempat bebas dengan bias area sekitar pengguna (viewbox ~25 km, bounded=0)
     * agar tempat di kota pengguna selalu muncul teratas, tetap bisa mencari luar kota.
     */
    public void searchPlaces(String query, double nearLat, double nearLng, PlaceListCallback callback) {
        if (query == null || query.trim().isEmpty()) {
            callback.onError("Ketik nama lokasi terlebih dahulu.");
            return;
        }
        double delta = 0.25; // ~27 km bias area lokal
        String viewbox = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f",
                nearLng - delta, nearLat + delta, nearLng + delta, nearLat - delta);

        runNominatimThrottled(() -> RetrofitClient.getNominatimService()
                .searchPlacesNear(Constants.NOMINATIM_USER_AGENT, query.trim(), "json", 6, viewbox, 0, "id", 1, 1)
                .enqueue(new Callback<JsonArray>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonArray> call, @NonNull Response<JsonArray> response) {
                        if (!response.isSuccessful() || response.body() == null || response.body().size() == 0) {
                            callback.onError("Lokasi \"" + query.trim() + "\" tidak ditemukan.");
                            return;
                        }
                        List<PlaceResult> list = parseNominatimArray(response.body(), "PLACE", nearLat, nearLng, Float.MAX_VALUE);
                        if (list.isEmpty()) {
                            callback.onError("Lokasi tidak ditemukan.");
                        } else {
                            callback.onPlacesFound(list);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonArray> call, @NonNull Throwable t) {
                        callback.onError("Gagal mencari lokasi. Periksa koneksi internet.");
                    }
                }));
    }

    private List<PlaceResult> parseNominatimArray(JsonArray arr, String category,
                                                  double userLat, double userLng, float maxMeters) {
        List<PlaceResult> list = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject item = arr.get(i).getAsJsonObject();
                String full = item.get("display_name").getAsString();
                double lat = item.get("lat").getAsDouble();
                double lng = item.get("lon").getAsDouble();
                float dist = RoomCodeUtil.distanceMeters(userLat, userLng, lat, lng);
                if (dist > maxMeters) continue;

                String[] parts = full.split(",");
                String shortName = parts[0].trim();
                String address = parts.length > 1
                        ? full.substring(full.indexOf(',') + 1).trim()
                        : full;
                JsonObject extra = item.has("extratags") && item.get("extratags").isJsonObject()
                        ? item.getAsJsonObject("extratags") : null;
                String hours = formatOpeningHours(extractTag(extra, "opening_hours"));
                String brand = extractTag(extra, "brand");
                String phone = extractTag(extra, "phone");
                List<String> facilities = extractFacilities(extra, hours);
                list.add(new PlaceResult(shortName, address, category, lat, lng, dist,
                        hours, brand, phone, facilities, extractTag(extra, "description")));
            } catch (Exception ignored) {}
        }
        list.sort(Comparator.comparingDouble(PlaceResult::getDistanceMeters));
        return list;
    }

    /**
     * Autocomplete cepat saat pengguna mengetik menggunakan Photon API (berbasis OSM + bias lokasi).
     */
    public void autocompletePlaces(String query, double nearLat, double nearLng, PlaceListCallback callback) {
        if (query == null || query.trim().length() < 2) {
            callback.onPlacesFound(new ArrayList<>());
            return;
        }
        if (activePhotonCall != null && !activePhotonCall.isCanceled()) {
            activePhotonCall.cancel();
        }
        activePhotonCall = RetrofitClient.getPhotonService()
                .autocompletePhoton(Constants.NOMINATIM_USER_AGENT, query.trim(), nearLat, nearLng, 6);
        activePhotonCall.enqueue(new Callback<JsonObject>() {
            @Override
            public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                if (call.isCanceled()) return;
                if (!response.isSuccessful() || response.body() == null) {
                    callback.onError("Autocomplete gagal");
                    return;
                }
                try {
                    JsonArray features = response.body().getAsJsonArray("features");
                    List<PlaceResult> list = new ArrayList<>();
                    if (features != null) {
                        for (JsonElement fe : features) {
                            JsonObject obj = fe.getAsJsonObject();
                            JsonArray coords = obj.getAsJsonObject("geometry").getAsJsonArray("coordinates");
                            double lng = coords.get(0).getAsDouble();
                            double lat = coords.get(1).getAsDouble();
                            JsonObject props = obj.getAsJsonObject("properties");
                            String name = extractTag(props, "name");
                            String street = extractTag(props, "street");
                            String city = extractTag(props, "city");
                            String state = extractTag(props, "state");
                            if (name.isEmpty()) name = !street.isEmpty() ? street : city;
                            if (name.isEmpty()) continue;

                            StringBuilder addr = new StringBuilder();
                            if (!street.isEmpty() && !street.equalsIgnoreCase(name)) addr.append(street);
                            if (!city.isEmpty()) {
                                if (addr.length() > 0) addr.append(", ");
                                addr.append(city);
                            }
                            if (!state.isEmpty()) {
                                if (addr.length() > 0) addr.append(", ");
                                addr.append(state);
                            }
                            float dist = RoomCodeUtil.distanceMeters(nearLat, nearLng, lat, lng);
                            String description = extractTag(props, "description");
                            String type = extractTag(props, "osm_value");
                            if (description.isEmpty() && !type.isEmpty() && !"yes".equals(type)) {
                                description = "Jenis tempat: " + type.replace('_', ' ');
                            }
                            list.add(new PlaceResult(name, addr.toString(), "PLACE", lat, lng, dist,
                                    "", "", "", null, description));
                        }
                    }
                    callback.onPlacesFound(list);
                } catch (Exception e) {
                    callback.onError("Gagal membaca saran lokasi");
                }
            }

            @Override
            public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                if (call.isCanceled()) return;
                callback.onError("Gagal memuat saran");
            }
        });
    }

    /**
     * Reverse Geocoding untuk fitur Tahan di Peta (Long-Press Drop Pin).
     */
    public void reverseGeocode(double lat, double lng, double userLat, double userLng, PlaceListCallback callback) {
        RetrofitClient.getNominatimService()
                .reverseGeocode(Constants.NOMINATIM_USER_AGENT, lat, lng, "json", 1)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        float dist = RoomCodeUtil.distanceMeters(userLat, userLng, lat, lng);
                        if (response.isSuccessful() && response.body() != null) {
                            JsonObject body = response.body();
                            String full = body.has("display_name") ? body.get("display_name").getAsString() : "";
                            String[] parts = full.split(",");
                            String shortName = parts.length > 0 && !parts[0].trim().isEmpty()
                                    ? parts[0].trim() : "Pin Peta Terpilih";
                            String addr = parts.length > 1
                                    ? full.substring(full.indexOf(',') + 1).trim()
                                    : String.format(Locale.US, "%.5f, %.5f", lat, lng);
                            List<PlaceResult> single = new ArrayList<>();
                            single.add(new PlaceResult(shortName, addr, "PLACE", lat, lng, dist));
                            callback.onPlacesFound(single);
                        } else {
                            List<PlaceResult> fallback = new ArrayList<>();
                            fallback.add(new PlaceResult("Pin Peta Terpilih",
                                    String.format(Locale.US, "%.5f, %.5f", lat, lng), "PLACE", lat, lng, dist));
                            callback.onPlacesFound(fallback);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        float dist = RoomCodeUtil.distanceMeters(userLat, userLng, lat, lng);
                        List<PlaceResult> fallback = new ArrayList<>();
                        fallback.add(new PlaceResult("Pin Peta Terpilih",
                                String.format(Locale.US, "%.5f, %.5f", lat, lng), "PLACE", lat, lng, dist));
                        callback.onPlacesFound(fallback);
                    }
                });
    }

    private String formatOpeningHours(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if ("24/7".equalsIgnoreCase(raw.trim())) return "Buka 24 jam";
        return raw.trim();
    }

    private List<String> extractFacilities(JsonObject tags, String formattedHours) {
        List<String> list = new ArrayList<>();
        if ("Buka 24 jam".equals(formattedHours)) list.add("24 Jam");
        if (tags == null) return list;
        if ("yes".equalsIgnoreCase(extractTag(tags, "toilets"))) list.add("Toilet");
        String parking = extractTag(tags, "parking");
        if (!parking.isEmpty() && !"no".equalsIgnoreCase(parking)) list.add("Parkir");
        if ("yes".equalsIgnoreCase(extractTag(tags, "wheelchair"))) list.add("Ramah Kursi Roda");
        if ("yes".equalsIgnoreCase(extractTag(tags, "fuel:diesel"))
                || "yes".equalsIgnoreCase(extractTag(tags, "fuel:octane_92"))) {
            list.add("BBM Lengkap");
        }
        if ("yes".equalsIgnoreCase(extractTag(tags, "air_conditioning"))) list.add("AC");
        return list;
    }

    /**
     * Menghindari pin menumpuk pada koordinat yang hampir sama (< 35 m)
     * agar titik POI tampil lengkap, menyebar & merata di peta, sambil selalu menjaga titik terdekat di indeks 0.
     */
    public static List<PlaceResult> deduplicateAndSpread(List<PlaceResult> sortedByDist, int maxCount) {
        List<PlaceResult> picked = new ArrayList<>();
        for (PlaceResult candidate : sortedByDist) {
            boolean tooClose = false;
            for (PlaceResult existing : picked) {
                if (RoomCodeUtil.distanceMeters(
                        existing.getLat(), existing.getLng(),
                        candidate.getLat(), candidate.getLng()) < 35f) {
                    tooClose = true;
                    break;
                }
            }
            if (!tooClose) {
                picked.add(candidate);
                if (picked.size() >= maxCount) break;
            }
        }
        return picked;
    }

    private String extractTag(JsonObject tags, String key) {
        if (tags == null || !tags.has(key) || tags.get(key).isJsonNull()) return "";
        return tags.get(key).getAsString().trim();
    }

    public static String categoryDisplayLabel(String normCat) {
        switch (normCat) {
            case "MASJID": return "Masjid";
            case "REST_AREA": return "Restoran";
            case "BENGKEL": return "Bengkel";
            case "SPBU": return "SPBU";
            default: return normCat;
        }
    }

    private void runNominatimThrottled(Runnable task) {
        if (pendingNominatimRunnable != null) {
            mainHandler.removeCallbacks(pendingNominatimRunnable);
            pendingNominatimRunnable = null;
        }
        long now = System.currentTimeMillis();
        long delay = Math.max(0L, 1100L - (now - lastNominatimCallMs));
        if (delay > 0L) {
            pendingNominatimRunnable = () -> {
                pendingNominatimRunnable = null;
                lastNominatimCallMs = System.currentTimeMillis();
                task.run();
            };
            mainHandler.postDelayed(pendingNominatimRunnable, delay);
        } else {
            lastNominatimCallMs = now;
            task.run();
        }
    }

    public boolean isOffRoute(double lat, double lng, List<GeoPoint> routePoints, float thresholdMeters) {
        return isPointOffRoute(lat, lng, routePoints, thresholdMeters);
    }

    public static boolean isPointOffRoute(double lat, double lng, List<GeoPoint> routePoints, float thresholdMeters) {
        if (routePoints == null || routePoints.isEmpty()) return false;
        if (routePoints.size() == 1) {
            GeoPoint only = routePoints.get(0);
            return RoomCodeUtil.distanceMeters(lat, lng, only.getLatitude(), only.getLongitude()) > thresholdMeters;
        }
        float minDist = Float.MAX_VALUE;
        for (int i = 0; i < routePoints.size() - 1; i++) {
            float d = distanceToSegmentMeters(lat, lng, routePoints.get(i), routePoints.get(i + 1));
            if (d < minDist) minDist = d;
            if (minDist <= thresholdMeters) return false;
        }
        return minDist > thresholdMeters;
    }

    private static float distanceToSegmentMeters(double lat, double lng, GeoPoint a, GeoPoint b) {
        return projectPointOntoSegment(lat, lng, a, b)[0];
    }

    /**
     * Memproyeksikan titik (lat, lng) ke segmen [a, b].
     * Mengembalikan array {jarakMeter, tFraksiDalamSegmen[0..1]}.
     */
    private static float[] projectPointOntoSegment(double lat, double lng, GeoPoint a, GeoPoint b) {
        double cosLat = Math.cos(Math.toRadians(lat));
        double metersPerDegLat = 111_320.0;
        double metersPerDegLng = 111_320.0 * Math.max(0.01, cosLat);

        double ax = (a.getLongitude() - lng) * metersPerDegLng;
        double ay = (a.getLatitude() - lat) * metersPerDegLat;
        double bx = (b.getLongitude() - lng) * metersPerDegLng;
        double by = (b.getLatitude() - lat) * metersPerDegLat;

        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-6) {
            return new float[]{(float) Math.hypot(ax, ay), 0f};
        }
        double t = Math.max(0.0, Math.min(1.0, -(ax * dx + ay * dy) / lenSq));
        double projX = ax + t * dx;
        double projY = ay + t * dy;
        return new float[]{(float) Math.hypot(projX, projY), (float) t};
    }

    public static List<RouteStep> extractRouteSteps(JsonObject route) {
        List<RouteStep> result = new ArrayList<>();
        try {
            JsonArray legs = route != null ? route.getAsJsonArray("legs") : null;
            if (legs == null) return result;
            for (int l = 0; l < legs.size(); l++) {
                JsonObject leg = legs.get(l).getAsJsonObject();
                JsonArray steps = leg.getAsJsonArray("steps");
                if (steps == null) continue;
                for (int s = 0; s < steps.size(); s++) {
                    JsonObject stepObj = steps.get(s).getAsJsonObject();
                    JsonObject maneuver = stepObj.has("maneuver") && stepObj.get("maneuver").isJsonObject()
                            ? stepObj.getAsJsonObject("maneuver") : null;
                    if (maneuver == null || !maneuver.has("location")) continue;
                    JsonArray loc = maneuver.getAsJsonArray("location");
                    if (loc == null || loc.size() < 2) continue;

                    double mLng = loc.get(0).getAsDouble();
                    double mLat = loc.get(1).getAsDouble();
                    String type = maneuver.has("type") && !maneuver.get("type").isJsonNull()
                            ? maneuver.get("type").getAsString() : "";
                    String modifier = maneuver.has("modifier") && !maneuver.get("modifier").isJsonNull()
                            ? maneuver.get("modifier").getAsString() : "";
                    String roadName = stepObj.has("name") && !stepObj.get("name").isJsonNull()
                            ? stepObj.get("name").getAsString().trim() : "";
                    double dist = stepObj.has("distance") && !stepObj.get("distance").isJsonNull()
                            ? stepObj.get("distance").getAsDouble() : 0.0;

                    String actionLabel = translateManeuver(type, modifier);
                    String instruction = !roadName.isEmpty() && !"arrive".equals(type)
                            ? (actionLabel + " ke " + roadName)
                            : actionLabel;
                    result.add(new RouteStep(type, modifier, roadName, instruction, dist, mLat, mLng));
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    private String extractNextTurnInstruction(JsonObject route) {
        try {
            JsonArray legs = route.getAsJsonArray("legs");
            if (legs == null || legs.size() == 0) return "";
            JsonArray steps = legs.get(0).getAsJsonObject().getAsJsonArray("steps");
            if (steps == null || steps.size() == 0) return "";

            JsonObject step = steps.size() > 1 ? steps.get(1).getAsJsonObject() : steps.get(0).getAsJsonObject();
            double firstLegDist = steps.get(0).getAsJsonObject().has("distance")
                    ? steps.get(0).getAsJsonObject().get("distance").getAsDouble() : 0.0;
            String roadName = (step.has("name") && !step.get("name").isJsonNull())
                    ? step.get("name").getAsString().trim() : "";
            JsonObject maneuver = (step.has("maneuver") && step.get("maneuver").isJsonObject())
                    ? step.getAsJsonObject("maneuver") : null;
            String type = (maneuver != null && maneuver.has("type") && !maneuver.get("type").isJsonNull())
                    ? maneuver.get("type").getAsString() : "";
            String modifier = (maneuver != null && maneuver.has("modifier") && !maneuver.get("modifier").isJsonNull())
                    ? maneuver.get("modifier").getAsString() : "";

            String actionLabel = translateManeuver(type, modifier);
            String distStr = firstLegDist > 15 ? (" • " + RoomCodeUtil.formatDistance((float) firstLegDist)) : "";
            String roadStr = !roadName.isEmpty() ? (" ke " + roadName) : "";
            return actionLabel + roadStr + distStr;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String translateManeuver(String type, String modifier) {
        if ("arrive".equals(type)) return "Tiba di tujuan";
        if ("roundabout".equals(type) || "rotary".equals(type)) return "Masuk bundaran";
        if ("uturn".equals(modifier)) return "Putar balik";
        if ("sharp right".equals(modifier)) return "Belok kanan tajam";
        if ("right".equals(modifier)) return "Belok kanan";
        if ("slight right".equals(modifier)) return "Ambil kanan";
        if ("sharp left".equals(modifier)) return "Belok kiri tajam";
        if ("left".equals(modifier)) return "Belok kiri";
        if ("slight left".equals(modifier)) return "Ambil kiri";
        return "Lurus terus";
    }
}
