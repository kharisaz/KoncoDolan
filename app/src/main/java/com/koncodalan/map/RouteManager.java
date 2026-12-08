package com.koncodalan.map;

import androidx.annotation.NonNull;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koncodalan.data.remote.RetrofitClient;
import java.util.ArrayList;
import java.util.List;
import org.osmdroid.util.GeoPoint;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class RouteManager {

    public interface RouteCallback {
        void onRouteReady(List<GeoPoint> routePoints, double distanceKm, double durationMin);
        void onError(String message);
    }

    public interface SearchCallback {
        void onPlaceFound(String displayName, double lat, double lng);
        void onError(String message);
    }

    // Mendukung rute tunggal (2 titik) maupun multi-waypoint (Start -> Transit -> Finish)
    public void fetchRoute(List<GeoPoint> waypoints, RouteCallback callback) {
        if (waypoints == null || waypoints.size() < 2) {
            callback.onError("Minimal butuh 2 titik koordinat.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < waypoints.size(); i++) {
            GeoPoint p = waypoints.get(i);
            sb.append(p.getLongitude()).append(",").append(p.getLatitude());
            if (i < waypoints.size() - 1) sb.append(";");
        }

        RetrofitClient.getOsrmService()
                .getOsrmRoute(sb.toString(), "full", "geojson")
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (!response.isSuccessful() || response.body() == null) {
                            callback.onError("Gagal mengambil rute OSRM.");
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
                            callback.onRouteReady(points, distKm, durMin);
                        } catch (Exception e) {
                            callback.onError("Error parsing rute: " + e.getMessage());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        callback.onError(t.getMessage());
                    }
                });
    }

    public void searchDestination(String query, SearchCallback callback) {
        RetrofitClient.getNominatimService()
                .searchPlace("KoncoDalanApp/1.0", query, "json", 1)
                .enqueue(new Callback<JsonArray>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonArray> call, @NonNull Response<JsonArray> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().size() > 0) {
                            JsonObject first = response.body().get(0).getAsJsonObject();
                            String name = first.get("display_name").getAsString();
                            double lat = first.get("lat").getAsDouble();
                            double lng = first.get("lon").getAsDouble();
                            callback.onPlaceFound(name, lat, lng);
                        } else {
                            callback.onError("Lokasi tidak ditemukan.");
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonArray> call, @NonNull Throwable t) {
                        callback.onError(t.getMessage());
                    }
                });
    }
}