package com.koncodalan.controller;

import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.koncodalan.R;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.map.RouteManager;
import com.koncodalan.map.TurnByTurnTracker;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RouteStep;
import com.koncodalan.ui.PlaceListBottomSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import com.koncodalan.viewmodel.ConvoyViewModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.osmdroid.util.GeoPoint;

/**
 * Mengelola seluruh alur pencarian lokasi, autocomplete, quick POI, pratinjau tempat/rute,
 * navigasi solo, pelacakan turn-by-turn progresif, off-route rerouting, dan catch-up routing.
 */
public class SearchAndNavigationController {

    private final MainUiHost host;
    private final TurnByTurnTracker turnByTurnTracker = new TurnByTurnTracker();
    private Runnable pendingRouteRunnable;
    private Runnable pendingAutocompleteRunnable;
    private long lastOffRouteRecalcMs = 0L;
    private boolean routePreviewMotorSelected = true;

    public SearchAndNavigationController(MainUiHost host) {
        this.host = host;
    }

    public void wireViews() {
        ActivityMainBinding binding = host.getBinding();

        Runnable doSearch = () -> {
            String query = binding.etSearchDestination.getText().toString().trim();
            if (query.isEmpty()) return;
            hideSearchSuggestionsAndKeyboard();
            host.getViewModel().setSearchLoading(true);
            host.getRouteManager().searchPlaces(query,
                    host.getViewModel().getLastLat(), host.getViewModel().getLastLng(),
                    new RouteManager.PlaceListCallback() {
                        @Override
                        public void onPlacesFound(List<PlaceResult> places) {
                            host.getViewModel().setSearchLoading(false);
                            if (host.isUiDestroyed() || host.getViewModel().getActiveRoomCode() != null) return;
                            if (!places.isEmpty()) host.getPrefsManager().addRecentPlace(places.get(0));
                            presentPlacePreview(places, false);
                        }

                        @Override
                        public void onError(String message) {
                            host.getViewModel().setSearchLoading(false);
                            if (host.isUiDestroyed()) return;
                            host.showQuickNotice(message);
                        }
                    });
        };

        binding.btnSearch.setOnClickListener(v -> doSearch.run());
        binding.etSearchDestination.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                doSearch.run();
                return true;
            }
            return false;
        });
        binding.etSearchDestination.setOnFocusChangeListener((v, hasFocus) -> {
            // Screen 1/2: Highlight border primary saat fokus
            binding.layoutSearchBar.setStrokeColor(ContextCompat.getColor(host.getActivity(),
                    hasFocus ? R.color.primary : R.color.stroke_subtle));
            binding.layoutSearchBar.setStrokeWidth(hasFocus ? 4 : 2);
            if (hasFocus && binding.etSearchDestination.getText().toString().trim().isEmpty()) {
                showSavedAndRecentSuggestions();
            } else if (!hasFocus) {
                binding.cardSearchSuggestions.setVisibility(View.GONE);
            }
        });
        if (binding.btnClearSearch != null) {
            binding.btnClearSearch.setOnClickListener(v -> {
                binding.etSearchDestination.setText("");
                binding.etSearchDestination.requestFocus();
                showSavedAndRecentSuggestions();
            });
        }
        binding.etSearchDestination.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (pendingAutocompleteRunnable != null) {
                    host.getMainHandler().removeCallbacks(pendingAutocompleteRunnable);
                }
                String q = s != null ? s.toString().trim() : "";
                if (binding.btnClearSearch != null) {
                    binding.btnClearSearch.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                }
                if (q.isEmpty()) {
                    if (binding.etSearchDestination.hasFocus()) showSavedAndRecentSuggestions();
                    else binding.cardSearchSuggestions.setVisibility(View.GONE);
                    return;
                }
                if (q.length() < 2) {
                    binding.cardSearchSuggestions.setVisibility(View.GONE);
                    return;
                }
                pendingAutocompleteRunnable = () -> host.getRouteManager().autocompletePlaces(
                        q, host.getViewModel().getLastLat(), host.getViewModel().getLastLng(),
                        new RouteManager.PlaceListCallback() {
                            @Override
                            public void onPlacesFound(List<PlaceResult> places) {
                                if (host.isUiDestroyed()
                                        || host.getViewModel().getActiveRoomCode() != null
                                        || !binding.etSearchDestination.hasFocus()) return;
                                renderSearchSuggestionRows(places, host.getActivity().getString(R.string.search_suggestions_header), q);
                            }

                            @Override
                            public void onError(String message) {}
                        });
                host.getMainHandler().postDelayed(pendingAutocompleteRunnable, 350L);
            }
        });

        binding.chipQuickSpbu.setOnClickListener(v -> searchNearestSoloPoi("SPBU"));
        binding.chipQuickMasjid.setOnClickListener(v -> searchNearestSoloPoi("MASJID"));
        binding.chipQuickRest.setOnClickListener(v -> searchNearestSoloPoi("REST_AREA"));
        binding.chipQuickBengkel.setOnClickListener(v -> searchNearestSoloPoi("BENGKEL"));

        binding.btnClosePlacePreview.setOnClickListener(v -> cancelPlaceAndRoutePreview());
        binding.btnPlaceFavorite.setOnClickListener(v -> toggleCurrentPlaceFavorite());
        binding.btnPlaceShare.setOnClickListener(v -> shareCurrentPreviewPlace());
        binding.btnPlaceViewAll.setOnClickListener(v -> openPlaceListSheet());
        binding.btnPlaceShowRoute.setOnClickListener(v -> confirmShowRouteForPreviewPlace());


        binding.btnCloseRoutePreview.setOnClickListener(v -> cancelPlaceAndRoutePreview());
        binding.btnStartSoloNav.setOnClickListener(v -> startSoloNavigation());
        if (binding.cardRouteMotor != null) {
            binding.cardRouteMotor.setOnClickListener(v -> selectRouteVehicle(true));
        }
        if (binding.cardRouteMobil != null) {
            binding.cardRouteMobil.setOnClickListener(v -> selectRouteVehicle(false));
        }
        if (binding.fabSoloReplayVoice != null) {
            binding.fabSoloReplayVoice.setOnClickListener(v -> {
                String turn = host.getViewModel().getNextTurnInstruction().getValue();
                if (turn != null && !turn.isEmpty()) host.getTtsManager().speak(turn);
                else host.getTtsManager().replayLast();
            });
        }
        binding.btnRouteMakeConvoy.setOnClickListener(v -> {
            ConvoyViewModel vm = host.getViewModel();
            PlaceResult picked = vm.getPreviewPlace();
            if (picked == null && vm.hasDestination()) {
                float d = RoomCodeUtil.distanceMeters(vm.getLastLat(), vm.getLastLng(),
                        vm.getDestLat(), vm.getDestLng());
                picked = new PlaceResult(vm.getDestName(), "", "PLACE",
                        vm.getDestLat(), vm.getDestLng(), d);
            }
            final PlaceResult target = picked;
            host.requireAuthThen(() -> host.openCreateConvoySheet(target));
        });

        binding.btnStopSoloNav.setOnClickListener(v -> stopSoloNavigation());
    }

    public void onLocationUpdate(double lat, double lng, float speedKmh) {
        ConvoyViewModel vm = host.getViewModel();
        boolean activelyNavigating = (vm.getCurrentUiMode() == ConvoyViewModel.BottomUiMode.SOLO_NAV)
                || (vm.getActiveRoomCode() != null && Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus()));
        if (!activelyNavigating) return;

        // 1. Progresif Turn-by-Turn tracker (update jarak manuver & TTS 200m / 50m)
        if (turnByTurnTracker.hasActiveSteps()) {
            turnByTurnTracker.onLocationUpdate(lat, lng, new TurnByTurnTracker.Listener() {
                @Override
                public void onBannerUpdated(String bannerText) {
                    vm.setNextTurnInstruction(bannerText);
                }

                @Override
                public void onTurnDetailUpdated(String distanceText, String instructionText, String afterStepText) {
                    vm.setNextTurnDetail(distanceText, afterStepText);
                    vm.setNextTurnInstruction(instructionText);
                }

                @Override
                public void onVoicePrompt(String spokenPrompt) {
                    host.getTtsManager().speak(spokenPrompt);
                }

                @Override
                public void onDestinationArrived() {
                    host.showQuickNotice("Kamu telah tiba di tujuan!", 3000L);
                }
            });
        }

        // 2. Deteksi keluar jalur -> hitung ulang rute otomatis
        if (!vm.getLastDrawnRoutePoints().isEmpty() && speedKmh > 5f) {
            long now = System.currentTimeMillis();
            if (now - lastOffRouteRecalcMs >= Constants.OFF_ROUTE_COOLDOWN_MS
                    && host.getRouteManager().isOffRoute(lat, lng, vm.getLastDrawnRoutePoints(),
                    Constants.OFF_ROUTE_THRESHOLD_METERS)) {
                lastOffRouteRecalcMs = now;
                host.showQuickNotice("Keluar jalur — menghitung ulang rute…");
                drawCurrentRouteDebounced(vm.getLatestApprovedTransits());
            }
        }
    }

    private int poiRequest;

    public void searchNearestSoloPoi(String category) {
        hideSearchSuggestionsAndKeyboard();
        int request = ++poiRequest;
        updateQuickPoiChipVisuals(category);
        host.getViewModel().setSearchLoading(true);
        final boolean[] firstDelivery = {true};
        host.getRouteManager().findNearestPois(category,
                host.getViewModel().getLastLat(), host.getViewModel().getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        if (request != poiRequest) return;
                        host.getViewModel().setSearchLoading(false);
                        if (host.isUiDestroyed() || host.getViewModel().getActiveRoomCode() != null) return;
                        if (firstDelivery[0]
                                || host.getViewModel().getCurrentUiMode() == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW) {
                            firstDelivery[0] = false;
                            presentPlacePreview(places, true);
                        }
                    }

                    @Override
                    public void onError(String message) {
                        if (request != poiRequest) return;
                        host.getViewModel().setSearchLoading(false);
                        if (host.isUiDestroyed()) return;
                        host.showQuickNotice(message);
                    }
                });
    }

    public void handleMapLongPressDropPin(double lat, double lng) {
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getActiveRoomCode() != null
                || vm.getCurrentUiMode() == ConvoyViewModel.BottomUiMode.SOLO_NAV) {
            return;
        }
        hideSearchSuggestionsAndKeyboard();
        vm.setSearchLoading(true);
        host.getRouteManager().reverseGeocode(lat, lng, vm.getLastLat(), vm.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        vm.setSearchLoading(false);
                        if (host.isUiDestroyed() || vm.getActiveRoomCode() != null) return;
                        presentPlacePreview(places, false);
                    }

                    @Override
                    public void onError(String message) {
                        vm.setSearchLoading(false);
                    }
                });
    }

    public void presentPlacePreview(List<PlaceResult> places, boolean spreadOnMap) {
        if (places == null || places.isEmpty() || host.getViewModel().getActiveRoomCode() != null) return;
        host.getMapHelper().clearActiveRoute();
        host.getMapHelper().clearPreviewPin();
        host.getViewModel().showPlacePreview(places);
        bindSelectedPreviewPlace(spreadOnMap);
        if (spreadOnMap && places.size() > 1) {
            host.getMapHelper().fitUserAndPois(
                    host.getViewModel().getLastLat(), host.getViewModel().getLastLng(), places);
            host.showQuickNotice("Menampilkan " + places.size()
                    + " lokasi di sekitarmu. Ketuk pin mana saja di peta untuk memilih.");
        }
    }

    private void bindSelectedPreviewPlace(boolean fitAlreadyHandled) {
        ConvoyViewModel vm = host.getViewModel();
        ActivityMainBinding binding = host.getBinding();
        PlaceResult p = vm.getPreviewPlace();
        if (p == null) return;
        List<PlaceResult> all = vm.getPreviewAlternatives();
        boolean isNearest = (all.size() > 1 && all.get(0) == p);

        String catLabel = "PLACE".equals(p.getCategory()) ? "Lokasi"
                : RouteManager.categoryDisplayLabel(p.getCategory());
        String distText = RoomCodeUtil.formatDistance(p.getDistanceMeters());
        int estMin = Math.max(1, Math.round((p.getDistanceMeters() / 1000f) / 30f * 60f));
        String nearestPrefix = (isNearest && all.size() > 1) ? "★ Terdekat • " : "";

        binding.tvPlacePreviewName.setText(p.getName());
        if (binding.tvPlacePreviewCatBadge != null) {
            binding.tvPlacePreviewMeta.setText((isNearest ? "Terdekat • " : "") + distText + " (±" + estMin + " mnt)");
            binding.tvPlacePreviewCatBadge.setText(catLabel);
            binding.tvPlacePreviewCatBadge.setVisibility("PLACE".equals(p.getCategory()) ? View.GONE : View.VISIBLE);
        } else {
            binding.tvPlacePreviewMeta.setText(nearestPrefix + catLabel + " • " + distText + " (±" + estMin + " mnt)");
        }
        binding.tvPlacePreviewAddress.setText(p.getAddress());

        List<String> detailParts = new ArrayList<>();
        if (!p.getDescription().isEmpty()) detailParts.add(p.getDescription());
        if (!p.getPhone().isEmpty()) detailParts.add("Telepon: " + p.getPhone());
        if (!p.getOpeningHours().isEmpty()) detailParts.add("Jam buka: " + p.getOpeningHours());
        if (!p.getBrand().isEmpty() && !p.getName().toLowerCase(Locale.ROOT).contains(p.getBrand().toLowerCase(Locale.ROOT))) {
            detailParts.add("Merek: " + p.getBrand());
        }
        if (!p.getFacilities().isEmpty()) {
            detailParts.add("Fasilitas: " + String.join(", ", p.getFacilities()));
        }
        if (!detailParts.isEmpty()) {
            binding.tvPlacePreviewDetails.setVisibility(View.VISIBLE);
            binding.tvPlacePreviewDetails.setText(String.join("\n", detailParts));
        } else {
            binding.tvPlacePreviewDetails.setVisibility(View.VISIBLE);
            binding.tvPlacePreviewDetails.setText("Belum ada keterangan tambahan dari OpenStreetMap.");
        }

        boolean isFav = host.getPrefsManager().isFavoritePlace(p);
        binding.btnPlaceFavorite.setIconTint(ContextCompat.getColorStateList(host.getActivity(),
                isFav ? R.color.accent : R.color.text_secondary));

        if (all.size() > 1) {
            binding.btnPlaceViewAll.setVisibility(View.VISIBLE);
            binding.btnPlaceViewAll.setText("Lihat Semua (" + all.size() + ")");
        } else {
            binding.btnPlaceViewAll.setVisibility(View.GONE);
        }

        if (all.size() > 1) {
            host.getMapHelper().clearPreviewPin();
            host.getMapHelper().showPoiSearchMarkers(all, p, (clicked, idx) -> {
                vm.selectPreviewAlternative(idx);
                bindSelectedPreviewPlace(false);
            });
            if (!fitAlreadyHandled) {
                host.getMapHelper().centerTo(p.getLat(), p.getLng());
            }
        } else {
            host.getMapHelper().clearPoiSearchMarkers();
            host.getMapHelper().showPreviewPin(p.getName(), distText + " dari lokasimu", p.getLat(), p.getLng());
            host.getMapHelper().centerToWithZoom(p.getLat(), p.getLng(), 16.5);
        }

        binding.layoutPlaceAlternatives.removeAllViews();
        if (all.size() > 1) {
            binding.scrollPlaceAlternatives.setVisibility(View.VISIBLE);
            for (int i = 0; i < all.size(); i++) {
                PlaceResult alt = all.get(i);
                final int idx = i;
                MaterialButton chip = new MaterialButton(host.getActivity(), null,
                        com.google.android.material.R.attr.materialButtonOutlinedStyle);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(12);
                chip.setLayoutParams(lp);
                chip.setAllCaps(false);
                chip.setTextSize(12f);
                String prefix = (i == 0) ? "★ " : ((i + 1) + ". ");
                String shortLabel = prefix + alt.getName();
                if (shortLabel.length() > 19) shortLabel = shortLabel.substring(0, 19) + "…";
                chip.setText(shortLabel + " (" + RoomCodeUtil.formatDistance(alt.getDistanceMeters()) + ")");
                boolean selected = alt == p;
                chip.setBackgroundTintList(ContextCompat.getColorStateList(host.getActivity(),
                        selected ? R.color.primary_container : R.color.surface_subtle));
                chip.setTextColor(ContextCompat.getColor(host.getActivity(),
                        selected ? R.color.on_primary_container : R.color.text_primary));
                chip.setOnClickListener(v -> {
                    vm.selectPreviewAlternative(idx);
                    bindSelectedPreviewPlace(false);
                });
                binding.layoutPlaceAlternatives.addView(chip);
            }
        } else {
            binding.scrollPlaceAlternatives.setVisibility(View.GONE);
        }
    }

    private void confirmShowRouteForPreviewPlace() {
        ConvoyViewModel vm = host.getViewModel();
        ActivityMainBinding binding = host.getBinding();
        PlaceResult p = vm.getPreviewPlace();
        if (p == null) return;
        vm.setDestination(p.getName(), p.getLat(), p.getLng());
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(new GeoPoint(vm.getLastLat(), vm.getLastLng()));
        waypoints.add(new GeoPoint(p.getLat(), p.getLng()));

        vm.setSearchLoading(true);
        host.getMapHelper().clearPoiSearchMarkers();
        host.getMapHelper().setDestinationMarker(p.getName(), p.getLat(), p.getLng());
        host.getRouteManager().fetchRoute(waypoints, new RouteManager.RouteCallback() {
            @Override
            public void onRouteStepsReady(List<RouteStep> steps) {
                turnByTurnTracker.setSteps(steps);
            }

            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                vm.setSearchLoading(false);
                if (host.isUiDestroyed() || vm.getActiveRoomCode() != null) return;
                vm.setLastRouteMetrics(distanceKm, durationMin, routePoints);
                applyInitialNextTurn(vm, nextTurn);
                host.getMapHelper().drawRoute(routePoints);
                host.updateTelemetryPill();

                long etaMin = Math.max(1L, Math.round(durationMin));
                long motorEta = Math.max(1L, Math.round(durationMin * 0.85));
                boolean useMotor = routePreviewMotorSelected && binding.cardRouteMotor != null;
                long activeEta = useMotor ? motorEta : etaMin;
                binding.tvRoutePreviewEta.setText(String.format(Locale.getDefault(),
                        "%d mnt (%.1f km)", activeEta, distanceKm));
                binding.tvRoutePreviewDest.setText(p.getName());
                binding.tvRoutePreviewVehicleSplit.setText(String.format(Locale.getDefault(),
                        "Estimasi: Motor ±%d mnt  •  Mobil ±%d mnt", motorEta, etaMin));
                if (binding.tvRouteMotorEta != null) {
                    binding.tvRouteMotorEta.setText(motorEta + " mnt");
                }
                if (binding.tvRouteMobilEta != null) {
                    binding.tvRouteMobilEta.setText(etaMin + " mnt");
                }
                selectRouteVehicle(routePreviewMotorSelected);
                vm.setUiMode(ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW);
            }

            @Override
            public void onError(String message) {
                vm.setSearchLoading(false);
                if (host.isUiDestroyed()) return;
                host.showQuickNotice(message);
            }
        });
    }

    private void selectRouteVehicle(boolean motor) {
        routePreviewMotorSelected = motor;
        ActivityMainBinding binding = host.getBinding();
        Context ctx = host.getActivity();
        if (binding.cardRouteMotor != null && binding.cardRouteMobil != null) {
            binding.cardRouteMotor.setBackgroundResource(
                    motor ? R.drawable.bg_route_eta_selected : R.drawable.bg_route_eta_unselected);
            binding.cardRouteMobil.setBackgroundResource(
                    motor ? R.drawable.bg_route_eta_unselected : R.drawable.bg_route_eta_selected);
        }
        if (binding.tvRouteMotorEta != null && binding.tvRouteMobilEta != null) {
            binding.tvRouteMotorEta.setTextColor(ContextCompat.getColor(ctx,
                    motor ? R.color.primary : R.color.text_primary));
            binding.tvRouteMobilEta.setTextColor(ContextCompat.getColor(ctx,
                    motor ? R.color.text_primary : R.color.primary));
        }
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getLastRouteDurationMin() > 0) {
            boolean useMotor = motor && binding.cardRouteMotor != null;
            long activeEta = Math.max(1L, Math.round(
                    useMotor ? vm.getLastRouteDurationMin() * 0.85 : vm.getLastRouteDurationMin()));
            binding.tvRoutePreviewEta.setText(String.format(Locale.getDefault(),
                    "%d mnt (%.1f km)", activeEta, vm.getLastRouteDistanceKm()));
        }
    }

    public void startSoloNavigation() {
        ConvoyViewModel vm = host.getViewModel();
        ActivityMainBinding binding = host.getBinding();
        double rawDur = vm.getLastRouteDurationMin();
        boolean useMotor = routePreviewMotorSelected && binding.cardRouteMotor != null;
        long etaMin = Math.max(1L, Math.round(useMotor ? rawDur * 0.85 : rawDur));
        java.text.SimpleDateFormat hhmm = new java.text.SimpleDateFormat("HH.mm", Locale.getDefault());
        String arrivalClock = hhmm.format(new java.util.Date(System.currentTimeMillis() + etaMin * 60_000L));

        binding.tvSoloNavEta.setText(String.format(Locale.getDefault(),
                "%d mnt • %.1f km", etaMin, vm.getLastRouteDistanceKm()));
        binding.tvSoloNavDest.setText("Tiba " + arrivalClock + " • "
                + (vm.hasDestination() ? vm.getDestName() : "tujuan"));
        vm.setUiMode(ConvoyViewModel.BottomUiMode.SOLO_NAV);
        host.getMapHelper().centerToWithZoom(vm.getLastLat(), vm.getLastLng(), 17.0);

        if (host.getPrefsManager().isAutoOfflineMapCacheEnabled() && !vm.getLastDrawnRoutePoints().isEmpty()) {
            host.getMapHelper().precacheRouteCorridor(vm.getLastDrawnRoutePoints(), null);
        }

        String turn = vm.getNextTurnInstruction().getValue();
        if (turn != null && !turn.isEmpty()) {
            host.getTtsManager().speak("Navigasi dimulai. " + turn);
        }
    }

    public void stopSoloNavigation() {
        cancelPlaceAndRoutePreview();
        host.showQuickNotice("Navigasi solo selesai");
    }

    public void cancelPlaceAndRoutePreview() {
        hideSearchSuggestionsAndKeyboard();
        updateQuickPoiChipVisuals(null);
        turnByTurnTracker.reset();
        host.getMapHelper().clearPreviewPin();
        host.getMapHelper().clearPoiSearchMarkers();
        host.getMapHelper().clearActiveRoute();
        host.getViewModel().clearPlaceAndRoutePreview();
        host.updateTelemetryPill();
    }

    public void drawCurrentRouteDebounced(@Nullable List<GeoPoint> transitStops) {
        if (!host.getViewModel().hasDestination()) return;
        if (pendingRouteRunnable != null) host.getMainHandler().removeCallbacks(pendingRouteRunnable);
        final List<GeoPoint> copy = transitStops != null ? new ArrayList<>(transitStops) : null;
        pendingRouteRunnable = () -> drawCurrentRoute(copy);
        host.getMainHandler().postDelayed(pendingRouteRunnable, Constants.ROUTE_RECALC_DEBOUNCE_MS);
    }

    public void drawCurrentRoute(@Nullable List<GeoPoint> transitStops) {
        ConvoyViewModel vm = host.getViewModel();
        if (!vm.hasDestination()) return;
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(new GeoPoint(vm.getLastLat(), vm.getLastLng()));
        if (transitStops != null) waypoints.addAll(transitStops);
        waypoints.add(new GeoPoint(vm.getDestLat(), vm.getDestLng()));

        host.getMapHelper().setDestinationMarker(vm.getDestName(), vm.getDestLat(), vm.getDestLng());
        host.getRouteManager().fetchRoute(waypoints, new RouteManager.RouteCallback() {
            @Override
            public void onRouteStepsReady(List<RouteStep> steps) {
                turnByTurnTracker.setSteps(steps);
            }

            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                if (host.isUiDestroyed()) return;
                vm.setLastRouteMetrics(distanceKm, durationMin, routePoints);
                applyInitialNextTurn(vm, nextTurn);
                host.updateTelemetryPill();
                if (transitStops != null && !transitStops.isEmpty()) {
                    List<List<GeoPoint>> legs = RouteManager.splitRouteAtStop(routePoints, transitStops.get(0));
                    host.getMapHelper().drawRouteWithPriorityLeg(legs.get(0), legs.get(1));
                } else {
                    host.getMapHelper().drawRoute(routePoints);
                }
                if (host.getPrefsManager().isAutoOfflineMapCacheEnabled()) {
                    host.getMapHelper().precacheRouteCorridor(routePoints, null);
                }
                if (vm.isSimulationMode() && host.getDemoEngine().isRunning()) {
                    host.getDemoEngine().updateRoutePoints(routePoints, vm.getLastLat(), vm.getLastLng());
                }
            }

            @Override
            public void onError(String message) {
                if (host.isUiDestroyed()) return;
                host.showQuickNotice(message);
            }
        });
    }

    public void startCatchUpRouteTo(Member target) {
        ConvoyViewModel vm = host.getViewModel();
        List<GeoPoint> pts = new ArrayList<>();
        pts.add(new GeoPoint(vm.getLastLat(), vm.getLastLng()));
        pts.add(new GeoPoint(target.getLat(), target.getLng()));
        host.showQuickNotice("Menghitung rute susul ke " + target.getName() + "…");
        host.getRouteManager().fetchRoute(pts, new RouteManager.RouteCallback() {
            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                if (host.isUiDestroyed()) return;
                host.getMapHelper().drawCatchUpRoute(routePoints);
                host.getMapHelper().centerTo(target.getLat(), target.getLng());
                String info = String.format(Locale.getDefault(),
                        "Rute ke %s: %.1f km (sekitar %d menit)",
                        target.getName(), distanceKm, Math.max(1, Math.round(durationMin)));
                host.showQuickNotice(info, 2600L);
                host.getTtsManager().speak(info);
            }

            @Override
            public void onError(String message) {
                if (host.isUiDestroyed()) return;
                host.showQuickNotice("Gagal menghitung rute susul.");
            }
        });
    }

    public void resetTurnTracker() {
        turnByTurnTracker.reset();
    }

    private void applyInitialNextTurn(ConvoyViewModel vm, @Nullable String nextTurn) {
        if (nextTurn == null || nextTurn.trim().isEmpty()) {
            vm.setNextTurnDetail("", "");
            vm.setNextTurnInstruction("");
            return;
        }
        int sep = nextTurn.lastIndexOf(" • ");
        if (sep > 0 && sep + 3 < nextTurn.length()) {
            vm.setNextTurnDetail(nextTurn.substring(sep + 3).trim(), "");
            vm.setNextTurnInstruction(nextTurn.substring(0, sep).trim());
        } else {
            vm.setNextTurnDetail("", "");
            vm.setNextTurnInstruction(nextTurn.trim());
        }
    }

    private void updateQuickPoiChipVisuals(@Nullable String activeCategory) {
        ActivityMainBinding binding = host.getBinding();
        styleQuickPoiChip(binding.chipQuickSpbu, "SPBU".equals(activeCategory), R.color.accent);
        styleQuickPoiChip(binding.chipQuickMasjid, "MASJID".equals(activeCategory), R.color.status_ok);
        styleQuickPoiChip(binding.chipQuickRest, "REST_AREA".equals(activeCategory), R.color.primary);
        styleQuickPoiChip(binding.chipQuickBengkel, "BENGKEL".equals(activeCategory), R.color.status_sweeper);
    }

    private void styleQuickPoiChip(View chipView, boolean active, int defaultIconColorRes) {
        if (chipView == null) return;
        Context ctx = host.getActivity();
        if (chipView instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) chipView;
            card.setCardBackgroundColor(ContextCompat.getColor(ctx,
                    active ? R.color.primary_container : R.color.surface_card));
            card.setStrokeColor(ContextCompat.getColor(ctx,
                    active ? R.color.primary : R.color.stroke_subtle));
            card.setStrokeWidth(active ? 4 : 2);
        } else if (chipView instanceof MaterialButton) {
            MaterialButton chip = (MaterialButton) chipView;
            if (active) {
                chip.setBackgroundTintList(ContextCompat.getColorStateList(ctx, R.color.primary));
                chip.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_btn));
                chip.setIconTint(ContextCompat.getColorStateList(ctx, R.color.on_primary_btn));
                chip.setStrokeColor(ContextCompat.getColorStateList(ctx, R.color.primary));
            } else {
                chip.setBackgroundTintList(ContextCompat.getColorStateList(ctx, R.color.surface_card));
                chip.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
                chip.setIconTint(ContextCompat.getColorStateList(ctx, defaultIconColorRes));
                chip.setStrokeColor(ContextCompat.getColorStateList(ctx, R.color.stroke_subtle));
            }
        }
    }

    private void showSavedAndRecentSuggestions() {
        List<PlaceResult> combined = new ArrayList<>();
        List<PlaceResult> favs = host.getPrefsManager().getFavoritePlaces();
        List<PlaceResult> recents = host.getPrefsManager().getRecentPlaces();
        combined.addAll(favs);
        for (PlaceResult r : recents) {
            boolean exists = false;
            for (PlaceResult f : favs) {
                if (f.getStableKey().equals(r.getStableKey())) {
                    exists = true;
                    break;
                }
            }
            if (!exists) combined.add(r);
        }
        if (combined.isEmpty()) {
            host.getBinding().cardSearchSuggestions.setVisibility(View.GONE);
            return;
        }
        renderSearchSuggestionRows(combined.subList(0, Math.min(5, combined.size())),
                host.getActivity().getString(R.string.search_favorites_recent), null);
    }

    private void renderSearchSuggestionRows(List<PlaceResult> places, String headerLabel, @Nullable String activeQuery) {
        ActivityMainBinding binding = host.getBinding();
        Context ctx = host.getActivity();
        binding.layoutSearchSuggestions.removeAllViews();
        if ((places == null || places.isEmpty()) && (activeQuery == null || activeQuery.isEmpty())) {
            binding.cardSearchSuggestions.setVisibility(View.GONE);
            return;
        }
        binding.cardSearchSuggestions.setVisibility(View.VISIBLE);

        // Screen 2: Baris pencarian kategori cepat di atas jika cocok (SPBU/Masjid/Restoran/Bengkel)
        String matchedCategory = detectCategoryFromQuery(activeQuery);
        if (matchedCategory != null) {
            addRichSuggestionRow(binding.layoutSearchSuggestions,
                    RouteManager.categoryDisplayLabel(matchedCategory) + " terdekat",
                    "Cari kategori di sekitar posisimu", "", true,
                    v -> {
                        hideSearchSuggestionsAndKeyboard();
                        searchNearestSoloPoi(matchedCategory);
                    });
        }

        if (places != null && !places.isEmpty()) {
            TextView header = new TextView(ctx);
            header.setText(headerLabel);
            header.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            header.setTextSize(11f);
            header.setPadding(32, 10, 32, 6);
            binding.layoutSearchSuggestions.addView(header);

            for (PlaceResult p : places) {
                boolean isFav = host.getPrefsManager().isFavoritePlace(p);
                float dist = RoomCodeUtil.distanceMeters(
                        host.getViewModel().getLastLat(), host.getViewModel().getLastLng(),
                        p.getLat(), p.getLng());
                addRichSuggestionRow(binding.layoutSearchSuggestions,
                        (isFav ? "★ " : "") + p.getName(),
                        p.getAddress(),
                        RoomCodeUtil.formatDistance(dist),
                        false,
                        v -> {
                            hideSearchSuggestionsAndKeyboard();
                            host.getPrefsManager().addRecentPlace(p);
                            List<PlaceResult> single = new ArrayList<>();
                            single.add(new PlaceResult(p.getName(), p.getAddress(), p.getCategory(),
                                    p.getLat(), p.getLng(), dist, p.getOpeningHours(), p.getBrand(),
                                    p.getPhone(), p.getFacilities()));
                            presentPlacePreview(single, false);
                        });
            }
        }

        // Screen 2: Opsi footer "Pilih lokasi di peta"
        addRichSuggestionRow(binding.layoutSearchSuggestions,
                "Pilih lokasi di peta",
                "Tahan lama pada peta untuk menjatuhkan pin", "", true,
                v -> {
                    hideSearchSuggestionsAndKeyboard();
                    host.showQuickNotice("Tahan lama pada titik mana saja di peta untuk menjatuhkan pin.", 2600L);
                });
    }

    @Nullable
    private String detectCategoryFromQuery(@Nullable String q) {
        if (q == null) return null;
        String lower = q.toLowerCase(Locale.ROOT);
        if (lower.contains("spbu") || lower.contains("bensin") || lower.contains("pertamina")) return "SPBU";
        if (lower.contains("masjid") || lower.contains("mushola")) return "MASJID";
        if (lower.contains("rest") || lower.contains("makan") || lower.contains("kopi")) return "REST_AREA";
        if (lower.contains("bengkel") || lower.contains("tambal")) return "BENGKEL";
        return null;
    }

    private void addRichSuggestionRow(LinearLayout container, String title, String subtitle,
                                      String distLabel, boolean primaryTint, View.OnClickListener click) {
        Context ctx = host.getActivity();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(28, 16, 28, 16);
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue outVal = new TypedValue();
        ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outVal, true);
        row.setBackgroundResource(outVal.resourceId);

        TextView badge = new TextView(ctx);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(72, 72);
        badgeLp.setMarginEnd(22);
        badge.setLayoutParams(badgeLp);
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setBackgroundResource(primaryTint ? R.drawable.bg_circle_primary : R.drawable.bg_seg_container);
        badge.setText(primaryTint ? "★" : "•");
        badge.setTextColor(ContextCompat.getColor(ctx, primaryTint ? R.color.primary : R.color.text_secondary));
        badge.setTextSize(14f);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvName = new TextView(ctx);
        tvName.setText(title);
        tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        tvName.setTextSize(13.5f);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        tvName.setMaxLines(1);
        textCol.addView(tvName);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvAddr = new TextView(ctx);
            tvAddr.setText(subtitle);
            tvAddr.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            tvAddr.setTextSize(11.5f);
            tvAddr.setMaxLines(1);
            textCol.addView(tvAddr);
        }

        row.addView(badge);
        row.addView(textCol);

        if (distLabel != null && !distLabel.isEmpty()) {
            TextView tvDist = new TextView(ctx);
            tvDist.setText(distLabel);
            tvDist.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            tvDist.setTextSize(12f);
            tvDist.setTypeface(null, android.graphics.Typeface.BOLD);
            tvDist.setPadding(16, 0, 0, 0);
            row.addView(tvDist);
        }

        row.setOnClickListener(click);
        container.addView(row);
    }

    private void hideSearchSuggestionsAndKeyboard() {
        if (pendingAutocompleteRunnable != null) {
            host.getMainHandler().removeCallbacks(pendingAutocompleteRunnable);
            pendingAutocompleteRunnable = null;
        }
        ActivityMainBinding binding = host.getBinding();
        binding.cardSearchSuggestions.setVisibility(View.GONE);
        binding.etSearchDestination.clearFocus();
        InputMethodManager imm = (InputMethodManager) host.getActivity().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etSearchDestination.getWindowToken(), 0);
        }
    }

    private void toggleCurrentPlaceFavorite() {
        PlaceResult p = host.getViewModel().getPreviewPlace();
        if (p == null) return;
        boolean saved = host.getPrefsManager().toggleFavoritePlace(p);
        host.getBinding().btnPlaceFavorite.setIconTint(ContextCompat.getColorStateList(host.getActivity(),
                saved ? R.color.accent : R.color.text_secondary));
        host.showQuickNotice(saved ? "Disimpan ke Lokasi Favorit" : "Dihapus dari Favorit");
    }

    private void shareCurrentPreviewPlace() {
        PlaceResult p = host.getViewModel().getPreviewPlace();
        if (p == null) return;
        String link = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", p.getLat(), p.getLng());
        String shareText = p.getName() + "\n" + p.getAddress() + "\nLokasi: " + link;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, shareText);
        host.getActivity().startActivity(Intent.createChooser(intent, "Bagikan Lokasi"));
    }

    private void openPlaceListSheet() {
        List<PlaceResult> all = host.getViewModel().getPreviewAlternatives();
        if (all.isEmpty()) return;
        String cat = all.get(0).getCategory();
        String title = "PLACE".equals(cat) ? "Hasil Pencarian Lokasi"
                : ("Daftar " + RouteManager.categoryDisplayLabel(cat) + " Terdekat");
        PlaceListBottomSheet sheet = new PlaceListBottomSheet();
        sheet.setConfig(title, all, (place, index) -> {
            host.getViewModel().selectPreviewAlternative(index);
            bindSelectedPreviewPlace(false);
        });
        sheet.show(host.getActivity().getSupportFragmentManager(), "PlaceListSheet");
    }

    public void onDestroy() {
        if (pendingRouteRunnable != null) host.getMainHandler().removeCallbacks(pendingRouteRunnable);
        if (pendingAutocompleteRunnable != null) host.getMainHandler().removeCallbacks(pendingAutocompleteRunnable);
    }
}
