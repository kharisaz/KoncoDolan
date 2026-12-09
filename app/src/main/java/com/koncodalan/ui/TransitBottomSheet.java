package com.koncodalan.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.koncodalan.R;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.util.RoomCodeUtil;
import java.util.List;

/**
 * Layar 17 — Unified Ajukan & Pilih Titik Singgah:
 * Cari manual, 4 kategori cepat (SPBU/Masjid/Rest Area/Bengkel), toggle Terdekat vs Sejalur Rute,
 * kartu rekomendasi utama berwarna Warm Brass, dan daftar kandidat 1-tap langsung di dalam sheet.
 */
public class TransitBottomSheet extends BottomSheetDialogFragment {

    public interface TransitActionListener {
        void onFetchCandidates(String category, boolean alongRoute);
        void onPlaceSelected(PlaceResult place, String category);
        void onCustomPlaceRequested(String query);
        void onHostDecision(TransitPoint point, boolean approved);
        void onClearTransitsRequested();
    }

    private TransitActionListener listener;
    private boolean isHost = false;
    private boolean hasActiveRoute = false;
    private TransitPoint pendingPoint;
    private String activeTransitsSummary;

    private String selectedCategory = "SPBU";
    private boolean alongRouteMode = false;
    private boolean customSearchActive = false;

    private MaterialCardView chipSpbu;
    private MaterialCardView chipMasjid;
    private MaterialCardView chipRest;
    private MaterialCardView chipBengkel;
    private TextView btnModeNearest;
    private TextView btnModeAlong;
    private View pbLoading;
    private TextView tvHint;
    private LinearLayout layoutCandidates;

    public void setConfig(boolean isHost, boolean hasActiveRoute, TransitPoint pendingPoint,
                          String activeTransitsSummary, TransitActionListener listener) {
        this.isHost = isHost;
        this.hasActiveRoute = hasActiveRoute;
        this.alongRouteMode = hasActiveRoute;
        this.pendingPoint = pendingPoint;
        this.activeTransitsSummary = activeTransitsSummary;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_transit, container, false);

        View btnClose = view.findViewById(R.id.btnCloseTransit);
        if (btnClose != null) btnClose.setOnClickListener(v -> dismiss());

        // Tampilkan titik singgah aktif jika sudah ada
        View layoutActive = view.findViewById(R.id.layoutActiveTransits);
        TextView tvActiveInfo = view.findViewById(R.id.tvActiveTransitsInfo);
        View btnClear = view.findViewById(R.id.btnClearTransitsSheet);
        if (!TextUtils.isEmpty(activeTransitsSummary)) {
            layoutActive.setVisibility(View.VISIBLE);
            tvActiveInfo.setText("Singgah aktif: " + activeTransitsSummary);
            if (isHost) {
                btnClear.setVisibility(View.VISIBLE);
                btnClear.setOnClickListener(v -> {
                    if (listener != null) listener.onClearTransitsRequested();
                    dismiss();
                });
            }
        }

        // Panel Persetujuan Khusus Host jika ada Request Pending
        View layoutApproval = view.findViewById(R.id.layoutPendingApproval);
        TextView tvPendingInfo = view.findViewById(R.id.tvPendingInfo);
        if (isHost && pendingPoint != null) {
            layoutApproval.setVisibility(View.VISIBLE);
            tvPendingInfo.setText(pendingPoint.getRequestedByName() + " mengusulkan singgah di "
                    + pendingPoint.getName() + " (" + pendingPoint.getCategory() + ")");

            view.findViewById(R.id.btnApproveTransit).setOnClickListener(v -> {
                if (listener != null) listener.onHostDecision(pendingPoint, true);
                dismiss();
            });
            view.findViewById(R.id.btnRejectTransit).setOnClickListener(v -> {
                if (listener != null) listener.onHostDecision(pendingPoint, false);
                dismiss();
            });
        }

        // Cari manual nama tempat singgah
        EditText etCustom = view.findViewById(R.id.etCustomTransitQuery);
        Runnable runCustomSearch = () -> {
            String q = etCustom.getText().toString().trim();
            if (q.isEmpty()) {
                Toast.makeText(getContext(), "Ketik nama tempat singgah dulu", Toast.LENGTH_SHORT).show();
                return;
            }
            customSearchActive = true;
            setLoading(true);
            if (listener != null) listener.onCustomPlaceRequested(q);
        };
        view.findViewById(R.id.btnSearchCustomTransit).setOnClickListener(v -> runCustomSearch.run());
        etCustom.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                runCustomSearch.run();
                return true;
            }
            return false;
        });

        chipSpbu = view.findViewById(R.id.btnReqSpbu);
        chipMasjid = view.findViewById(R.id.btnReqMasjid);
        chipRest = view.findViewById(R.id.btnReqRestArea);
        chipBengkel = view.findViewById(R.id.btnReqBengkel);
        btnModeNearest = view.findViewById(R.id.btnTransitModeNearest);
        btnModeAlong = view.findViewById(R.id.btnTransitModeAlong);
        pbLoading = view.findViewById(R.id.pbTransitCandidates);
        tvHint = view.findViewById(R.id.tvTransitCandidateHint);
        layoutCandidates = view.findViewById(R.id.layoutTransitCandidates);

        chipSpbu.setOnClickListener(v -> switchCategory("SPBU"));
        chipMasjid.setOnClickListener(v -> switchCategory("MASJID"));
        chipRest.setOnClickListener(v -> switchCategory("REST_AREA"));
        chipBengkel.setOnClickListener(v -> switchCategory("BENGKEL"));

        View segCard = view.findViewById(R.id.layoutTransitModeSeg);
        if (!hasActiveRoute && segCard != null) {
            alongRouteMode = false;
            btnModeAlong.setAlpha(0.45f);
        }
        btnModeNearest.setOnClickListener(v -> {
            if (alongRouteMode) {
                alongRouteMode = false;
                updateModeToggleVisual();
                triggerCandidateFetch();
            }
        });
        btnModeAlong.setOnClickListener(v -> {
            if (!hasActiveRoute) {
                Toast.makeText(getContext(), "Atur tujuan konvoi dulu untuk mode Sejalur Rute", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!alongRouteMode) {
                alongRouteMode = true;
                updateModeToggleVisual();
                triggerCandidateFetch();
            }
        });

        updateCategoryChipsVisual();
        updateModeToggleVisual();
        triggerCandidateFetch();
        return view;
    }

    private void switchCategory(String category) {
        customSearchActive = false;
        selectedCategory = category;
        updateCategoryChipsVisual();
        triggerCandidateFetch();
    }

    private void triggerCandidateFetch() {
        customSearchActive = false;
        setLoading(true);
        if (listener != null) listener.onFetchCandidates(selectedCategory, alongRouteMode);
    }

    public void updateCategoryCandidates(@Nullable List<PlaceResult> places, boolean isAlongResult) {
        if (customSearchActive) return;
        updateCandidates(places, isAlongResult);
    }

    public void updateCustomCandidates(@Nullable List<PlaceResult> places) {
        customSearchActive = true;
        updateCandidates(places, false);
    }

    public void setLoading(boolean loading) {
        if (!isAdded()) return;
        if (pbLoading != null) pbLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (loading && tvHint != null) {
            tvHint.setVisibility(View.VISIBLE);
            tvHint.setText(alongRouteMode
                    ? "Mencari opsi sejalur di depan rute aktif…"
                    : "Mencari lokasi terdekat dari posisimu…");
        }
    }

    public void showCandidateError(String message) {
        if (!isAdded()) return;
        setLoading(false);
        if (layoutCandidates != null) layoutCandidates.removeAllViews();
        if (tvHint != null) {
            tvHint.setVisibility(View.VISIBLE);
            tvHint.setText(message != null ? message : "Tidak ditemukan lokasi singgah.");
        }
    }

    public void updateCandidates(@Nullable List<PlaceResult> places, boolean isAlongResult) {
        if (!isAdded() || layoutCandidates == null) return;
        setLoading(false);
        layoutCandidates.removeAllViews();

        if (places == null || places.isEmpty()) {
            if (tvHint != null) {
                tvHint.setVisibility(View.VISIBLE);
                tvHint.setText("Belum ada hasil untuk kategori ini. Coba ubah mode atau cari manual.");
            }
            return;
        }
        if (tvHint != null) tvHint.setVisibility(View.GONE);

        Context ctx = requireContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        int limit = Math.min(places.size(), 6);
        String ctaLabel = isHost ? "Tambahkan Singgah" : "Ajukan ke Host";
        String pillLabel = isHost ? "Tambah" : "Ajukan";

        for (int i = 0; i < limit; i++) {
            PlaceResult place = places.get(i);
            int distMeters = Math.round(place.getDistanceMeters());
            String distStr = RoomCodeUtil.formatDistance(distMeters);
            int extraMin = Math.max(1, Math.round(distMeters / 800f));

            if (i == 0) {
                // Kartu Highlight Rekomendasi #1 (Warm Brass — Screen 17)
                MaterialCardView topCard = new MaterialCardView(ctx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (8 * d);
                topCard.setLayoutParams(lp);
                topCard.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_container));
                topCard.setRadius(16 * d);
                topCard.setCardElevation(0f);
                topCard.setStrokeColor(ContextCompat.getColor(ctx, R.color.accent));
                topCard.setStrokeWidth((int) (1.5f * d));

                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (12 * d));

                LinearLayout headerRow = new LinearLayout(ctx);
                headerRow.setOrientation(LinearLayout.HORIZONTAL);
                headerRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView tvName = new TextView(ctx);
                tvName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                tvName.setText("★ " + place.getName());
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.on_accent_container));
                tvName.setTextSize(13.5f);
                tvName.setTypeface(null, Typeface.BOLD);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                headerRow.addView(tvName);

                TextView tvEta = new TextView(ctx);
                tvEta.setText("+" + extraMin + " mnt");
                tvEta.setTextColor(ContextCompat.getColor(ctx, R.color.status_ok));
                tvEta.setTextSize(11f);
                tvEta.setTypeface(null, Typeface.BOLD);
                GradientDrawable etaBg = new GradientDrawable();
                etaBg.setCornerRadius(999 * d);
                etaBg.setColor(ContextCompat.getColor(ctx, R.color.status_ok_container));
                tvEta.setBackground(etaBg);
                tvEta.setPadding((int) (8 * d), (int) (3 * d), (int) (8 * d), (int) (3 * d));
                headerRow.addView(tvEta);
                col.addView(headerRow);

                StringBuilder sub = new StringBuilder();
                sub.append(distStr).append(isAlongResult ? " di depan · Sejalur rute" : " dari posisimu");
                if (place.getOpeningHours() != null && !place.getOpeningHours().isEmpty()) {
                    sub.append(" · ").append(place.getOpeningHours());
                }
                TextView tvSub = new TextView(ctx);
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = (int) (4 * d);
                tvSub.setLayoutParams(subLp);
                tvSub.setText(sub.toString());
                tvSub.setTextColor(ContextCompat.getColor(ctx, R.color.on_accent_container));
                tvSub.setTextSize(11.5f);
                tvSub.setMaxLines(1);
                tvSub.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(tvSub);

                MaterialButton btnPropose = new MaterialButton(ctx);
                LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d));
                btnLp.topMargin = (int) (10 * d);
                btnPropose.setLayoutParams(btnLp);
                btnPropose.setInsetTop(0);
                btnPropose.setInsetBottom(0);
                btnPropose.setCornerRadius((int) (12 * d));
                btnPropose.setBackgroundTintList(ContextCompat.getColorStateList(ctx, R.color.primary));
                btnPropose.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_btn));
                btnPropose.setText(ctaLabel);
                btnPropose.setTextSize(13f);
                btnPropose.setAllCaps(false);
                btnPropose.setTypeface(null, Typeface.BOLD);
                btnPropose.setOnClickListener(v -> choosePlace(place));
                col.addView(btnPropose);

                topCard.addView(col);
                layoutCandidates.addView(topCard);
            } else {
                // Baris Kandidat Berikutnya (Clean Card + Badge Ajukan — Screen 17)
                MaterialCardView card = new MaterialCardView(ctx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (8 * d);
                card.setLayoutParams(lp);
                card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card));
                card.setRadius(14 * d);
                card.setCardElevation(0f);
                card.setStrokeColor(ContextCompat.getColor(ctx, R.color.stroke_subtle));
                card.setStrokeWidth((int) Math.max(1f, d));
                card.setClickable(true);
                card.setFocusable(true);
                card.setOnClickListener(v -> choosePlace(place));

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding((int) (14 * d), (int) (11 * d), (int) (12 * d), (int) (11 * d));

                LinearLayout textCol = new LinearLayout(ctx);
                textCol.setOrientation(LinearLayout.VERTICAL);
                textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tvName = new TextView(ctx);
                tvName.setText(place.getName());
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
                tvName.setTextSize(13f);
                tvName.setTypeface(null, Typeface.BOLD);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                textCol.addView(tvName);

                TextView tvMeta = new TextView(ctx);
                tvMeta.setText(distStr + (isAlongResult ? " di depan · +" : " · +") + extraMin + " mnt");
                tvMeta.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
                tvMeta.setTextSize(11.5f);
                textCol.addView(tvMeta);
                row.addView(textCol);

                TextView badge = new TextView(ctx);
                badge.setText(pillLabel);
                badge.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
                badge.setTextSize(11.5f);
                badge.setTypeface(null, Typeface.BOLD);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(999 * d);
                bg.setColor(ContextCompat.getColor(ctx, R.color.primary_container));
                badge.setBackground(bg);
                badge.setPadding((int) (12 * d), (int) (5 * d), (int) (12 * d), (int) (5 * d));
                row.addView(badge);

                card.addView(row);
                layoutCandidates.addView(card);
            }
        }
    }

    private void choosePlace(PlaceResult place) {
        String cat = customSearchActive ? "CUSTOM" : selectedCategory;
        if (listener != null) listener.onPlaceSelected(place, cat);
        dismiss();
    }

    private void updateCategoryChipsVisual() {
        if (!isAdded()) return;
        styleChip(chipSpbu, "SPBU".equals(selectedCategory));
        styleChip(chipMasjid, "MASJID".equals(selectedCategory));
        styleChip(chipRest, "REST_AREA".equals(selectedCategory));
        styleChip(chipBengkel, "BENGKEL".equals(selectedCategory));
    }

    private void styleChip(@Nullable MaterialCardView chip, boolean active) {
        if (chip == null || !isAdded()) return;
        Context ctx = requireContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        chip.setCardBackgroundColor(ContextCompat.getColor(ctx,
                active ? R.color.primary_container : R.color.surface_subtle));
        chip.setStrokeColor(ContextCompat.getColor(ctx,
                active ? R.color.primary : R.color.stroke_subtle));
        chip.setStrokeWidth((int) Math.max(1f, (active ? 1.5f : 1f) * d));
    }

    private void updateModeToggleVisual() {
        if (!isAdded() || btnModeNearest == null || btnModeAlong == null) return;
        Context ctx = requireContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        GradientDrawable activeBg = new GradientDrawable();
        activeBg.setColor(ContextCompat.getColor(ctx, R.color.surface_card));
        activeBg.setCornerRadius(9 * d);

        if (alongRouteMode) {
            btnModeAlong.setBackground(activeBg);
            btnModeAlong.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
            btnModeNearest.setBackground(null);
            btnModeNearest.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        } else {
            btnModeNearest.setBackground(activeBg);
            btnModeNearest.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
            btnModeAlong.setBackground(null);
            btnModeAlong.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        }
    }
}
