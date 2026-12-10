package com.koncodalan.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.RetrofitClient;
import com.koncodalan.util.TripDebriefCalculator;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.osmdroid.util.GeoPoint;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Konsep 1: AI Post-Trip Ride Debrief (3 Pilar Skor Konvoi + Timeline Mini +
 * Catatan Sesuai Peran + Kartu Ringkasan Siap Bagikan Gambar PNG & Teks WhatsApp).
 */
public class TripDebriefBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_TRIP_ID = "arg_trip_id";

    private TripHistoryEntity trip;
    private final List<GeoPoint> routePoints = new ArrayList<>();
    private TripDebriefCalculator.Scores scores;
    private String latestShareText = "";

    private View pbLoading;
    private View cardShareable;
    private TextView tvSummary;
    private TextView tvRoleTip;

    public void setTrip(TripHistoryEntity trip) {
        this.trip = trip;
        if (trip != null && trip.id > 0) {
            Bundle args = getArguments() != null ? new Bundle(getArguments()) : new Bundle();
            args.putInt(ARG_TRIP_ID, trip.id);
            setArguments(args);
        }
    }


    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_trip_debrief, container, false);
        view.findViewById(R.id.btnCloseDebrief).setOnClickListener(v -> dismiss());

        if (trip == null) {
            int savedTripId = getArguments() != null ? getArguments().getInt(ARG_TRIP_ID, 0) : 0;
            if (savedTripId > 0) {
                Context appCtx = requireContext().getApplicationContext();
                AppDatabase.databaseWriteExecutor.execute(() -> {
                    List<TripHistoryEntity> all = AppDatabase.getInstance(appCtx).tripHistoryDao().getAllTrips();
                    TripHistoryEntity found = null;
                    if (all != null) {
                        for (TripHistoryEntity t : all) {
                            if (t.id == savedTripId) {
                                found = t;
                                break;
                            }
                        }
                    }
                    TripHistoryEntity resolved = found;
                    Activity act = getActivity();
                    if (act != null && !act.isFinishing()) {
                        act.runOnUiThread(() -> {
                            if (!isAdded()) return;
                            if (resolved == null) {
                                dismissAllowingStateLoss();
                            } else {
                                trip = resolved;
                                bindTripIntoView(view);
                            }
                        });
                    }
                });
                return view;
            }
            dismiss();
            return view;
        }

        bindTripIntoView(view);
        return view;
    }

    private void bindTripIntoView(View view) {
        pbLoading = view.findViewById(R.id.pbDebriefLoading);
        cardShareable = view.findViewById(R.id.cardShareableRide);
        tvSummary = view.findViewById(R.id.tvDebriefSummary);
        tvRoleTip = view.findViewById(R.id.tvDebriefRoleTip);

        scores = TripDebriefCalculator.computeScores(trip);

        // Bind data lokal instan (0 ms — Screen 18)
        String dest = trip.destinationName != null ? trip.destinationName : "Tujuan Konvoi";
        String dateStr = new SimpleDateFormat("EEEE, d MMM yyyy", new Locale("id", "ID"))
                .format(new Date(trip.timestamp > 0 ? trip.timestamp : System.currentTimeMillis()));
        String veh = "MOBIL".equalsIgnoreCase(trip.vehicleType) ? "Mobil" : "Motor";
        String roleLabel = "HOST".equalsIgnoreCase(trip.role) ? "Host"
                : "SWEEPER".equalsIgnoreCase(trip.role) ? "Sweeper" : "Anggota";
        ((TextView) view.findViewById(R.id.tvDebriefDest)).setText(dest.toUpperCase(Locale.getDefault()));
        ((TextView) view.findViewById(R.id.tvDebriefMeta)).setText(
                dateStr + "\nRombongan: " + Math.max(1, trip.memberCount) + " pengendara"
                        + "\nKendaraan: " + veh + "\nPeran: " + roleLabel);
        ((TextView) view.findViewById(R.id.tvDebriefDist)).setText(
                String.format(Locale.getDefault(), "%.1f km", trip.totalDistanceKm));
        long mins = Math.max(1L, trip.durationMinutes);
        String durLabel = mins >= 60L
                ? ((mins / 60L) + "j " + (mins % 60L) + "m")
                : (mins + " mnt");
        ((TextView) view.findViewById(R.id.tvDebriefDur)).setText(durLabel);
        ((TextView) view.findViewById(R.id.tvDebriefAvg)).setText(
                Math.round(trip.avgSpeedKmh) + " km/j");
        ((TextView) view.findViewById(R.id.tvDebriefMax)).setText(
                "Maks " + Math.round(trip.maxSpeedKmh) + " km/j");

        // Fallback teks siap bagikan instan agar tombol WhatsApp selalu aktif walau AI masih memuat
        latestShareText = String.format(Locale.getDefault(),
                "Laporan Konvoi KoncoDalan — %s\nJarak %.1f km | Durasi %s | Rata-rata %d km/j | %d SOS",
                dest, trip.totalDistanceKm, durLabel, Math.round(trip.avgSpeedKmh), trip.sosCount);

        RouteTraceView traceView = view.findViewById(R.id.routeTraceView);
        if (traceView != null) {
            routePoints.clear();
            if (trip.routeTraceJson != null && !trip.routeTraceJson.trim().isEmpty()) {
                try {
                    double[][] points = new com.google.gson.Gson().fromJson(trip.routeTraceJson, double[][].class);
                    if (points != null) {
                        for (double[] point : points) {
                            if (point != null && point.length >= 2
                                    && Double.isFinite(point[0]) && Double.isFinite(point[1])) {
                                routePoints.add(new GeoPoint(point[0], point[1]));
                            }
                        }
                    }
                } catch (Exception ignored) {
                    routePoints.clear();
                }
            }
            traceView.setRoutePoints(routePoints);
        }

        // 3 Fakta Perjalanan Nyata + Kotak Status SOS (Screen 18 — merah jika ada SOS)
        TextView tvHazardChip = view.findViewById(R.id.tvDebriefHazardChip);
        TextView tvStopsChip = view.findViewById(R.id.tvDebriefStopsChip);
        if (tvHazardChip != null) {
            tvHazardChip.setText(trip.hazardCount + " Hambatan");
        }
        boolean hasStops = trip.transitSummary != null && !trip.transitSummary.trim().isEmpty();
        if (tvStopsChip != null) {
            if (hasStops) {
                int stopCount = trip.transitSummary.split(",").length;
                tvStopsChip.setText(stopCount + " Singgah");
            } else {
                tvStopsChip.setText("Langsung");
            }
        }

        // Timeline mini perjalanan di kiri bawah peta jejak rute
        String timeEnd = new SimpleDateFormat("HH.mm", Locale.getDefault())
                .format(new Date(trip.timestamp > 0 ? trip.timestamp : System.currentTimeMillis()));
        String timeline = hasStops
                ? ("Berangkat → " + trip.transitSummary + " → " + timeEnd + " " + dest)
                : ("Berangkat → Langsung → " + timeEnd + " " + dest);
        ((TextView) view.findViewById(R.id.tvDebriefTimeline)).setText(routePoints.size() < 2 ? "Ilustrasi rute · " + dest : timeline);

        view.findViewById(R.id.btnDebriefShareText).setOnClickListener(v -> shareText());
        view.findViewById(R.id.btnDebriefShareImage).setOnClickListener(v -> openStoryPreview());

        // Cek cache Room DB dulu agar hemat kuota AI (cukup generate 1x per perjalanan)
        if (trip.aiDebriefJson != null && !trip.aiDebriefJson.trim().isEmpty()) {
            try {
                JsonObject cached = JsonParser.parseString(trip.aiDebriefJson).getAsJsonObject();
                bindDebriefJson(cached);
                return;
            } catch (Exception ignored) {}
        }

        requestDebriefFromServer();
    }

    private void requestDebriefFromServer() {
        Map<String, Object> body = new HashMap<>();
        body.put("destination_name", trip.destinationName != null ? trip.destinationName : "Tujuan");
        body.put("vehicle_type", trip.vehicleType != null ? trip.vehicleType : "MOTOR");
        body.put("role", trip.role != null ? trip.role : "HOST");
        body.put("member_count", Math.max(1, trip.memberCount));
        body.put("distance_km", trip.totalDistanceKm);
        body.put("duration_min", Math.max(1L, trip.durationMinutes));
        body.put("avg_speed_kmh", trip.avgSpeedKmh);
        body.put("max_speed_kmh", trip.maxSpeedKmh);
        body.put("pace_score", scores.paceScore);
        body.put("cohesion_score", scores.cohesionScore);
        body.put("safety_score", scores.safetyScore);
        body.put("stops_summary", trip.transitSummary != null ? trip.transitSummary : "Langsung");
        body.put("incidents_summary", trip.sosCount > 0
                ? (trip.sosCount + " SOS, " + trip.hazardCount + " hambatan")
                : ("Zero SOS, " + trip.hazardCount + " hambatan"));

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            user.getIdToken(false)
                    .addOnSuccessListener(r -> callDebriefApi(r.getToken() != null ? "Bearer " + r.getToken() : null, body))
                    .addOnFailureListener(e -> callDebriefApi(null, body));
        } else {
            callDebriefApi(null, body);
        }
    }

    private void callDebriefApi(@Nullable String authHeader, Map<String, Object> body) {
        RetrofitClient.getAiService().requestTripDebrief(authHeader, body)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (!isAdded()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            bindDebriefJson(response.body());
                            persistDebriefToRoom(response.body());
                        } else {
                            // Jangan simpan fallback offline ke Room DB agar bisa mengambil evaluasi AI saat online kembali
                            bindDebriefJson(TripDebriefCalculator.buildOfflineDebrief(trip, scores));
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (!isAdded()) return;
                        bindDebriefJson(TripDebriefCalculator.buildOfflineDebrief(trip, scores));
                    }
                });
    }

    private void bindDebriefJson(JsonObject data) {
        if (!isAdded()) return;
        pbLoading.setVisibility(View.GONE);
        String summary = str(data, "summary", "");
        tvSummary.setText(summary.isEmpty() ? "Perjalanan konvoi tercatat aman." : ("\"" + summary + "\""));
        String tip = str(data, "role_tip", "");
        if (!tip.isEmpty()) {
            tvRoleTip.setVisibility(View.VISIBLE);
            tvRoleTip.setText("Tips Peran: " + tip);
        } else {
            tvRoleTip.setVisibility(View.GONE);
        }
        latestShareText = str(data, "share_text", summary);
    }

    private void persistDebriefToRoom(JsonObject data) {
        if (trip == null || trip.id <= 0 || !isAdded()) return;
        final String json = data.toString();
        trip.aiDebriefJson = json;
        final int tripId = trip.id;
        AppDatabase db = AppDatabase.getInstance(requireContext());
        AppDatabase.databaseWriteExecutor.execute(() -> db.tripHistoryDao().updateAiDebrief(tripId, json));
    }

    private void shareText() {
        if (!isAdded() || latestShareText.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, latestShareText);
        startActivity(Intent.createChooser(intent, "Bagikan Laporan Konvoi"));
    }

    private void openStoryPreview() {
        if (!isAdded() || cardShareable == null) return;
        int w = cardShareable.getWidth();
        int h = cardShareable.getHeight();
        if (w <= 0 || h <= 0) {
            shareText();
            return;
        }
        final Bitmap bmp;
        try {
            int storyWidth = 1080;
            int storyHeight = 1920;
            bmp = Bitmap.createBitmap(storyWidth, storyHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.rgb(15, 23, 42));
            float scale = Math.min((float) storyWidth / w, (float) storyHeight / h);
            canvas.translate((storyWidth - w * scale) / 2f, (storyHeight - h * scale) / 2f);
            canvas.scale(scale, scale);
            cardShareable.draw(canvas);
        } catch (Throwable t) {
            shareText();
            return;
        }

        final Context appCtx = requireContext().getApplicationContext();
        final String shareCaption = latestShareText;
        AppDatabase.databaseWriteExecutor.execute(() -> {
            Uri uri = null;
            try {
                File dir = new File(appCtx.getCacheDir(), "ride_cards");
                if (!dir.exists()) dir.mkdirs();
                File[] oldFiles = dir.listFiles();
                if (oldFiles != null && oldFiles.length > 5) {
                    for (File old : oldFiles) old.delete();
                }
                File file = File.createTempFile("story_", ".png", dir);
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, fos);
                }
                uri = FileProvider.getUriForFile(
                        appCtx,
                        appCtx.getPackageName() + ".fileprovider",
                        file
                );
            } catch (Exception ignored) {
                uri = null;
            } finally {
                if (!bmp.isRecycled()) bmp.recycle();
            }

            final Uri finalUri = uri;
            Activity act = getActivity();
            if (act != null && !act.isFinishing()) {
                act.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    if (finalUri == null) {
                        Toast.makeText(getContext(), "Gagal membuat gambar kartu, membagikan teks.", Toast.LENGTH_SHORT).show();
                        shareText();
                        return;
                    }
                    Intent preview = new Intent(requireContext(), StoryPreviewActivity.class);
                    preview.setData(finalUri);
                    preview.putExtra(Intent.EXTRA_TEXT, shareCaption);
                    preview.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(preview);
                });
            }
        });
    }

    private String str(JsonObject obj, String key, String def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return def;
        String v = obj.get(key).getAsString().trim();
        return v.isEmpty() ? def : v;
    }
}
