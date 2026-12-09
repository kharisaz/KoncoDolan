package com.koncodalan.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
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
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.R;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;

/**
 * Sheet khusus BUAT KONVOI BARU (terpisah dari Gabung Konvoi).
 * Wajib mencari/memilih tujuan terlebih dahulu — tidak pernah meng-hardcode tujuan default.
 */
public class CreateConvoyBottomSheet extends BottomSheetDialogFragment {

    public interface CreateConvoyListener {
        void onRoomCreated(String roomCode, String destName, double destLat, double destLng, float sepMeters);
    }

    private CreateConvoyListener listener;
    private double currentLat = Constants.DEFAULT_LAT;
    private double currentLng = Constants.DEFAULT_LNG;
    private PlaceResult preselectedPlace = null;
    private PlaceResult selectedPlace = null;
    private final Handler autoHandler = new Handler(Looper.getMainLooper());
    private Runnable autoRunnable;

    public void setConfig(double currentLat, double currentLng, @Nullable PlaceResult preselectedPlace,
                          CreateConvoyListener listener) {
        this.currentLat = currentLat;
        this.currentLng = currentLng;
        this.preselectedPlace = preselectedPlace;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_create_convoy, container, false);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            dismiss();
            return view;
        }

        FirebaseRoomManager roomManager = new FirebaseRoomManager();
        RouteManager routeManager = new RouteManager();
        PreferencesManager prefs = new PreferencesManager(requireContext());

        view.findViewById(R.id.btnCloseCreateConvoy).setOnClickListener(v -> dismiss());

        EditText etQuery = view.findViewById(R.id.etCreateDestQuery);
        MaterialButton btnSearch = view.findViewById(R.id.btnSearchCreateDest);
        LinearLayout resultsBox = view.findViewById(R.id.layoutCreateDestResults);
        View cardSelected = view.findViewById(R.id.cardSelectedDest);
        TextView tvSelectedName = view.findViewById(R.id.tvSelectedDestName);
        TextView tvSelectedAddress = view.findViewById(R.id.tvSelectedDestAddress);
        MaterialButtonToggleGroup toggleVehicle = view.findViewById(R.id.toggleCreateVehicle);
        MaterialButtonToggleGroup toggleSep = view.findViewById(R.id.toggleCreateThreshold);
        MaterialButton btnSubmit = view.findViewById(R.id.btnSubmitCreateRoom);

        float savedSep = prefs.getSeparationThresholdMeters();
        if (savedSep <= 600f) toggleSep.check(R.id.btnCreateSep500);
        else if (savedSep >= 1500f) toggleSep.check(R.id.btnCreateSep2000);
        else toggleSep.check(R.id.btnCreateSep1000);

        Runnable applySelectedUi = () -> {
            if (selectedPlace != null) {
                cardSelected.setVisibility(View.VISIBLE);
                tvSelectedName.setText("✓ " + selectedPlace.getName() + " ("
                        + RoomCodeUtil.formatDistance(selectedPlace.getDistanceMeters()) + ")");
                tvSelectedAddress.setText(selectedPlace.getAddress());
                btnSubmit.setEnabled(true);
                btnSubmit.setText("Buat Room & Buka Lobi");
            } else {
                cardSelected.setVisibility(View.GONE);
                btnSubmit.setEnabled(false);
                btnSubmit.setText("Pilih Tujuan Terlebih Dahulu");
            }
        };

        if (preselectedPlace != null) {
            selectedPlace = preselectedPlace;
            etQuery.setText(preselectedPlace.getName());
        }
        applySelectedUi.run();

        final java.util.function.BiConsumer<List<PlaceResult>, String> showResults = (places, header) -> {
            if (!isAdded() || getContext() == null) return;
            resultsBox.removeAllViews();
            if (places == null || places.isEmpty()) {
                resultsBox.setVisibility(View.GONE);
                return;
            }
            resultsBox.setVisibility(View.VISIBLE);
            if (header != null && !header.isEmpty()) {
                TextView tvH = new TextView(requireContext());
                tvH.setText(header);
                tvH.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
                tvH.setTextSize(11f);
                tvH.setPadding(8, 4, 8, 8);
                resultsBox.addView(tvH);
            }
            int limit = Math.min(4, places.size());
            for (int i = 0; i < limit; i++) {
                PlaceResult p = places.get(i);
                MaterialCardView row = new MaterialCardView(requireContext());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = 10;
                row.setLayoutParams(lp);
                row.setRadius(24f);
                row.setCardElevation(0f);
                row.setCardBackgroundColor(ContextCompat.getColor(requireContext(), R.color.surface_subtle));
                row.setClickable(true);
                row.setFocusable(true);

                LinearLayout inner = new LinearLayout(requireContext());
                inner.setOrientation(LinearLayout.VERTICAL);
                inner.setPadding(28, 18, 28, 18);

                float dist = RoomCodeUtil.distanceMeters(currentLat, currentLng, p.getLat(), p.getLng());
                boolean isFav = prefs.isFavoritePlace(p);
                TextView tvName = new TextView(requireContext());
                tvName.setText((isFav ? "★ " : "") + p.getName() + " • " + RoomCodeUtil.formatDistance(dist));
                tvName.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary));
                tvName.setTextSize(14f);
                tvName.setTypeface(null, android.graphics.Typeface.BOLD);

                TextView tvAddr = new TextView(requireContext());
                tvAddr.setText(p.getAddress());
                tvAddr.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
                tvAddr.setTextSize(12f);
                tvAddr.setMaxLines(2);

                inner.addView(tvName);
                if (!p.getAddress().isEmpty()) inner.addView(tvAddr);
                row.addView(inner);
                row.setOnClickListener(v -> {
                    if (autoRunnable != null) {
                        autoHandler.removeCallbacks(autoRunnable);
                        autoRunnable = null;
                    }
                    selectedPlace = new PlaceResult(p.getName(), p.getAddress(), p.getCategory(),
                            p.getLat(), p.getLng(), dist, p.getOpeningHours(), p.getBrand(),
                            p.getPhone(), p.getFacilities());
                    prefs.addRecentPlace(selectedPlace);
                    resultsBox.setVisibility(View.GONE);
                    applySelectedUi.run();
                });
                resultsBox.addView(row);
            }
        };

        // Tampilkan Favorit & Riwayat Pencarian jika belum ada tujuan terpilih
        if (selectedPlace == null) {
            List<PlaceResult> quickList = new ArrayList<>(prefs.getFavoritePlaces());
            for (PlaceResult r : prefs.getRecentPlaces()) {
                boolean dup = false;
                for (PlaceResult f : quickList) {
                    if (f.getStableKey().equals(r.getStableKey())) { dup = true; break; }
                }
                if (!dup) quickList.add(r);
            }
            if (!quickList.isEmpty()) {
                showResults.accept(quickList, "Favorit & Terakhir Dicari");
            }
        }

        // Live Autocomplete Photon saat mengetik di Buat Konvoi
        etQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (autoRunnable != null) autoHandler.removeCallbacks(autoRunnable);
                String q = s != null ? s.toString().trim() : "";
                if (q.length() < 2) {
                    resultsBox.setVisibility(View.GONE);
                    return;
                }
                autoRunnable = () -> routeManager.autocompletePlaces(q, currentLat, currentLng,
                        new RouteManager.PlaceListCallback() {
                            @Override
                            public void onPlacesFound(List<PlaceResult> places) {
                                if (!isAdded() || !etQuery.getText().toString().trim().equals(q)) return;
                                showResults.accept(places, "Saran lokasi");
                            }
                            @Override public void onError(String message) {}
                        });
                autoHandler.postDelayed(autoRunnable, 350L);
            }
        });

        Runnable doSearch = () -> {
            if (autoRunnable != null) {
                autoHandler.removeCallbacks(autoRunnable);
                autoRunnable = null;
            }
            String q = etQuery.getText().toString().trim();
            if (q.isEmpty()) {
                Toast.makeText(getContext(), "Ketik nama kota atau tempat tujuan", Toast.LENGTH_SHORT).show();
                return;
            }
            btnSearch.setEnabled(false);
            routeManager.searchPlaces(q, currentLat, currentLng, new RouteManager.PlaceListCallback() {
                @Override
                public void onPlacesFound(List<PlaceResult> places) {
                    if (!isAdded() || getContext() == null) return;
                    btnSearch.setEnabled(true);
                    showResults.accept(places, "Hasil pencarian");
                }

                @Override
                public void onError(String message) {
                    if (!isAdded() || getContext() == null) return;
                    btnSearch.setEnabled(true);
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
            });
        };

        btnSearch.setOnClickListener(v -> doSearch.run());
        etQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                doSearch.run();
                return true;
            }
            return false;
        });

        btnSubmit.setOnClickListener(v -> {
            if (selectedPlace == null) return;
            btnSubmit.setEnabled(false);
            btnSubmit.setText("Membuat Room…");

            String vehicle = toggleVehicle.getCheckedButtonId() == R.id.btnCreateMobil ? "MOBIL" : "MOTOR";
            float sepMeters = toggleSep.getCheckedButtonId() == R.id.btnCreateSep500 ? 500f
                    : (toggleSep.getCheckedButtonId() == R.id.btnCreateSep2000 ? 2000f : 1000f);
            prefs.setSeparationThresholdMeters(sepMeters);

            String code = roomManager.generateRoomCode();
            RoomMeta meta = new RoomMeta(code, user.getUid(), selectedPlace.getName(),
                    selectedPlace.getLat(), selectedPlace.getLng(),
                    Constants.ROOM_WAITING, System.currentTimeMillis());
            meta.setSeparationThresholdMeters(sepMeters);

            String name = user.getDisplayName() != null ? user.getDisplayName() : "Rider";
            String photo = user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : "";
            Member host = new Member(user.getUid(), name, photo, vehicle,
                    currentLat, currentLng, 0f, 0f, Constants.STATUS_OK, System.currentTimeMillis());

            roomManager.createRoom(meta, host, new FirebaseRoomManager.RoomCallback() {
                @Override
                public void onSuccess(String roomCode) {
                    if (!isAdded()) return;
                    if (listener != null) {
                        listener.onRoomCreated(roomCode, selectedPlace.getName(),
                                selectedPlace.getLat(), selectedPlace.getLng(), sepMeters);
                    }
                    dismissAllowingStateLoss();
                }

                @Override
                public void onError(String message) {
                    if (!isAdded() || getContext() == null) return;
                    btnSubmit.setEnabled(true);
                    btnSubmit.setText("Buat Room & Buka Lobi");
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        autoHandler.removeCallbacksAndMessages(null);
        autoRunnable = null;
    }
}
