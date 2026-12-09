package com.koncodalan.ui;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.progressindicator.LinearProgressIndicator;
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
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Konsep 1: AI Post-Trip Ride Debrief (3 Pilar Skor Konvoi + Timeline Mini +
 * Catatan Sesuai Peran + Kartu Ringkasan Siap Bagikan Gambar PNG & Teks WhatsApp).
 */
public class TripDebriefBottomSheet extends BottomSheetDialogFragment {

    private TripHistoryEntity trip;
    private TripDebriefCalculator.Scores scores;
    private String latestShareText = "";

    private View pbLoading;
    private View cardShareable;
    private TextView tvVerdict;
    private TextView tvSummary;
    private TextView tvNotePace;
    private TextView tvNoteCohesion;
    private TextView tvNoteSafety;
    private TextView tvRoleTip;

    public void setTrip(TripHistoryEntity trip) {
        this.trip = trip;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_trip_debrief, container, false);
        view.findViewById(R.id.btnCloseDebrief).setOnClickListener(v -> dismiss());

        if (trip == null) {
            dismiss();
            return view;
        }

        pbLoading = view.findViewById(R.id.pbDebriefLoading);
        cardShareable = view.findViewById(R.id.cardShareableRide);
        tvVerdict = view.findViewById(R.id.tvDebriefVerdict);
        tvSummary = view.findViewById(R.id.tvDebriefSummary);
        tvNotePace = view.findViewById(R.id.tvNotePace);
        tvNoteCohesion = view.findViewById(R.id.tvNoteCohesion);
        tvNoteSafety = view.findViewById(R.id.tvNoteSafety);
        tvRoleTip = view.findViewById(R.id.tvDebriefRoleTip);

        scores = TripDebriefCalculator.computeScores(trip);

        // Bind data lokal instan (0 ms)
        String dest = trip.destinationName != null ? trip.destinationName : "Tujuan Konvoi";
        String dateStr = new SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.getDefault())
                .format(new Date(trip.timestamp > 0 ? trip.timestamp : System.currentTimeMillis()));
        String veh = "MOBIL".equalsIgnoreCase(trip.vehicleType) ? "Mobil" : "Motor";
        ((TextView) view.findViewById(R.id.tvDebriefDest)).setText(dest);
        ((TextView) view.findViewById(R.id.tvDebriefMeta)).setText(
                dateStr + " • " + Math.max(1, trip.memberCount) + " " + veh);
        ((TextView) view.findViewById(R.id.tvDebriefDist)).setText(
                String.format(Locale.getDefault(), "%.1f km", trip.totalDistanceKm));
        ((TextView) view.findViewById(R.id.tvDebriefDur)).setText(
                Math.max(1L, trip.durationMinutes) + " mnt");
        ((TextView) view.findViewById(R.id.tvDebriefAvg)).setText(
                Math.round(trip.avgSpeedKmh) + " km/j");
        ((TextView) view.findViewById(R.id.tvDebriefMax)).setText(
                Math.round(trip.maxSpeedKmh) + " km/j");

        ((TextView) view.findViewById(R.id.tvScorePace)).setText(scores.paceScore + "/100");
        ((LinearProgressIndicator) view.findViewById(R.id.pbScorePace)).setProgress(scores.paceScore);
        ((TextView) view.findViewById(R.id.tvScoreCohesion)).setText(scores.cohesionScore + "/100");
        ((LinearProgressIndicator) view.findViewById(R.id.pbScoreCohesion)).setProgress(scores.cohesionScore);
        ((TextView) view.findViewById(R.id.tvScoreSafety)).setText(scores.safetyScore + "/100");
        ((LinearProgressIndicator) view.findViewById(R.id.pbScoreSafety)).setProgress(scores.safetyScore);

        // Timeline mini perjalanan
        String stops = (trip.transitSummary != null && !trip.transitSummary.isEmpty())
                ? trip.transitSummary : "Langsung tanpa singgah";
        String hazNote = trip.hazardCount > 0 ? (" → " + trip.hazardCount + " Info Hambatan") : "";
        String sosNote = trip.sosCount > 0 ? (" → " + trip.sosCount + " SOS") : "";
        ((TextView) view.findViewById(R.id.tvDebriefTimeline)).setText(
                "Alur: Berangkat → Singgah: " + stops + hazNote + sosNote + " → Tiba di " + dest);

        view.findViewById(R.id.btnDebriefShareText).setOnClickListener(v -> shareText());
        view.findViewById(R.id.btnDebriefShareImage).setOnClickListener(v -> shareCardAsPng());

        // Cek cache Room DB dulu agar hemat kuota AI (cukup generate 1x per perjalanan)
        if (trip.aiDebriefJson != null && !trip.aiDebriefJson.trim().isEmpty()) {
            try {
                JsonObject cached = JsonParser.parseString(trip.aiDebriefJson).getAsJsonObject();
                bindDebriefJson(cached);
                return view;
            } catch (Exception ignored) {}
        }

        requestDebriefFromServer();
        return view;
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
                        JsonObject data = (response.isSuccessful() && response.body() != null)
                                ? response.body()
                                : TripDebriefCalculator.buildOfflineDebrief(trip, scores);
                        bindDebriefJson(data);
                        persistDebriefToRoom(data);
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (!isAdded()) return;
                        JsonObject fallback = TripDebriefCalculator.buildOfflineDebrief(trip, scores);
                        bindDebriefJson(fallback);
                        persistDebriefToRoom(fallback);
                    }
                });
    }

    private void bindDebriefJson(JsonObject data) {
        if (!isAdded()) return;
        pbLoading.setVisibility(View.GONE);
        tvVerdict.setText(str(data, "verdict", "Perjalanan Selesai"));
        tvSummary.setText(str(data, "summary", ""));
        tvNotePace.setText(str(data, "pace_note", ""));
        tvNoteCohesion.setText(str(data, "cohesion_note", ""));
        tvNoteSafety.setText(str(data, "safety_note", ""));
        tvRoleTip.setText("Tips Peran: " + str(data, "role_tip", ""));
        latestShareText = str(data, "share_text", tvSummary.getText().toString());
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

    private void shareCardAsPng() {
        if (!isAdded() || cardShareable == null) return;
        try {
            int w = cardShareable.getWidth();
            int h = cardShareable.getHeight();
            if (w <= 0 || h <= 0) {
                shareText();
                return;
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            cardShareable.draw(canvas);

            File dir = new File(requireContext().getCacheDir(), "ride_cards");
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, "koncodalan_debrief.png");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos);
            }
            Uri uri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getPackageName() + ".fileprovider",
                    file
            );
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/png");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_TEXT, latestShareText);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Bagikan Kartu Konvoi"));
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Gagal membuat gambar kartu, membagikan teks.", Toast.LENGTH_SHORT).show();
            shareText();
        }
    }

    private String str(JsonObject obj, String key, String def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return def;
        String v = obj.get(key).getAsString().trim();
        return v.isEmpty() ? def : v;
    }
}
