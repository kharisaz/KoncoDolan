package com.koncodalan.ui;

import android.graphics.Typeface;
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
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.koncodalan.R;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;

public class TransitPickerBottomSheet extends BottomSheetDialogFragment {

    public interface TransitPickListener {
        void onPlacePicked(PlaceResult place);
    }

    public interface ModeSwitchListener {
        void onModeChanged(boolean alongRoute);
    }

    private String title;
    private String subtitle = "Diurutkan dari lokasi paling dekat dengan posisimu";
    private List<PlaceResult> places = new ArrayList<>();
    private boolean hasActiveRoute = false;
    private boolean alongRouteMode = false;
    private TransitPickListener listener;
    private ModeSwitchListener modeSwitchListener;

    private LinearLayout listBox;
    private TextView tvSubtitle;
    private View pbLoading;

    public void setConfig(String title, List<PlaceResult> places, boolean hasActiveRoute,
                          TransitPickListener listener, ModeSwitchListener modeSwitchListener) {
        this.title = title;
        this.places = places != null ? new ArrayList<>(places) : new ArrayList<>();
        this.hasActiveRoute = hasActiveRoute;
        this.listener = listener;
        this.modeSwitchListener = modeSwitchListener;
    }

    public void setLoading(boolean loading) {
        if (pbLoading != null) {
            pbLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
    }

    public void updateNearestPlacesIfNotAlongRoute(List<PlaceResult> newPlaces, String newSubtitle) {
        if (alongRouteMode) return;
        updatePlaces(newPlaces, newSubtitle, false);
    }

    public void updatePlaces(List<PlaceResult> newPlaces, String newSubtitle, boolean isAlongRoute) {
        this.places = newPlaces != null ? new ArrayList<>(newPlaces) : new ArrayList<>();
        this.subtitle = newSubtitle;
        this.alongRouteMode = isAlongRoute;
        if (pbLoading != null) pbLoading.setVisibility(View.GONE);
        if (tvSubtitle != null && newSubtitle != null) tvSubtitle.setText(newSubtitle);
        renderList();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_transit_picker, container, false);
        view.findViewById(R.id.btnCloseTransitPicker).setOnClickListener(v -> dismiss());

        TextView tvTitle = view.findViewById(R.id.tvTransitPickerTitle);
        if (title != null && !title.isEmpty()) tvTitle.setText(title);

        tvSubtitle = view.findViewById(R.id.tvTransitPickerSubtitle);
        tvSubtitle.setText(subtitle);
        pbLoading = view.findViewById(R.id.pbTransitPickerLoading);
        listBox = view.findViewById(R.id.layoutTransitPickerList);

        MaterialButtonToggleGroup toggle = view.findViewById(R.id.toggleTransitMode);
        View btnAlong = view.findViewById(R.id.btnTransitModeAlongRoute);
        btnAlong.setEnabled(hasActiveRoute);
        btnAlong.setAlpha(hasActiveRoute ? 1f : 0.45f);

        toggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            boolean wantAlong = (checkedId == R.id.btnTransitModeAlongRoute);
            if (wantAlong == alongRouteMode) return;
            alongRouteMode = wantAlong;
            setLoading(true);
            if (modeSwitchListener != null) {
                modeSwitchListener.onModeChanged(wantAlong);
            }
        });

        renderList();
        return view;
    }

    private void renderList() {
        if (listBox == null || !isAdded()) return;
        listBox.removeAllViews();

        if (places.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("Belum ada titik singgah ditemukan untuk mode ini.");
            empty.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
            empty.setTextSize(13f);
            empty.setPadding(8, 16, 8, 16);
            listBox.addView(empty);
            return;
        }

        float d = requireContext().getResources().getDisplayMetrics().density;
        int limit = Math.min(8, places.size());
        for (int i = 0; i < limit; i++) {
            PlaceResult p = places.get(i);
            boolean isTopPick = (i == 0);

            MaterialCardView card = new MaterialCardView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(8 * d);
            card.setLayoutParams(lp);
            card.setRadius(14 * d);
            card.setCardElevation(0f);
            card.setStrokeWidth(Math.max(1, Math.round(1.5f * d)));
            card.setStrokeColor(ContextCompat.getColor(requireContext(),
                    isTopPick ? R.color.accent : R.color.stroke_subtle));
            card.setCardBackgroundColor(ContextCompat.getColor(requireContext(),
                    isTopPick ? R.color.accent_container : R.color.surface_subtle));
            card.setClickable(true);
            card.setFocusable(true);

            LinearLayout inner = new LinearLayout(requireContext());
            inner.setOrientation(LinearLayout.VERTICAL);
            int padH = Math.round(14 * d);
            int padV = Math.round(11 * d);
            inner.setPadding(padH, padV, padH, padV);

            TextView tvName = new TextView(requireContext());
            String prefix = isTopPick ? (alongRouteMode ? "★ Sejalur Terdekat • " : "★ Terdekat • ") : "";
            tvName.setText(prefix + p.getName());
            tvName.setTextColor(ContextCompat.getColor(requireContext(),
                    isTopPick ? R.color.on_accent_container : R.color.text_primary));
            tvName.setTextSize(15f);
            tvName.setTypeface(null, Typeface.BOLD);

            TextView tvMeta = new TextView(requireContext());
            String meta = alongRouteMode
                    ? p.getAddress()
                    : (RoomCodeUtil.formatDistance(p.getDistanceMeters()) + " • " + p.getAddress());
            tvMeta.setText(meta);
            tvMeta.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
            tvMeta.setTextSize(12f);
            tvMeta.setMaxLines(2);

            inner.addView(tvName);
            inner.addView(tvMeta);
            card.addView(inner);
            card.setOnClickListener(v -> {
                if (listener != null) listener.onPlacePicked(p);
                dismiss();
            });
            listBox.addView(card);
        }
    }
}
