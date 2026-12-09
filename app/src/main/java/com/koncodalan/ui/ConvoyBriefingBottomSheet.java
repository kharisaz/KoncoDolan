package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koncodalan.R;

/**
 * Konsep 2: Kartu Briefing AI Pra-Perjalanan (Cuaca Open-Meteo + Tempo/Formasi +
 * Checklist Interaktif + 1-Tap Terapkan Jarak Pisah + TTS/Siarkan ke Lobi).
 */
public class ConvoyBriefingBottomSheet extends BottomSheetDialogFragment {

    public interface BriefingActionListener {
        void onApplyRecommendedGap(int gapMeters);
        void onSpeakTts(String ttsScript);
        void onBroadcastBriefing(String message);
    }

    private BriefingActionListener listener;
    private boolean isHost = true;
    private String roomCodeMeta = "";
    private String destNameMeta = "";
    private String vehicleTypeMeta = "MOTOR";
    private int memberCountMeta = 1;
    private double distanceKmMeta = 0.0;
    private double durationMinMeta = 0.0;
    private JsonObject pendingData;

    private View pbLoading;
    private View cardContent;
    private View checklistSection;
    private View actionsRow;
    private TextView tvHeadline;
    private TextView tvWeather;
    private TextView tvPace;
    private TextView tvRest;
    private MaterialButton btnApplyGap;
    private LinearLayout checklistBox;

    private int recommendedGapMeters = 500;
    private String ttsScript = "";

    public void setConfig(boolean isHost, BriefingActionListener listener) {
        this.isHost = isHost;
        this.listener = listener;
    }

    public void setTripMeta(String roomCode, String destName, String vehicleType,
                            int memberCount, double distanceKm, double durationMin) {
        this.roomCodeMeta = roomCode != null ? roomCode : "";
        this.destNameMeta = destName != null ? destName : "";
        this.vehicleTypeMeta = vehicleType != null ? vehicleType : "MOTOR";
        this.memberCountMeta = Math.max(1, memberCount);
        this.distanceKmMeta = Math.max(0.0, distanceKm);
        this.durationMinMeta = Math.max(0.0, durationMin);
    }

    public void bindBriefing(JsonObject data) {
        this.pendingData = data;
        if (isAdded() && cardContent != null) {
            renderData(data);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_convoy_briefing, container, false);
        view.findViewById(R.id.btnCloseBriefing).setOnClickListener(v -> dismiss());

        pbLoading = view.findViewById(R.id.pbBriefingLoading);
        cardContent = view.findViewById(R.id.cardBriefingContent);
        checklistSection = view.findViewById(R.id.layoutBriefingChecklistSection);
        actionsRow = view.findViewById(R.id.layoutBriefingActions);
        tvHeadline = view.findViewById(R.id.tvBriefingHeadline);
        tvWeather = view.findViewById(R.id.tvBriefingWeather);
        tvPace = view.findViewById(R.id.tvBriefingPace);
        tvRest = view.findViewById(R.id.tvBriefingRest);
        btnApplyGap = view.findViewById(R.id.btnBriefingApplyGap);
        checklistBox = view.findViewById(R.id.layoutBriefingChecklist);

        TextView tvSub = view.findViewById(R.id.tvBriefingSubtitle);
        if (tvSub != null && (!roomCodeMeta.isEmpty() || !destNameMeta.isEmpty())) {
            tvSub.setText("Room " + roomCodeMeta + " • " + destNameMeta);
        }
        TextView tvDist = view.findViewById(R.id.tvBriefingDistMetric);
        if (tvDist != null) {
            tvDist.setText(String.format(java.util.Locale.getDefault(), "%.1f km", distanceKmMeta));
        }
        TextView tvEta = view.findViewById(R.id.tvBriefingEtaMetric);
        TextView tvEtaLbl = view.findViewById(R.id.tvBriefingEtaLabel);
        if (tvEta != null) {
            long mins = Math.max(1L, Math.round(durationMinMeta));
            tvEta.setText(mins >= 60 ? (mins / 60 + "j " + (mins % 60) + "m") : (mins + " mnt"));
        }
        if (tvEtaLbl != null) {
            tvEtaLbl.setText("MOBIL".equalsIgnoreCase(vehicleTypeMeta) ? "Est. Mobil" : "Est. Motor");
        }
        TextView tvMembers = view.findViewById(R.id.tvBriefingMembersMetric);
        if (tvMembers != null) {
            tvMembers.setText(memberCountMeta + " orang");
        }

        btnApplyGap.setVisibility(isHost ? View.VISIBLE : View.GONE);
        btnApplyGap.setOnClickListener(v -> {
            if (listener != null) listener.onApplyRecommendedGap(recommendedGapMeters);
            btnApplyGap.setText("✓ Jarak pisah " + recommendedGapMeters + " m diterapkan");
            btnApplyGap.setEnabled(false);
        });

        view.findViewById(R.id.btnBriefingSpeak).setOnClickListener(v -> {
            if (listener != null && !ttsScript.isEmpty()) listener.onSpeakTts(ttsScript);
        });

        view.findViewById(R.id.btnBriefingBroadcast).setOnClickListener(v -> {
            if (listener != null && !ttsScript.isEmpty()) listener.onBroadcastBriefing(ttsScript);
            dismiss();
        });

        if (pendingData != null) {
            renderData(pendingData);
        }
        return view;
    }

    private void renderData(JsonObject data) {
        if (data == null || !isAdded()) return;
        pbLoading.setVisibility(View.GONE);
        cardContent.setVisibility(View.VISIBLE);
        checklistSection.setVisibility(View.VISIBLE);
        actionsRow.setVisibility(View.VISIBLE);

        tvHeadline.setText(str(data, "headline", "Briefing Konvoi"));
        tvWeather.setText("Cuaca: " + str(data, "weather_summary", "Tidak tersedia"));
        tvPace.setText(str(data, "pace_advice", ""));
        tvRest.setText(str(data, "rest_plan", ""));

        recommendedGapMeters = safeInt(data, "recommended_gap_meters", 500);
        btnApplyGap.setText("Terapkan Jarak Pisah " + recommendedGapMeters + " m");
        ttsScript = str(data, "tts_script", tvPace.getText().toString());

        checklistBox.removeAllViews();
        if (data.has("checklist") && data.get("checklist").isJsonArray()) {
            JsonArray arr = data.getAsJsonArray("checklist");
            for (int i = 0; i < arr.size(); i++) {
                if (arr.get(i) == null || !arr.get(i).isJsonPrimitive()) continue;
                String item = arr.get(i).getAsString().trim();
                if (item.isEmpty()) continue;
                MaterialCheckBox cb = new MaterialCheckBox(requireContext());
                cb.setText(item);
                cb.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
                cb.setTextSize(13f);
                checklistBox.addView(cb);
            }
        }
    }

    private int safeInt(JsonObject obj, String key, int def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            return obj.get(key).getAsInt();
        } catch (Exception ignored) {
            return def;
        }
    }

    private String str(JsonObject obj, String key, String def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            String v = obj.get(key).getAsString().trim();
            return v.isEmpty() ? def : v;
        } catch (Exception ignored) {
            return def;
        }
    }
}
