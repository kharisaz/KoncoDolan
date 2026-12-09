package com.koncodalan;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.JsonObject;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.data.remote.RetrofitClient;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.demo.DemoControlSheet;
import com.koncodalan.demo.OfflineDemoEngine;
import com.koncodalan.map.OsmMapHelper;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.AiResponse;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.CompassHelper;
import com.koncodalan.sensor.ConvoyForegroundService;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.sensor.LightSensorHelper;
import com.koncodalan.ui.AiCopilotBottomSheet;
import com.koncodalan.ui.AuthBottomSheet;
import com.koncodalan.ui.ConvoyBriefingBottomSheet;
import com.koncodalan.ui.ConvoyMenuBottomSheet;
import com.koncodalan.ui.CreateConvoyBottomSheet;
import com.koncodalan.ui.HazardReportBottomSheet;
import com.koncodalan.ui.HistoryActivity;
import com.koncodalan.ui.JoinConvoyBottomSheet;
import com.koncodalan.ui.OnboardingBottomSheet;
import com.koncodalan.ui.PlaceListBottomSheet;
import com.koncodalan.ui.ProfileBottomSheet;
import com.koncodalan.ui.QuickMessageBottomSheet;
import com.koncodalan.ui.RiderRosterSheet;
import com.koncodalan.ui.SensorDashboardSheet;
import com.koncodalan.ui.SettingsBottomSheet;
import com.koncodalan.ui.TransitBottomSheet;
import com.koncodalan.ui.TransitPickerBottomSheet;
import com.koncodalan.ui.TripDebriefBottomSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import com.koncodalan.util.TripDebriefCalculator;
import com.koncodalan.viewmodel.ConvoyViewModel;
import com.koncodalan.voice.LocalVoiceRouter;
import com.koncodalan.voice.TtsManager;
import com.koncodalan.voice.VoicePttHelper;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.osmdroid.util.GeoPoint;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_LOCATION = 101;
    private static final int REQ_NOTIF = 102;
    private static final int REQ_BG_LOCATION = 103;
    private static final int REQ_AUDIO = 104;

    private ActivityMainBinding binding;
    private ConvoyViewModel viewModel;
    private PreferencesManager prefsManager;

    private OsmMapHelper mapHelper;
    private RouteManager routeManager;
    private FirebaseRoomManager roomManager;
    private OfflineDemoEngine demoEngine;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;

    private LightSensorHelper lightSensorHelper;
    private CompassHelper compassHelper;
    private VoicePttHelper voicePttHelper;
    private TtsManager ttsManager;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingRouteRunnable;
    private Runnable pendingAutocompleteRunnable;
    private Runnable hideTopToastRunnable;
    private long lastOffRouteRecalcMs = 0L;
    private boolean hasCenteredToUser = false;
    private long pttDownTimeMs = 0L;

    private AlertDialog activeSosDialog;
    private TextView tvSosDialogTitle;
    private TextView tvSosDialogNumber;
    private TextView tvSosDialogSubtitle;
    private boolean lastObservedSosSent = false;
    private boolean hostOfflineBannerActive = false;
    private final List<TransitPoint> activeApprovedTransitPoints = new ArrayList<>();
    private final Set<String> locallyArrivedTransitIds = new HashSet<>();

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyResponsiveWindowInsets();

        viewModel = new ViewModelProvider(this).get(ConvoyViewModel.class);
        prefsManager = new PreferencesManager(this);
        viewModel.setLastLocation(prefsManager.getLastLat(), prefsManager.getLastLng());

        mapHelper = new OsmMapHelper(this, binding.mapView);
        mapHelper.centerTo(viewModel.getLastLat(), viewModel.getLastLng());
        mapHelper.setMemberClickListener(member -> openRiderRosterSheet());
        mapHelper.setMapLongPressListener(this::handleMapLongPressDropPin);

        routeManager = new RouteManager();
        roomManager = new FirebaseRoomManager();
        demoEngine = new OfflineDemoEngine(this);
        ttsManager = new TtsManager(this);

        setupLocationClient();
        setupSensors();
        setupVoicePtt();
        setupButtons();
        setupObservers();
        setupBackNavigation();
        applySavedMapThemeMode();

        if (!prefsManager.isOnboardingDone()) {
            showOnboarding();
        } else {
            requestLocationPermission();
        }

        handleDeepLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDeepLink(intent);
    }

    private void applyResponsiveWindowInsets() {
        final int padH = Math.round(12 * getResources().getDisplayMetrics().density);
        final int basePad = Math.round(12 * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets sys = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            boolean isLandscape = getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            if (isLandscape) {
                binding.overlayTop.setPadding(
                        sys.left + padH, sys.top + basePad,
                        sys.right + padH, sys.bottom + basePad);
            } else {
                binding.overlayTop.setPadding(padH, sys.top + basePad, padH, 0);
                binding.overlayBottom.setPadding(padH, 0, padH, sys.bottom + basePad);
            }
            return windowInsets;
        });
    }

    private void showOnboarding() {
        OnboardingBottomSheet sheet = new OnboardingBottomSheet();
        sheet.setListener(() -> {
            prefsManager.setOnboardingDone(true);
            requestLocationPermission();
        });
        sheet.show(getSupportFragmentManager(), "OnboardingSheet");
    }

    // ==================== STATE OBSERVERS (5 MODE BERSIH) ====================

    private void setupObservers() {
        viewModel.getUiMode().observe(this, this::renderUiMode);
        viewModel.getConnectionOnline().observe(this, online -> renderStatusBanner());
        viewModel.getSearchLoading().observe(this, loading -> renderStatusBanner());
        viewModel.getAiLoading().observe(this, loading -> renderStatusBanner());
        viewModel.getGpsWeak().observe(this, weak -> renderStatusBanner());

        viewModel.getNextTurnInstruction().observe(this, text -> {
            ConvoyViewModel.BottomUiMode mode = viewModel.getCurrentUiMode();
            boolean showTurn = text != null && !text.isEmpty()
                    && (mode == ConvoyViewModel.BottomUiMode.SOLO_NAV
                    || (mode == ConvoyViewModel.BottomUiMode.CONVOY
                    && Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())));
            binding.cardNextTurn.setVisibility(showTurn ? View.VISIBLE : View.GONE);
            if (showTurn) binding.tvNextTurn.setText(text);
        });

        viewModel.getDrivingModeActive().observe(this, driving -> {
            if (viewModel.getActiveRoomCode() == null
                    || !Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())) return;
            boolean isFocus = Boolean.TRUE.equals(driving);
            binding.layoutConvoyTools.setVisibility(isFocus ? View.GONE : View.VISIBLE);
            binding.btnExpandFocusTools.setVisibility(isFocus ? View.VISIBLE : View.GONE);
            if (isFocus) {
                binding.cardLogChat.setVisibility(View.GONE);
            }
        });

        viewModel.getGapSummary().observe(this, summary -> {
            if (summary == null || viewModel.getActiveRoomCode() == null) return;
            binding.tvGapMeter.setText(summary.text);
            int bgColorRes = summary.severity == ConvoyViewModel.GapSummary.SEVERITY_SOS
                    ? R.color.status_sos
                    : (summary.severity == ConvoyViewModel.GapSummary.SEVERITY_WARNING
                    ? R.color.status_warning : R.color.cockpit_pill_bg);
            binding.cardGapMeter.setCardBackgroundColor(ContextCompat.getColor(this, bgColorRes));
            hostOfflineBannerActive = summary.hostOfflineLong;
            renderStatusBanner();
        });

        ConvoyServiceBus.getSosState().observe(this, this::handleSosStateUpdate);
        ConvoyServiceBus.getTelemetry().observe(this, tel -> updateTelemetryPill());
    }

    private void renderUiMode(ConvoyViewModel.BottomUiMode mode) {
        if (mode == null) mode = ConvoyViewModel.BottomUiMode.REGULAR;

        boolean isRegularOrPreview = (mode == ConvoyViewModel.BottomUiMode.REGULAR
                || mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW
                || mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW);
        binding.layoutSearchBar.setVisibility(isRegularOrPreview ? View.VISIBLE : View.GONE);
        binding.layoutQuickPoi.setVisibility(mode == ConvoyViewModel.BottomUiMode.REGULAR ? View.VISIBLE : View.GONE);

        binding.layoutRegularDock.setVisibility(mode == ConvoyViewModel.BottomUiMode.REGULAR ? View.VISIBLE : View.GONE);
        binding.cardPlacePreview.setVisibility(mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW ? View.VISIBLE : View.GONE);
        binding.cardRoutePreview.setVisibility(mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW ? View.VISIBLE : View.GONE);
        binding.cardSoloNavHud.setVisibility(mode == ConvoyViewModel.BottomUiMode.SOLO_NAV ? View.VISIBLE : View.GONE);
        binding.layoutConvoyHud.setVisibility(mode == ConvoyViewModel.BottomUiMode.CONVOY ? View.VISIBLE : View.GONE);

        boolean inConvoy = (mode == ConvoyViewModel.BottomUiMode.CONVOY);
        binding.cardGapMeter.setVisibility(inConvoy ? View.VISIBLE : View.GONE);
        binding.cardSimulationBanner.setVisibility(inConvoy && viewModel.isSimulationMode() ? View.VISIBLE : View.GONE);

        if (inConvoy) {
            renderConvoyStage();
        } else {
            boolean showTurn = mode == ConvoyViewModel.BottomUiMode.SOLO_NAV
                    && viewModel.getNextTurnInstruction().getValue() != null
                    && !viewModel.getNextTurnInstruction().getValue().isEmpty();
            binding.cardNextTurn.setVisibility(showTurn ? View.VISIBLE : View.GONE);
        }
    }

    private void renderConvoyStage() {
        boolean isActive = Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus());
        binding.layoutConvoyLobby.setVisibility(isActive ? View.GONE : View.VISIBLE);
        binding.layoutConvoyDriving.setVisibility(isActive ? View.VISIBLE : View.GONE);

        if (!isActive) {
            // Tahap Lobi Persiapan
            binding.tvLobbyRoomCode.setText(viewModel.getActiveRoomCode());
            int count = Math.max(1, viewModel.getLatestMembers().size());
            String dest = viewModel.hasDestination() ? viewModel.getDestName() : "Memuat tujuan…";
            binding.tvLobbyMeta.setText(count + " rider • " + dest);
            binding.btnHostStartConvoy.setVisibility(viewModel.isHost() ? View.VISIBLE : View.GONE);
            binding.tvWaitingHostInfo.setVisibility(viewModel.isHost() ? View.GONE : View.VISIBLE);
            binding.btnShareRoom.setVisibility(viewModel.isSimulationMode() ? View.GONE : View.VISIBLE);
            binding.btnCopyRoomCode.setVisibility(viewModel.isSimulationMode() ? View.GONE : View.VISIBLE);
            binding.cardNextTurn.setVisibility(View.GONE);
        } else {
            // Tahap Berkendara Aktif
            String turn = viewModel.getNextTurnInstruction().getValue();
            binding.cardNextTurn.setVisibility(turn != null && !turn.isEmpty() ? View.VISIBLE : View.GONE);
            boolean isFocus = Boolean.TRUE.equals(viewModel.getDrivingModeActive().getValue());
            binding.layoutConvoyTools.setVisibility(isFocus ? View.GONE : View.VISIBLE);
            binding.btnExpandFocusTools.setVisibility(isFocus ? View.VISIBLE : View.GONE);
        }
    }

    private void renderStatusBanner() {
        boolean isOffline = Boolean.FALSE.equals(viewModel.getConnectionOnline().getValue())
                && viewModel.getActiveRoomCode() != null && !viewModel.isSimulationMode();
        boolean isSearchLoading = Boolean.TRUE.equals(viewModel.getSearchLoading().getValue());
        boolean isAiLoading = Boolean.TRUE.equals(viewModel.getAiLoading().getValue());
        boolean isGpsWeak = Boolean.TRUE.equals(viewModel.getGpsWeak().getValue());

        if (isOffline) {
            binding.cardStatusBanner.setVisibility(View.VISIBLE);
            binding.cardStatusBanner.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_sos));
            binding.tvStatusBanner.setText(R.string.banner_offline);
            binding.cardStatusBanner.setOnClickListener(null);
        } else if (hostOfflineBannerActive && viewModel.getActiveRoomCode() != null && !viewModel.isHost()) {
            binding.cardStatusBanner.setVisibility(View.VISIBLE);
            binding.cardStatusBanner.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_warning));
            binding.tvStatusBanner.setText(R.string.banner_host_offline);
            binding.cardStatusBanner.setOnClickListener(v -> confirmTakeoverHost());
        } else if (isAiLoading) {
            binding.cardStatusBanner.setVisibility(View.VISIBLE);
            binding.cardStatusBanner.setCardBackgroundColor(ContextCompat.getColor(this, R.color.primary));
            binding.tvStatusBanner.setText(R.string.banner_ai_loading);
            binding.cardStatusBanner.setOnClickListener(null);
        } else if (isSearchLoading) {
            binding.cardStatusBanner.setVisibility(View.VISIBLE);
            binding.cardStatusBanner.setCardBackgroundColor(ContextCompat.getColor(this, R.color.cockpit_pill_bg));
            binding.tvStatusBanner.setText(R.string.banner_search_loading);
            binding.cardStatusBanner.setOnClickListener(null);
        } else if (isGpsWeak) {
            binding.cardStatusBanner.setVisibility(View.VISIBLE);
            binding.cardStatusBanner.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_warning));
            binding.tvStatusBanner.setText(R.string.banner_gps_weak);
            binding.cardStatusBanner.setOnClickListener(null);
        } else {
            binding.cardStatusBanner.setVisibility(View.GONE);
            binding.cardStatusBanner.setOnClickListener(null);
        }
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                ConvoyViewModel.BottomUiMode mode = viewModel.getCurrentUiMode();
                if (mode == ConvoyViewModel.BottomUiMode.CONVOY) {
                    confirmLeaveOrEndConvoy();
                } else if (mode == ConvoyViewModel.BottomUiMode.SOLO_NAV) {
                    stopSoloNavigation();
                } else if (mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW
                        || mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW) {
                    cancelPlaceAndRoutePreview();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    // ==================== GPS & SENSORS ====================

    private void setupLocationClient() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location loc = locationResult.getLastLocation();
                if (loc != null) onNewUserLocation(loc);
            }
        };
    }

    private void onNewUserLocation(Location loc) {
        double lat = loc.getLatitude();
        double lng = loc.getLongitude();
        float speedKmh = Math.max(0f, loc.getSpeed() * 3.6f);

        viewModel.setLastLocation(lat, lng);
        viewModel.setGpsWeak(loc.hasAccuracy() && loc.getAccuracy() > Constants.MAX_VALID_GPS_ACCURACY_METERS);
        viewModel.updateSpeedForDrivingMode(speedKmh, prefsManager.isAutoDrivingModeEnabled());

        prefsManager.saveLastLocationThrottled(lat, lng);
        mapHelper.updateMyLocation(lat, lng);
        updateTelemetryPill();

        if (!hasCenteredToUser) {
            hasCenteredToUser = true;
            mapHelper.centerTo(lat, lng);
        }

        if (viewModel.isSimulationMode() && demoEngine.isRunning()) {
            float bearing = (loc.hasBearing() && loc.getSpeed() > 1.0f)
                    ? loc.getBearing() : viewModel.getLastAzimuthDeg();
            String status = ConvoyServiceBus.getCurrentSosState().sosSent
                    ? Constants.STATUS_SOS : Constants.STATUS_OK;
            demoEngine.updateHostTelemetry(lat, lng, speedKmh, bearing, status);
        }

        // Cek tiba di titik singgah (radius <= 60 m) -> otomatis hapus singgah & lanjut rute utama warna penuh
        checkTransitStopArrival(lat, lng);

        // Cek keluar jalur saat navigasi solo atau konvoi aktif
        boolean activelyNavigating = (viewModel.getCurrentUiMode() == ConvoyViewModel.BottomUiMode.SOLO_NAV)
                || (viewModel.getActiveRoomCode() != null && Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus()));
        if (activelyNavigating && !viewModel.getLastDrawnRoutePoints().isEmpty() && speedKmh > 5f) {
            long now = System.currentTimeMillis();
            if (now - lastOffRouteRecalcMs >= Constants.OFF_ROUTE_COOLDOWN_MS
                    && routeManager.isOffRoute(lat, lng, viewModel.getLastDrawnRoutePoints(),
                    Constants.OFF_ROUTE_THRESHOLD_METERS)) {
                lastOffRouteRecalcMs = now;
                drawCurrentRouteDebounced(viewModel.getLatestApprovedTransits());
            }
        }
    }

    private void updateTelemetryPill() {
        int spd = Math.round(viewModel.getLastSpeedKmh());
        int deg = ((Math.round(viewModel.getLastAzimuthDeg()) % 360) + 360) % 360;
        binding.tvSpeedPrimary.setText(spd + " km/j  •  " + deg + "° " + cardinalShort(deg));

        if (viewModel.getActiveRoomCode() != null) {
            ConvoyServiceBus.TripTelemetry tel = ConvoyServiceBus.getCurrentTelemetry();
            String saveTag = tel.stationaryPowerSave ? " • Hemat GPS" : "";
            binding.tvTelemetry.setText(String.format(Locale.getDefault(),
                    "Tempuh %.1f km • Sisa %.1f km%s",
                    tel.traveledDistanceKm, viewModel.getLastRouteDistanceKm(), saveTag));
        } else if (viewModel.getLastRouteDistanceKm() > 0.0) {
            binding.tvTelemetry.setText(String.format(Locale.getDefault(),
                    "%.1f km  •  %d mnt  •  %s",
                    viewModel.getLastRouteDistanceKm(),
                    Math.max(1, Math.round(viewModel.getLastRouteDurationMin())),
                    cardinalFull(deg)));
        } else {
            binding.tvTelemetry.setText(cardinalFull(deg) + " • Sensor aktif");
        }
    }

    private String cardinalShort(int deg) {
        String[] dirs = {"U", "TL", "T", "TG", "S", "BD", "B", "BL"};
        return dirs[(int) Math.round(((double) deg % 360) / 45.0) % 8];
    }

    private String cardinalFull(int deg) {
        String[] dirs = {"Utara", "Timur Laut", "Timur", "Tenggara", "Selatan", "Barat Daya", "Barat", "Barat Laut"};
        return dirs[(int) Math.round(((double) deg % 360) / 45.0) % 8];
    }

    @SuppressLint("MissingPermission")
    private void startMyLocationUpdates() {
        if (!hasForegroundLocationPermission()) return;
        fusedLocationClient.getLastLocation().addOnSuccessListener(this, loc -> {
            if (loc != null) onNewUserLocation(loc);
        });
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4000)
                .setMinUpdateIntervalMillis(2000)
                .build();
        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper());
    }

    private void stopMyLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    private void applySavedMapThemeMode() {
        int mode = prefsManager.getMapThemeMode();
        if (mode == PreferencesManager.THEME_DARK) {
            mapHelper.setDarkMode(true);
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_dark_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.primary));
        } else if (mode == PreferencesManager.THEME_LIGHT) {
            mapHelper.setDarkMode(false);
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_light_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.accent));
        } else {
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_auto_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.primary));
        }
    }

    private void cycleMapThemeMode() {
        int current = prefsManager.getMapThemeMode();
        int next = (current + 1) % 3;
        prefsManager.setMapThemeMode(next);
        applySavedMapThemeMode();
        String label = next == PreferencesManager.THEME_AUTO ? "Tema: Otomatis"
                : (next == PreferencesManager.THEME_DARK ? "Tema: Mode Gelap"
                : "Tema: Mode Terang");
        showQuickNotice(label, 1200L);
    }

    private void showQuickNotice(String message) {
        showQuickNotice(message, 1800L);
    }

    private void showQuickNotice(String message, long durationMs) {
        if (message == null || message.trim().isEmpty() || isFinishing() || isDestroyed()) return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || binding == null) return;
            if (hideTopToastRunnable != null) {
                mainHandler.removeCallbacks(hideTopToastRunnable);
            }
            binding.tvTopToast.setText(message);
            binding.cardTopToast.animate().cancel();
            if (binding.cardTopToast.getVisibility() != View.VISIBLE) {
                binding.cardTopToast.setAlpha(0f);
                binding.cardTopToast.setVisibility(View.VISIBLE);
            }
            binding.cardTopToast.animate().alpha(1f).setDuration(140).start();
            hideTopToastRunnable = () -> {
                if (binding == null) return;
                binding.cardTopToast.animate()
                        .alpha(0f)
                        .setDuration(180)
                        .withEndAction(() -> {
                            if (binding != null) binding.cardTopToast.setVisibility(View.GONE);
                        })
                        .start();
            };
            mainHandler.postDelayed(hideTopToastRunnable, durationMs);
        });
    }

    private void setupSensors() {
        lightSensorHelper = new LightSensorHelper(this, isDark ->
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()
                            && prefsManager.getMapThemeMode() == PreferencesManager.THEME_AUTO) {
                        mapHelper.setDarkMode(isDark);
                    }
                }));

        compassHelper = new CompassHelper(this, azimuth -> {
            viewModel.setLastAzimuthDeg(azimuth);
            ConvoyForegroundService.latestCompassAzimuth = azimuth;
            runOnUiThread(() -> {
                mapHelper.updateMyLocationBearing(azimuth);
                updateTelemetryPill();
            });
        });
    }

    private void setupVoicePtt() {
        voicePttHelper = new VoicePttHelper(this, new VoicePttHelper.VoiceCallback() {
            @Override
            public void onResult(String spokenText) {
                showQuickNotice("Suara: " + spokenText);
                sendToAiCopilot(spokenText);
            }

            @Override
            public void onError(String errorMsg, boolean suggestTextFallback) {
                showQuickNotice(errorMsg);
                if (suggestTextFallback) showAiTextFallbackDialog();
            }
        });
    }

    // ==================== BUTTON WIRING ====================

    @SuppressLint("ClickableViewAccessibility")
    private void setupButtons() {
        // Pencarian alamat -> Place Preview Card dulu + Live Autocomplete + Riwayat/Favorit
        Runnable doSearch = () -> {
            String query = binding.etSearchDestination.getText().toString().trim();
            if (query.isEmpty()) return;
            hideSearchSuggestionsAndKeyboard();
            viewModel.setSearchLoading(true);
            routeManager.searchPlaces(query, viewModel.getLastLat(), viewModel.getLastLng(),
                    new RouteManager.PlaceListCallback() {
                        @Override
                        public void onPlacesFound(List<PlaceResult> places) {
                            viewModel.setSearchLoading(false);
                            if (isFinishing() || isDestroyed()) return;
                            if (!places.isEmpty()) prefsManager.addRecentPlace(places.get(0));
                            presentPlacePreview(places, false);
                        }

                        @Override
                        public void onError(String message) {
                            viewModel.setSearchLoading(false);
                            if (isFinishing() || isDestroyed()) return;
                            showQuickNotice(message);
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
            if (hasFocus && binding.etSearchDestination.getText().toString().trim().isEmpty()) {
                showSavedAndRecentSuggestions();
            } else if (!hasFocus) {
                binding.cardSearchSuggestions.setVisibility(View.GONE);
            }
        });
        binding.etSearchDestination.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (pendingAutocompleteRunnable != null) {
                    mainHandler.removeCallbacks(pendingAutocompleteRunnable);
                }
                String q = s != null ? s.toString().trim() : "";
                if (q.isEmpty()) {
                    if (binding.etSearchDestination.hasFocus()) showSavedAndRecentSuggestions();
                    else binding.cardSearchSuggestions.setVisibility(View.GONE);
                    return;
                }
                if (q.length() < 2) {
                    binding.cardSearchSuggestions.setVisibility(View.GONE);
                    return;
                }
                pendingAutocompleteRunnable = () -> routeManager.autocompletePlaces(
                        q, viewModel.getLastLat(), viewModel.getLastLng(),
                        new RouteManager.PlaceListCallback() {
                            @Override
                            public void onPlacesFound(List<PlaceResult> places) {
                                if (isFinishing() || isDestroyed()) return;
                                renderSearchSuggestionRows(places, "Saran lokasi");
                            }

                            @Override
                            public void onError(String message) {}
                        });
                mainHandler.postDelayed(pendingAutocompleteRunnable, 350L);
            }
        });

        // Profil Akun & Pengaturan TERPISAH
        binding.btnAccount.setOnClickListener(v -> openProfileSheet());
        binding.btnSettings.setOnClickListener(v -> openSettingsSheet());

        // Quick POI Terdekat (Overpass 3-8 km + Nominatim bounded -> Place Preview Card)
        binding.chipQuickSpbu.setOnClickListener(v -> searchNearestSoloPoi("SPBU"));
        binding.chipQuickMasjid.setOnClickListener(v -> searchNearestSoloPoi("MASJID"));
        binding.chipQuickRest.setOnClickListener(v -> searchNearestSoloPoi("REST_AREA"));
        binding.chipQuickBengkel.setOnClickListener(v -> searchNearestSoloPoi("BENGKEL"));

        // Dashboard 4 Sensor Visual Modern
        binding.cardTelemetry.setOnClickListener(v -> openSensorDashboardSheet());

        // Kontrol Peta: Zoom In (+), Zoom Out (-), Tema, Lokasi Saya
        binding.btnZoomIn.setOnClickListener(v -> mapHelper.zoomIn());
        binding.btnZoomOut.setOnClickListener(v -> mapHelper.zoomOut());
        binding.fabToggleMapTheme.setOnClickListener(v -> cycleMapThemeMode());
        binding.fabRecenter.setOnClickListener(v -> {
            mapHelper.clearCatchUpRoute();
            mapHelper.centerToWithZoom(viewModel.getLastLat(), viewModel.getLastLng(), 16.5);
        });

        // Dock Reguler: Riwayat, Gabung Konvoi, Buat Konvoi (2 sheet berbeda!)
        binding.btnHistory.setOnClickListener(v -> startActivity(new Intent(this, HistoryActivity.class)));
        binding.btnJoinShortcut.setOnClickListener(v -> requireAuthThen(() -> openJoinConvoySheet(null)));
        binding.btnConvoyMode.setOnClickListener(v -> requireAuthThen(() -> openCreateConvoySheet(null)));

        // Place Preview Actions (Ala Google Maps — Favorit, Bagikan, Lihat Semua, Lihat Rute, Konvoi)
        binding.btnClosePlacePreview.setOnClickListener(v -> cancelPlaceAndRoutePreview());
        binding.btnPlaceFavorite.setOnClickListener(v -> toggleCurrentPlaceFavorite());
        binding.btnPlaceShare.setOnClickListener(v -> shareCurrentPreviewPlace());
        binding.btnPlaceViewAll.setOnClickListener(v -> openPlaceListSheet());
        binding.btnPlaceShowRoute.setOnClickListener(v -> confirmShowRouteForPreviewPlace());
        binding.btnPlaceStartConvoy.setOnClickListener(v -> {
            PlaceResult picked = viewModel.getPreviewPlace();
            requireAuthThen(() -> openCreateConvoySheet(picked));
        });

        // Route Preview Actions
        binding.btnCloseRoutePreview.setOnClickListener(v -> cancelPlaceAndRoutePreview());
        binding.btnStartSoloNav.setOnClickListener(v -> startSoloNavigation());
        binding.btnRouteMakeConvoy.setOnClickListener(v -> {
            PlaceResult picked = viewModel.getPreviewPlace();
            if (picked == null && viewModel.hasDestination()) {
                float d = RoomCodeUtil.distanceMeters(viewModel.getLastLat(), viewModel.getLastLng(),
                        viewModel.getDestLat(), viewModel.getDestLng());
                picked = new PlaceResult(viewModel.getDestName(), "", "PLACE",
                        viewModel.getDestLat(), viewModel.getDestLng(), d);
            }
            final PlaceResult target = picked;
            requireAuthThen(() -> openCreateConvoySheet(target));
        });

        // Solo Navigation Stop
        binding.btnStopSoloNav.setOnClickListener(v -> stopSoloNavigation());

        // Panel khusus Mode Simulasi Offline
        binding.btnOpenDemoPanel.setOnClickListener(v -> showDemoControlSheet());

        // Replay suara pesan terakhir
        binding.cardLogChat.setOnClickListener(v -> ttsManager.replayLast());

        // Lobi Konvoi Actions
        binding.btnCopyRoomCode.setOnClickListener(v -> copyRoomCodeToClipboard());
        binding.btnLobbyBriefing.setOnClickListener(v -> openConvoyBriefingSheet());
        binding.btnShareRoom.setOnClickListener(v -> shareRoomInvitation());
        binding.btnLeaveLobby.setOnClickListener(v -> confirmLeaveOrEndConvoy());
        binding.btnHostStartConvoy.setOnClickListener(v -> {
            String room = viewModel.getActiveRoomCode();
            if (room == null || !viewModel.isHost()) return;
            roomManager.updateRoomStatus(room, Constants.ROOM_ACTIVE);
            roomManager.sendBroadcast(room, "Host", "Konvoi dimulai! Tetap jaga jarak aman.");
        });

        // Cockpit Berkendara Aktif Actions
        binding.cardGapMeter.setOnClickListener(v -> openRiderRosterSheet());
        binding.btnRequestTransit.setOnClickListener(v -> openTransitBottomSheet());
        binding.btnReportHazard.setOnClickListener(v -> showHazardDialog());
        binding.btnQuickMessage.setOnClickListener(v -> showQuickMessageDialog());
        binding.btnConvoyMenu.setOnClickListener(v -> showConvoyMoreMenu());
        binding.btnExpandFocusTools.setOnClickListener(v -> viewModel.toggleManualDrivingMode());

        binding.btnManualSos.setOnClickListener(v -> {
            if (viewModel.getActiveRoomCode() == null) return;
            if (ConvoyServiceBus.getCurrentSosState().sosSent) revokeMySos();
            else triggerSosViaService(Constants.SOS_SOURCE_MANUAL);
        });

        binding.btnPtt.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                pttDownTimeMs = System.currentTimeMillis();
                if (!voicePttHelper.isAvailable()) {
                    showAiTextFallbackDialog();
                    return true;
                }
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this,
                            new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                    return true;
                }
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(100).start();
                binding.btnPtt.setText(R.string.btn_ptt_listening);
                binding.btnPtt.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.status_ok));
                voicePttHelper.startListening();
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                binding.btnPtt.setText(R.string.btn_ptt_hold);
                binding.btnPtt.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.primary));
                long heldMs = System.currentTimeMillis() - pttDownTimeMs;
                if (voicePttHelper.isAvailable()
                        && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    voicePttHelper.stopListening();
                }
                if (event.getAction() == MotionEvent.ACTION_UP && heldMs < 450) {
                    showAiTextFallbackDialog();
                }
                return true;
            }
            return false;
        });
    }

    // ==================== PLACE PREVIEW -> ROUTE PREVIEW -> SOLO NAV ====================

    private void searchNearestSoloPoi(String category) {
        updateQuickPoiChipVisuals(category);
        viewModel.setSearchLoading(true);
        final boolean[] firstDelivery = {true};
        routeManager.findNearestPois(category, viewModel.getLastLat(), viewModel.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        if (firstDelivery[0]
                                || viewModel.getCurrentUiMode() == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW) {
                            firstDelivery[0] = false;
                            presentPlacePreview(places, true);
                        }
                    }

                    @Override
                    public void onError(String message) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        showQuickNotice(message);
                    }
                });
    }

    private void presentPlacePreview(List<PlaceResult> places, boolean spreadOnMap) {
        if (places == null || places.isEmpty()) return;
        mapHelper.clearActiveRoute();
        mapHelper.clearPreviewPin();
        viewModel.showPlacePreview(places);
        bindSelectedPreviewPlace(spreadOnMap);
        if (spreadOnMap && places.size() > 1) {
            mapHelper.fitUserAndPois(viewModel.getLastLat(), viewModel.getLastLng(), places);
            showQuickNotice("Menampilkan " + places.size()
                    + " lokasi di sekitarmu. Ketuk pin mana saja di peta untuk memilih.");
        }
    }

    private void bindSelectedPreviewPlace(boolean fitAlreadyHandled) {
        PlaceResult p = viewModel.getPreviewPlace();
        if (p == null) return;
        List<PlaceResult> all = viewModel.getPreviewAlternatives();
        boolean isNearest = (!all.isEmpty() && all.get(0) == p);

        String catLabel = "PLACE".equals(p.getCategory()) ? "Lokasi"
                : RouteManager.categoryDisplayLabel(p.getCategory());
        String distText = RoomCodeUtil.formatDistance(p.getDistanceMeters());
        int estMin = Math.max(1, Math.round((p.getDistanceMeters() / 1000f) / 30f * 60f));
        String nearestPrefix = (isNearest && all.size() > 1) ? "★ Terdekat • " : "";

        binding.tvPlacePreviewName.setText(p.getName());
        binding.tvPlacePreviewMeta.setText(nearestPrefix + catLabel + " • " + distText + " (±" + estMin + " mnt)");
        binding.tvPlacePreviewAddress.setText(p.getAddress());

        // Metadata OSM kaya: jam buka, merek, telepon, fasilitas
        List<String> detailParts = new ArrayList<>();
        if (!p.getOpeningHours().isEmpty()) detailParts.add(p.getOpeningHours());
        if (!p.getBrand().isEmpty() && !p.getName().toLowerCase().contains(p.getBrand().toLowerCase())) {
            detailParts.add(p.getBrand());
        }
        if (!p.getFacilities().isEmpty()) {
            detailParts.add(String.join(" • ", p.getFacilities()));
        }
        if (!detailParts.isEmpty()) {
            binding.tvPlacePreviewDetails.setVisibility(View.VISIBLE);
            binding.tvPlacePreviewDetails.setText(String.join("  •  ", detailParts));
        } else {
            binding.tvPlacePreviewDetails.setVisibility(View.GONE);
        }

        // Status tombol Favorit
        boolean isFav = prefsManager.isFavoritePlace(p);
        binding.btnPlaceFavorite.setIconTint(ContextCompat.getColorStateList(this,
                isFav ? R.color.accent : R.color.text_secondary));

        // Tombol Lihat Semua jika > 1 lokasi
        if (all.size() > 1) {
            binding.btnPlaceViewAll.setVisibility(View.VISIBLE);
            binding.btnPlaceViewAll.setText("Lihat Semua (" + all.size() + ")");
        } else {
            binding.btnPlaceViewAll.setVisibility(View.GONE);
        }

        if (all.size() > 1) {
            // Tampilkan semua titik menyebar merata di peta + bisa diketuk langsung!
            mapHelper.clearPreviewPin();
            mapHelper.showPoiSearchMarkers(all, p, (clicked, idx) -> {
                viewModel.selectPreviewAlternative(idx);
                bindSelectedPreviewPlace(false);
            });
            if (!fitAlreadyHandled) {
                mapHelper.centerTo(p.getLat(), p.getLng());
            }
        } else {
            mapHelper.clearPoiSearchMarkers();
            mapHelper.showPreviewPin(p.getName(), distText + " dari lokasimu", p.getLat(), p.getLng());
            mapHelper.centerToWithZoom(p.getLat(), p.getLng(), 16.5);
        }

        // Render strip chip cepat hasil terdekat di kartu bawah (sinkron dengan pin peta)
        binding.layoutPlaceAlternatives.removeAllViews();
        if (all.size() > 1) {
            binding.scrollPlaceAlternatives.setVisibility(View.VISIBLE);
            for (int i = 0; i < all.size(); i++) {
                PlaceResult alt = all.get(i);
                final int idx = i;
                MaterialButton chip = new MaterialButton(this, null,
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
                chip.setBackgroundTintList(ContextCompat.getColorStateList(this,
                        selected ? R.color.primary_container : R.color.surface_subtle));
                chip.setTextColor(ContextCompat.getColor(this,
                        selected ? R.color.on_primary_container : R.color.text_primary));
                chip.setOnClickListener(v -> {
                    viewModel.selectPreviewAlternative(idx);
                    bindSelectedPreviewPlace(false);
                });
                binding.layoutPlaceAlternatives.addView(chip);
            }
        } else {
            binding.scrollPlaceAlternatives.setVisibility(View.GONE);
        }
    }

    private void confirmShowRouteForPreviewPlace() {
        PlaceResult p = viewModel.getPreviewPlace();
        if (p == null) return;
        viewModel.setDestination(p.getName(), p.getLat(), p.getLng());
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(new GeoPoint(viewModel.getLastLat(), viewModel.getLastLng()));
        waypoints.add(new GeoPoint(p.getLat(), p.getLng()));

        viewModel.setSearchLoading(true);
        mapHelper.clearPoiSearchMarkers();
        mapHelper.setDestinationMarker(p.getName(), p.getLat(), p.getLng());
        routeManager.fetchRoute(waypoints, new RouteManager.RouteCallback() {
            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                viewModel.setSearchLoading(false);
                if (isFinishing() || isDestroyed()) return;
                viewModel.setLastRouteMetrics(distanceKm, durationMin, routePoints);
                viewModel.setNextTurnInstruction(nextTurn);
                mapHelper.drawRoute(routePoints);
                updateTelemetryPill();

                long etaMin = Math.max(1L, Math.round(durationMin));
                long motorEta = Math.max(1L, Math.round(durationMin * 0.85));
                binding.tvRoutePreviewEta.setText(String.format(Locale.getDefault(),
                        "%d mnt (%.1f km)", etaMin, distanceKm));
                binding.tvRoutePreviewDest.setText(p.getName());
                binding.tvRoutePreviewVehicleSplit.setText(String.format(Locale.getDefault(),
                        "Estimasi: Motor ±%d mnt  •  Mobil ±%d mnt", motorEta, etaMin));
                viewModel.setUiMode(ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW);
            }

            @Override
            public void onError(String message) {
                viewModel.setSearchLoading(false);
                if (isFinishing() || isDestroyed()) return;
                showQuickNotice(message);
            }
        });
    }

    private void startSoloNavigation() {
        long etaMin = Math.max(1L, Math.round(viewModel.getLastRouteDurationMin()));
        binding.tvSoloNavEta.setText(String.format(Locale.getDefault(),
                "%d mnt • %.1f km", etaMin, viewModel.getLastRouteDistanceKm()));
        binding.tvSoloNavDest.setText("Menuju " + (viewModel.hasDestination() ? viewModel.getDestName() : "tujuan"));
        viewModel.setUiMode(ConvoyViewModel.BottomUiMode.SOLO_NAV);
        mapHelper.centerToWithZoom(viewModel.getLastLat(), viewModel.getLastLng(), 17.0);
        String turn = viewModel.getNextTurnInstruction().getValue();
        if (turn != null && !turn.isEmpty()) {
            ttsManager.speak("Navigasi dimulai. " + turn);
        }
    }

    private void stopSoloNavigation() {
        cancelPlaceAndRoutePreview();
        showQuickNotice("Navigasi solo selesai");
    }

    private void cancelPlaceAndRoutePreview() {
        hideSearchSuggestionsAndKeyboard();
        updateQuickPoiChipVisuals(null);
        mapHelper.clearPreviewPin();
        mapHelper.clearPoiSearchMarkers();
        mapHelper.clearActiveRoute();
        viewModel.clearPlaceAndRoutePreview();
        updateTelemetryPill();
    }

    private void updateQuickPoiChipVisuals(String activeCategory) {
        styleQuickPoiChip(binding.chipQuickSpbu, "SPBU".equals(activeCategory), R.color.status_sos);
        styleQuickPoiChip(binding.chipQuickMasjid, "MASJID".equals(activeCategory), R.color.primary);
        styleQuickPoiChip(binding.chipQuickRest, "REST_AREA".equals(activeCategory), R.color.accent);
        styleQuickPoiChip(binding.chipQuickBengkel, "BENGKEL".equals(activeCategory), R.color.text_secondary);
    }

    private void styleQuickPoiChip(MaterialButton chip, boolean active, int defaultIconColorRes) {
        if (chip == null) return;
        if (active) {
            chip.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.primary));
            chip.setTextColor(ContextCompat.getColor(this, R.color.on_primary_btn));
            chip.setIconTint(ContextCompat.getColorStateList(this, R.color.on_primary_btn));
            chip.setStrokeColor(ContextCompat.getColorStateList(this, R.color.primary));
        } else {
            chip.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.surface_card_translucent));
            chip.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            chip.setIconTint(ContextCompat.getColorStateList(this, defaultIconColorRes));
            chip.setStrokeColor(ContextCompat.getColorStateList(this, R.color.stroke_subtle));
        }
    }

    private void handleMapLongPressDropPin(double lat, double lng) {
        if (viewModel.getActiveRoomCode() != null
                || viewModel.getCurrentUiMode() == ConvoyViewModel.BottomUiMode.SOLO_NAV) {
            return;
        }
        hideSearchSuggestionsAndKeyboard();
        viewModel.setSearchLoading(true);
        routeManager.reverseGeocode(lat, lng, viewModel.getLastLat(), viewModel.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        presentPlacePreview(places, false);
                    }

                    @Override
                    public void onError(String message) {
                        viewModel.setSearchLoading(false);
                    }
                });
    }

    private void showSavedAndRecentSuggestions() {
        List<PlaceResult> combined = new ArrayList<>();
        List<PlaceResult> favs = prefsManager.getFavoritePlaces();
        List<PlaceResult> recents = prefsManager.getRecentPlaces();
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
            binding.cardSearchSuggestions.setVisibility(View.GONE);
            return;
        }
        renderSearchSuggestionRows(combined.subList(0, Math.min(5, combined.size())), "Favorit & Terakhir Dicari");
    }

    private void renderSearchSuggestionRows(List<PlaceResult> places, String headerLabel) {
        binding.layoutSearchSuggestions.removeAllViews();
        if (places == null || places.isEmpty()) {
            binding.cardSearchSuggestions.setVisibility(View.GONE);
            return;
        }
        binding.cardSearchSuggestions.setVisibility(View.VISIBLE);

        TextView header = new TextView(this);
        header.setText(headerLabel);
        header.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        header.setTextSize(11f);
        header.setPadding(32, 10, 32, 6);
        binding.layoutSearchSuggestions.addView(header);

        for (PlaceResult p : places) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(32, 16, 32, 16);
            row.setClickable(true);
            row.setFocusable(true);
            android.util.TypedValue outVal = new android.util.TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outVal, true);
            row.setBackgroundResource(outVal.resourceId);

            boolean isFav = prefsManager.isFavoritePlace(p);
            float dist = RoomCodeUtil.distanceMeters(viewModel.getLastLat(), viewModel.getLastLng(), p.getLat(), p.getLng());
            TextView tvName = new TextView(this);
            tvName.setText((isFav ? "★ " : "") + p.getName() + "  •  " + RoomCodeUtil.formatDistance(dist));
            tvName.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            tvName.setTextSize(14f);
            tvName.setTypeface(null, android.graphics.Typeface.BOLD);
            tvName.setMaxLines(1);

            TextView tvAddr = new TextView(this);
            tvAddr.setText(p.getAddress());
            tvAddr.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            tvAddr.setTextSize(12f);
            tvAddr.setMaxLines(1);

            row.addView(tvName);
            if (!p.getAddress().isEmpty()) row.addView(tvAddr);
            row.setOnClickListener(v -> {
                hideSearchSuggestionsAndKeyboard();
                prefsManager.addRecentPlace(p);
                List<PlaceResult> single = new ArrayList<>();
                single.add(new PlaceResult(p.getName(), p.getAddress(), p.getCategory(),
                        p.getLat(), p.getLng(), dist, p.getOpeningHours(), p.getBrand(),
                        p.getPhone(), p.getFacilities()));
                presentPlacePreview(single, false);
            });
            binding.layoutSearchSuggestions.addView(row);
        }
    }

    private void hideSearchSuggestionsAndKeyboard() {
        binding.cardSearchSuggestions.setVisibility(View.GONE);
        binding.etSearchDestination.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etSearchDestination.getWindowToken(), 0);
        }
    }

    private void toggleCurrentPlaceFavorite() {
        PlaceResult p = viewModel.getPreviewPlace();
        if (p == null) return;
        boolean saved = prefsManager.toggleFavoritePlace(p);
        binding.btnPlaceFavorite.setIconTint(ContextCompat.getColorStateList(this,
                saved ? R.color.accent : R.color.text_secondary));
        showQuickNotice(saved ? "Disimpan ke Lokasi Favorit" : "Dihapus dari Favorit");
    }

    private void shareCurrentPreviewPlace() {
        PlaceResult p = viewModel.getPreviewPlace();
        if (p == null) return;
        String link = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", p.getLat(), p.getLng());
        String shareText = p.getName() + "\n" + p.getAddress() + "\nLokasi: " + link;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, shareText);
        startActivity(Intent.createChooser(intent, "Bagikan Lokasi"));
    }

    private void openPlaceListSheet() {
        List<PlaceResult> all = viewModel.getPreviewAlternatives();
        if (all.isEmpty()) return;
        String cat = all.get(0).getCategory();
        String title = "PLACE".equals(cat) ? "Hasil Pencarian Lokasi"
                : ("Daftar " + RouteManager.categoryDisplayLabel(cat) + " Terdekat");
        PlaceListBottomSheet sheet = new PlaceListBottomSheet();
        sheet.setConfig(title, all, (place, index) -> {
            viewModel.selectPreviewAlternative(index);
            bindSelectedPreviewPlace(false);
        });
        sheet.show(getSupportFragmentManager(), "PlaceListSheet");
    }

    // ==================== PROFILE, SETTINGS, SENSORS, ROSTER SHEETS ====================

    private void openProfileSheet() {
        ProfileBottomSheet sheet = new ProfileBottomSheet();
        sheet.setListener(new ProfileBottomSheet.ProfileListener() {
            @Override
            public void onSignInRequested() {
                AuthBottomSheet auth = new AuthBottomSheet();
                auth.setAuthSuccessListener(() ->
                        showQuickNotice("Selamat datang di KoncoDalan!"));
                auth.show(getSupportFragmentManager(), "AuthSheet");
            }

            @Override
            public void onSignOutRequested() {
                signOutGoogle();
            }

            @Override
            public void onOpenHistoryRequested() {
                startActivity(new Intent(MainActivity.this, HistoryActivity.class));
            }

            @Override
            public void onOpenSettingsRequested() {
                openSettingsSheet();
            }
        });
        sheet.show(getSupportFragmentManager(), "ProfileSheet");
    }

    private void openSettingsSheet() {
        SettingsBottomSheet sheet = new SettingsBottomSheet();
        sheet.setListener(new SettingsBottomSheet.SettingsListener() {
            @Override
            public void onSeparationThresholdChanged(float meters) {
                viewModel.getConvoyMonitor().setSeparationThresholdMeters(meters);
                if (viewModel.getActiveRoomCode() != null && viewModel.isHost() && !viewModel.isSimulationMode()) {
                    roomManager.updateSeparationThreshold(viewModel.getActiveRoomCode(), meters);
                }
            }

            @Override
            public void onMapThemeModeChanged(int themeMode) {
                applySavedMapThemeMode();
            }

            @Override
            public void onLaunchSimulationLab() {
                enterSimulationMode();
            }
        });
        sheet.show(getSupportFragmentManager(), "SettingsSheet");
    }

    private void openSensorDashboardSheet() {
        SensorDashboardSheet sheet = new SensorDashboardSheet();
        sheet.setProvider(new SensorDashboardSheet.SensorDataProvider() {
            @Override public double getLat() { return viewModel.getLastLat(); }
            @Override public double getLng() { return viewModel.getLastLng(); }
            @Override public float getSpeedKmh() { return viewModel.getLastSpeedKmh(); }
            @Override public float getAzimuthDeg() { return viewModel.getLastAzimuthDeg(); }
            @Override public float getLastLux() { return lightSensorHelper.getLastLux(); }
            @Override public boolean isGpsWeak() { return Boolean.TRUE.equals(viewModel.getGpsWeak().getValue()); }
            @Override public boolean isConvoyActive() { return viewModel.getActiveRoomCode() != null; }
        });
        sheet.show(getSupportFragmentManager(), "SensorDashboardSheet");
    }

    private void openRiderRosterSheet() {
        List<Member> members = viewModel.getLatestMembers();
        if (members.isEmpty()) return;
        String myUid = getCurrentUid();
        Member hostMember = viewModel.findHostMember(members, myUid);
        List<Member> sorted = sortMembersByDistanceFrom(members, hostMember);

        RiderRosterSheet sheet = new RiderRosterSheet();
        sheet.setConfig(sorted, hostMember, viewModel.getSweeperUid(), myUid, viewModel.isHost(),
                new RiderRosterSheet.RosterActionListener() {
                    @Override
                    public void onFocusMember(Member member) {
                        mapHelper.centerToWithZoom(member.getLat(), member.getLng(), 17.0);
                    }

                    @Override
                    public void onCatchUpMember(Member member) {
                        startCatchUpRouteTo(member);
                    }

                    @Override
                    public void onAssignSweeper(Member member) {
                        if (!viewModel.isHost() || viewModel.getActiveRoomCode() == null) return;
                        if (viewModel.isSimulationMode()) {
                            demoEngine.assignSweeper(member.getUid());
                            demoEngine.sendBroadcast("Host", member.getName() + " ditunjuk sebagai Sweeper penjaga belakang.");
                        } else {
                            roomManager.setSweeper(viewModel.getActiveRoomCode(), member.getUid());
                            roomManager.sendBroadcast(viewModel.getActiveRoomCode(), "Host",
                                    member.getName() + " ditunjuk sebagai Sweeper penjaga belakang.");
                        }
                    }
                });
        sheet.show(getSupportFragmentManager(), "RiderRosterSheet");
    }

    // ==================== CREATE & JOIN CONVOY (TERPISAH) ====================

    private void requireAuthThen(Runnable action) {
        if (viewModel.isSimulationMode()) {
            exitConvoyOrDemo(false);
        }
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            AuthBottomSheet authSheet = new AuthBottomSheet();
            authSheet.setCopy(
                    "Masuk untuk Fitur Konvoi",
                    "Login dengan akun Google agar lokasi dan status rombonganmu tersinkronisasi aman secara real-time."
            );
            authSheet.setAuthSuccessListener(action::run);
            authSheet.show(getSupportFragmentManager(), "AuthSheet");
        } else {
            action.run();
        }
    }

    private void openCreateConvoySheet(@Nullable PlaceResult preselected) {
        CreateConvoyBottomSheet sheet = new CreateConvoyBottomSheet();
        sheet.setConfig(viewModel.getLastLat(), viewModel.getLastLng(), preselected,
                (roomCode, destName, destLat, destLng, sepMeters) -> {
                    viewModel.setDestination(destName, destLat, destLng);
                    enterRealConvoyMode(roomCode, true, sepMeters);
                });
        sheet.show(getSupportFragmentManager(), "CreateConvoySheet");
    }

    private void openJoinConvoySheet(@Nullable String prefillCode) {
        JoinConvoyBottomSheet sheet = new JoinConvoyBottomSheet();
        sheet.setConfig(viewModel.getLastLat(), viewModel.getLastLng(), prefillCode,
                roomCode -> enterRealConvoyMode(roomCode, false, prefsManager.getSeparationThresholdMeters()));
        sheet.show(getSupportFragmentManager(), "JoinConvoySheet");
    }

    // ==================== KONVOI NYATA (FIREBASE) ====================

    private void enterRealConvoyMode(String roomCode, boolean host, float sepMeters) {
        mapHelper.clearPreviewPin();
        mapHelper.clearPoiSearchMarkers();
        activeApprovedTransitPoints.clear();
        locallyArrivedTransitIds.clear();
        viewModel.startSession(roomCode, host, false, sepMeters);
        mapHelper.setSweeperUid(null);
        mapHelper.setShowMyLocationMarker(false);
        applySosButtonVisual(false);
        requestConvoyPermissions();

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            startConvoyService(roomCode, user.getUid(), getCurrentDisplayName(), false);
        }

        roomManager.detachAllListeners();
        if (user != null) {
            roomManager.monitorConnectionAndPresence(roomCode, user.getUid(),
                    connected -> viewModel.setConnectionOnline(connected));
        }

        roomManager.listenRoomMeta(roomCode, meta -> handleRoomMetaUpdated(roomCode, meta));
        roomManager.listenMembers(roomCode, this::handleMembersUpdated);
        roomManager.listenTransits(roomCode, this::handleTransitsUpdated);
        roomManager.listenHazards(roomCode, hazards -> {
            viewModel.getLatestHazards().clear();
            viewModel.getLatestHazards().addAll(hazards);
            mapHelper.updateHazardMarkers(hazards);
        });
        roomManager.listenBroadcasts(roomCode, (id, sender, msg) -> handleIncomingBroadcast(sender, msg));

        if (viewModel.hasDestination()) {
            drawCurrentRoute(null);
        }
    }

    // ==================== LAB SIMULASI OFFLINE (TERPISAH) ====================

    private void enterSimulationMode() {
        if (viewModel.getActiveRoomCode() != null && !viewModel.isSimulationMode()) {
            showQuickNotice("Keluar dari konvoi aktif dulu sebelum masuk Lab Simulasi.");
            return;
        }
        mapHelper.clearPreviewPin();
        mapHelper.clearPoiSearchMarkers();
        activeApprovedTransitPoints.clear();
        locallyArrivedTransitIds.clear();
        if (!viewModel.hasDestination()) {
            // Tujuan simulasi lokal hanya di sekitar posisi user (+1.5 km) — khusus sandbox
            viewModel.setDestination("Titik Kumpul Simulasi",
                    viewModel.getLastLat() + 0.012, viewModel.getLastLng() + 0.010);
        }
        viewModel.startSession(OfflineDemoEngine.DEMO_ROOM_CODE, true, true,
                prefsManager.getSeparationThresholdMeters());
        mapHelper.setSweeperUid(null);
        mapHelper.setShowMyLocationMarker(false);
        applySosButtonVisual(false);

        startConvoyService(OfflineDemoEngine.DEMO_ROOM_CODE, OfflineDemoEngine.DEMO_HOST_UID,
                getCurrentDisplayName(), true);

        demoEngine.startSandbox(
                getCurrentDisplayName(),
                viewModel.getLastLat(),
                viewModel.getLastLng(),
                viewModel.getLastDrawnRoutePoints(),
                2,
                new OfflineDemoEngine.DemoStateListener() {
                    @Override public void onMembersChanged(List<Member> members) {
                        runOnUiThread(() -> handleMembersUpdated(members));
                    }
                    @Override public void onTransitsChanged(List<TransitPoint> transits) {
                        runOnUiThread(() -> handleTransitsUpdated(transits));
                    }
                    @Override public void onHazardsChanged(List<Hazard> hazards) {
                        runOnUiThread(() -> {
                            viewModel.getLatestHazards().clear();
                            viewModel.getLatestHazards().addAll(hazards);
                            mapHelper.updateHazardMarkers(hazards);
                        });
                    }
                    @Override public void onBroadcast(String sender, String message) {
                        runOnUiThread(() -> handleIncomingBroadcast(sender, message));
                    }
                    @Override public void onSweeperChanged(String sweeperUid) {
                        runOnUiThread(() -> applySweeperChange(sweeperUid));
                    }
                    @Override public void onSimulatedCrash() {
                        runOnUiThread(() -> triggerSosViaService(Constants.SOS_SOURCE_CRASH));
                    }
                    @Override public void onHostSimulatedPosition(double lat, double lng, float speedKmh, float bearing) {
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed() || !viewModel.isSimulationMode()) return;
                            viewModel.setLastLocation(lat, lng);
                            viewModel.setLastAzimuthDeg(bearing);
                            viewModel.updateSpeedForDrivingMode(speedKmh, false);
                            updateTelemetryPill();
                            checkTransitStopArrival(lat, lng);
                        });
                    }
                }
        );
        drawCurrentRoute(null);
        showQuickNotice("Lab Simulasi aktif • Auto-Drive berjalan. Ketuk Panel di atas untuk skenario.", 2600L);
    }

    private void showDemoControlSheet() {
        if (!viewModel.isSimulationMode()) return;
        DemoControlSheet sheet = new DemoControlSheet();
        sheet.setConfig(demoEngine.isAutoDriveEnabled(), new DemoControlSheet.DemoActionListener() {
            @Override public void onToggleAutoDrive() { demoEngine.toggleAutoDrive(); }
            @Override public void onRestartRoute() { demoEngine.restartRoute(); }
            @Override public void onSetBotCount(int count) { demoEngine.setBotCount(count); }
            @Override public void onTriggerLagging() { demoEngine.triggerLaggingBot(); }
            @Override public void onTriggerTransitRequest() { demoEngine.triggerBotTransitRequest(); }
            @Override public void onTriggerStopped() { demoEngine.triggerBotStopped(); }
            @Override public void onTriggerSignalLost() { demoEngine.triggerBotSignalLost(); }
            @Override public void onTriggerBotSos() { demoEngine.triggerBotSos(); }
            @Override public void onTriggerHazard() { demoEngine.triggerBotHazard(); }
            @Override public void onSimulateArriveTransit() {
                if (!demoEngine.simulateArriveAtActiveTransit()) {
                    showQuickNotice("Belum ada titik singgah aktif. Pilih Singgah atau setujui Request Singgah dulu.", 2600L);
                }
            }
            @Override public void onTriggerSimulatedCrash() { demoEngine.triggerSimulatedCrash(); }
            @Override public void onRecoverBots() { demoEngine.recoverAllBots(); }
            @Override public void onExitDemo() { exitConvoyOrDemo(false); }
        });
        sheet.show(getSupportFragmentManager(), "DemoControlSheet");
    }

    // ==================== COCKPIT ACTIONS (PESAN CEPAT & MENU) ====================

    private void showQuickMessageDialog() {
        QuickMessageBottomSheet sheet = new QuickMessageBottomSheet();
        sheet.setListener(this::sendQuickPresetMessage);
        sheet.show(getSupportFragmentManager(), "QuickMessageSheet");
    }

    private void sendQuickPresetMessage(String text) {
        String room = viewModel.getActiveRoomCode();
        if (room == null) return;
        String uname = getCurrentDisplayName();
        if (viewModel.isSimulationMode()) demoEngine.sendBroadcast(uname, text);
        else roomManager.sendBroadcast(room, uname, text);
    }

    private void showConvoyMoreMenu() {
        String room = viewModel.getActiveRoomCode();
        if (room == null) return;
        boolean isFocus = Boolean.TRUE.equals(viewModel.getDrivingModeActive().getValue());
        ConvoyMenuBottomSheet sheet = new ConvoyMenuBottomSheet();
        sheet.setConfig(room, viewModel.getLatestMembers().size(), viewModel.isHost(),
                viewModel.isSimulationMode(), isFocus, !viewModel.getLatestApprovedTransits().isEmpty(),
                new ConvoyMenuBottomSheet.ConvoyMenuListener() {
                    @Override public void onToggleFocusMode() { viewModel.toggleManualDrivingMode(); }
                    @Override public void onOpenRoster() { openRiderRosterSheet(); }
                    @Override public void onShareRoom() { shareRoomInvitation(); }
                    @Override public void onResumeMainDestination() {
                        if (viewModel.isSimulationMode()) {
                            demoEngine.clearTransits();
                            demoEngine.sendBroadcast("Host", "Istirahat selesai. Lanjut ke tujuan utama.");
                        } else {
                            roomManager.clearTransits(room);
                            roomManager.sendBroadcast(room, "Host", "Istirahat selesai. Lanjut ke tujuan utama.");
                        }
                    }
                    @Override public void onEndOrLeave() { confirmLeaveOrEndConvoy(); }
                });
        sheet.show(getSupportFragmentManager(), "ConvoyMenuSheet");
    }

    private void copyRoomCodeToClipboard() {
        String code = viewModel.getActiveRoomCode();
        if (code == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Kode KoncoDalan", code));
            showQuickNotice("Kode room " + code + " disalin!");
        }
    }

    private void shareRoomInvitation() {
        String code = viewModel.getActiveRoomCode();
        if (code == null || viewModel.isSimulationMode()) return;
        String dest = viewModel.hasDestination() ? viewModel.getDestName() : "tujuan bersama";
        String shareText = "Gabung konvoi KoncoDalan ke " + dest
                + "!\nKode Room: " + code
                + "\nKlik tautan: " + Constants.APP_LINK_BASE_URL + code
                + "\nAtau: " + Constants.DEEP_LINK_SCHEME + "://" + Constants.DEEP_LINK_HOST + "?code=" + code;
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareText);
        startActivity(Intent.createChooser(sendIntent, "Bagikan Undangan Konvoi"));
    }

    private void openTransitBottomSheet() {
        TransitBottomSheet sheet = new TransitBottomSheet();
        String activeSummary = String.join(", ", viewModel.getApprovedTransitNames());
        sheet.setConfig(viewModel.isHost(), viewModel.getLatestPendingTransit(), activeSummary,
                new TransitBottomSheet.TransitActionListener() {
                    @Override public void onCategoryRequested(String category) {
                        requestNearestTransitByCategory(category);
                    }
                    @Override public void onCustomPlaceRequested(String query) {
                        requestCustomTransitByQuery(query);
                    }
                    @Override public void onHostDecision(TransitPoint point, boolean approved) {
                        String room = viewModel.getActiveRoomCode();
                        if (room == null || !viewModel.isHost()) return;
                        String status = approved ? "APPROVED" : "REJECTED";
                        String msg = approved
                                ? "Rombongan disetujui singgah di " + point.getName() + ". Rute diperbarui."
                                : "Usulan singgah di " + point.getName() + " ditolak.";
                        if (viewModel.isSimulationMode()) {
                            demoEngine.updateTransitStatus(point.getId(), status);
                            demoEngine.sendBroadcast("Host", msg);
                        } else {
                            roomManager.updateTransitStatus(room, point.getId(), status);
                            roomManager.sendBroadcast(room, "Host", msg);
                        }
                        if (approved) mapHelper.centerTo(point.getLat(), point.getLng());
                    }
                    @Override public void onClearTransitsRequested() {
                        String room = viewModel.getActiveRoomCode();
                        if (room == null || !viewModel.isHost()) return;
                        if (viewModel.isSimulationMode()) {
                            demoEngine.clearTransits();
                            demoEngine.sendBroadcast("Host", "Titik singgah dihapus. Lanjut ke tujuan utama.");
                        } else {
                            roomManager.clearTransits(room);
                            roomManager.sendBroadcast(room, "Host", "Titik singgah dihapus. Lanjut ke tujuan utama.");
                        }
                    }
                });
        sheet.show(getSupportFragmentManager(), "TransitSheet");
    }

    // ==================== HANDLERS FIREBASE / DEMO ====================

    private void handleRoomMetaUpdated(String roomCode, RoomMeta meta) {
        if (isFinishing() || isDestroyed() || !roomCode.equals(viewModel.getActiveRoomCode())) return;
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();

        viewModel.setRoomHostUid(meta.getHostUid());
        if (currentUser != null && currentUser.getUid().equals(meta.getHostUid()) && !viewModel.isHost()) {
            viewModel.setHost(true);
            showQuickNotice("Kamu sekarang menjadi Host rombongan ini.", 2600L);
        }

        viewModel.getConvoyMonitor().setSeparationThresholdMeters(meta.getSeparationThresholdMeters());
        applySweeperChange(meta.getSweeperUid());

        if (meta.getDestinationName() != null && !meta.getDestinationName().isEmpty()
                && (!meta.getDestinationName().equals(viewModel.getDestName())
                || meta.getDestLat() != viewModel.getDestLat())) {
            viewModel.setDestination(meta.getDestinationName(), meta.getDestLat(), meta.getDestLng());
            drawCurrentRouteDebounced(viewModel.getLatestApprovedTransits());
        }

        String status = meta.getStatus();
        if (status != null) {
            boolean justStarted = !Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())
                    && Constants.ROOM_ACTIVE.equals(status);
            viewModel.setCurrentRoomStatus(status);
            if (Constants.ROOM_ACTIVE.equals(status) && justStarted) {
                viewModel.setTripStartTimeMs(System.currentTimeMillis());
            } else if (Constants.ROOM_FINISHED.equals(status) && viewModel.getActiveRoomCode() != null) {
                exitConvoyOrDemo(true);
                return;
            }
        }
        renderConvoyStage();
    }

    private void applySweeperChange(String uid) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        boolean newlyAssignedToMe = uid != null && !uid.equals(viewModel.getSweeperUid())
                && user != null && uid.equals(user.getUid());
        viewModel.setSweeperUid(uid);
        mapHelper.setSweeperUid(uid);
        mapHelper.updateMemberMarkers(viewModel.getLatestMembers());
        if (newlyAssignedToMe) {
            showQuickNotice("Kamu ditunjuk sebagai SWEEPER penjaga belakang!", 2600L);
            ttsManager.speak("Kamu ditunjuk Host sebagai Sweeper penjaga belakang rombongan.");
        }
    }

    private void handleMembersUpdated(List<Member> members) {
        if (viewModel.getActiveRoomCode() == null) return;
        String myUid = getCurrentUid();
        viewModel.updateMembers(members, myUid);
        mapHelper.updateMemberMarkers(members);
        if (!Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())) {
            renderConvoyStage();
        }

        if (viewModel.isHost() && myUid != null && Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())) {
            viewModel.getConvoyMonitor().evaluate(myUid, members, new ConvoyMonitor.MonitorListener() {
                @Override
                public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                    int safeSpeed = distanceMeters > 1500 ? 30 : 40;
                    String distLabel = RoomCodeUtil.formatDistance(distanceMeters);
                    String msg = member.getName() + " terpisah " + distLabel
                            + ". Disarankan turunkan kecepatan ke " + safeSpeed + " km/jam agar formasi menyatu.";
                    if (viewModel.isSimulationMode()) {
                        demoEngine.sendBroadcast("Monitor Konvoi", msg);
                    } else {
                        roomManager.sendBroadcast(viewModel.getActiveRoomCode(), "Monitor Konvoi", msg);
                    }
                }

                @Override
                public void onMemberStoppedTooLong(Member member) {
                    ttsManager.speak("Perhatian Host, " + member.getName() + " berhenti lebih dari 2 menit.");
                }

                @Override
                public void onMemberSignalLost(Member member) {
                    ttsManager.speak("Sinyal " + member.getName() + " terputus. Posisi terakhir ditandai abu-abu.");
                }
            });
        }
    }

    private void handleTransitsUpdated(List<TransitPoint> transits) {
        if (viewModel.getActiveRoomCode() == null) return;
        TransitPoint pending = null;
        viewModel.getApprovedTransitNames().clear();
        activeApprovedTransitPoints.clear();
        List<GeoPoint> approvedStops = new ArrayList<>();
        for (TransitPoint tp : transits) {
            if ("PENDING".equals(tp.getStatus())) pending = tp;
            if ("APPROVED".equals(tp.getStatus())) {
                if (tp.getId() != null && locallyArrivedTransitIds.contains(tp.getId())) {
                    continue; // Pengendara ini sudah tiba di titik singgah -> lanjut rute utama
                }
                activeApprovedTransitPoints.add(tp);
                approvedStops.add(new GeoPoint(tp.getLat(), tp.getLng()));
                if (tp.getName() != null && !viewModel.getApprovedTransitNames().contains(tp.getName())) {
                    viewModel.getApprovedTransitNames().add(tp.getName());
                }
            }
        }
        mapHelper.updateTransitMarkers(activeApprovedTransitPoints);
        viewModel.setLatestPendingTransit(pending);
        if (viewModel.isHost() && pending != null && pending.getId() != null
                && !pending.getId().equals(viewModel.getLastNotifiedPendingTransitId())) {
            viewModel.setLastNotifiedPendingTransitId(pending.getId());
            String notif = "Permintaan singgah di " + pending.getName()
                    + " dari " + pending.getRequestedByName() + ". Buka tombol Singgah untuk menyetujui.";
            showQuickNotice(notif, 2600L);
            ttsManager.speak(notif);
        }
        viewModel.getLatestApprovedTransits().clear();
        viewModel.getLatestApprovedTransits().addAll(approvedStops);
        drawCurrentRouteDebounced(approvedStops);
    }

    /**
     * Jika pengendara masuk radius <= 60 meter dari titik singgah prioritas:
     * otomatis hapus titik singgah & promosikan rute lanjutan menjadi rute utama berwarna penuh.
     */
    private void checkTransitStopArrival(double lat, double lng) {
        if (activeApprovedTransitPoints.isEmpty()) return;
        TransitPoint firstStop = activeApprovedTransitPoints.get(0);
        float dist = RoomCodeUtil.distanceMeters(lat, lng, firstStop.getLat(), firstStop.getLng());
        if (dist > 60f) return;

        if (firstStop.getId() != null) {
            locallyArrivedTransitIds.add(firstStop.getId());
        }
        activeApprovedTransitPoints.remove(0);

        List<GeoPoint> remainingStops = new ArrayList<>();
        for (TransitPoint tp : activeApprovedTransitPoints) {
            remainingStops.add(new GeoPoint(tp.getLat(), tp.getLng()));
        }
        viewModel.getLatestApprovedTransits().clear();
        viewModel.getLatestApprovedTransits().addAll(remainingStops);
        mapHelper.updateTransitMarkers(activeApprovedTransitPoints);

        // Host / mode simulasi ikut menandai COMPLETED di room agar sinkron untuk rombongan
        String room = viewModel.getActiveRoomCode();
        if (room != null && firstStop.getId() != null && (viewModel.isHost() || viewModel.isSimulationMode())) {
            if (viewModel.isSimulationMode()) {
                demoEngine.updateTransitStatus(firstStop.getId(), "COMPLETED");
            } else {
                roomManager.updateTransitStatus(room, firstStop.getId(), "COMPLETED");
            }
        }

        String stopName = firstStop.getName() != null ? firstStop.getName() : "titik singgah";
        String msg = "Tiba di " + stopName + ". Lanjut menuju tujuan utama.";
        showQuickNotice(msg, 2600L);
        ttsManager.speak(msg);
        drawCurrentRoute(remainingStops);
    }

    private void handleIncomingBroadcast(String sender, String msg) {
        String logText = viewModel.appendLog(sender + ": " + msg);
        if (!Boolean.TRUE.equals(viewModel.getDrivingModeActive().getValue())) {
            binding.cardLogChat.setVisibility(View.VISIBLE);
        }
        binding.tvLogChat.setText(logText);
        if (sender != null && sender.contains("DARURAT")) {
            ttsManager.speakUrgent(sender + ". " + msg);
        } else {
            ttsManager.speak(sender + " mengatakan, " + msg);
        }
    }

    // ==================== RUTE & CATCH-UP ROUTING ====================

    private void drawCurrentRouteDebounced(List<GeoPoint> transitStops) {
        if (!viewModel.hasDestination()) return;
        if (pendingRouteRunnable != null) mainHandler.removeCallbacks(pendingRouteRunnable);
        if (pendingAutocompleteRunnable != null) mainHandler.removeCallbacks(pendingAutocompleteRunnable);
        final List<GeoPoint> copy = transitStops != null ? new ArrayList<>(transitStops) : null;
        pendingRouteRunnable = () -> drawCurrentRoute(copy);
        mainHandler.postDelayed(pendingRouteRunnable, Constants.ROUTE_RECALC_DEBOUNCE_MS);
    }

    private void drawCurrentRoute(List<GeoPoint> transitStops) {
        if (!viewModel.hasDestination()) return;
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(new GeoPoint(viewModel.getLastLat(), viewModel.getLastLng()));
        if (transitStops != null) waypoints.addAll(transitStops);
        waypoints.add(new GeoPoint(viewModel.getDestLat(), viewModel.getDestLng()));

        mapHelper.setDestinationMarker(viewModel.getDestName(), viewModel.getDestLat(), viewModel.getDestLng());
        routeManager.fetchRoute(waypoints, new RouteManager.RouteCallback() {
            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                if (isFinishing() || isDestroyed()) return;
                viewModel.setLastRouteMetrics(distanceKm, durationMin, routePoints);
                viewModel.setNextTurnInstruction(nextTurn);
                updateTelemetryPill();
                if (transitStops != null && !transitStops.isEmpty()) {
                    // 2 segmen: Prioritas (sekarang -> singgah) warna penuh, Lanjutan (singgah -> tujuan) shade redup
                    List<List<GeoPoint>> legs = RouteManager.splitRouteAtStop(routePoints, transitStops.get(0));
                    mapHelper.drawRouteWithPriorityLeg(legs.get(0), legs.get(1));
                } else {
                    mapHelper.drawRoute(routePoints);
                }
                if (viewModel.isSimulationMode() && demoEngine.isRunning()) {
                    demoEngine.updateRoutePoints(routePoints, viewModel.getLastLat(), viewModel.getLastLng());
                }
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                showQuickNotice(message);
            }
        });
    }

    private void startCatchUpRouteTo(Member target) {
        List<GeoPoint> pts = new ArrayList<>();
        pts.add(new GeoPoint(viewModel.getLastLat(), viewModel.getLastLng()));
        pts.add(new GeoPoint(target.getLat(), target.getLng()));
        showQuickNotice("Menghitung rute susul ke " + target.getName() + "…");
        routeManager.fetchRoute(pts, new RouteManager.RouteCallback() {
            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm,
                                     double durationMin, String nextTurn) {
                if (isFinishing() || isDestroyed()) return;
                mapHelper.drawCatchUpRoute(routePoints);
                mapHelper.centerTo(target.getLat(), target.getLng());
                String info = String.format(Locale.getDefault(),
                        "Rute ke %s: %.1f km (sekitar %d menit)",
                        target.getName(), distanceKm, Math.max(1, Math.round(durationMin)));
                showQuickNotice(info, 2600L);
                ttsManager.speak(info);
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                showQuickNotice("Gagal menghitung rute susul.");
            }
        });
    }

    // ==================== TRANSIT TERDEKAT & AI CO-PILOT ====================

    private void submitTransitPoint(String targetRoom, String placeName, String category,
                                    double lat, double lng, String customReply) {
        if (isFinishing() || isDestroyed() || targetRoom == null
                || !targetRoom.equals(viewModel.getActiveRoomCode())) return;
        String uid = getCurrentUid() != null ? getCurrentUid() : "anon";
        String uname = getCurrentDisplayName();
        String initialStatus = viewModel.isHost() ? "APPROVED" : "PENDING";

        TransitPoint tp = new TransitPoint(null, placeName, category,
                lat, lng, uid, uname, initialStatus, System.currentTimeMillis());
        if (viewModel.isSimulationMode()) demoEngine.addTransit(tp);
        else roomManager.requestTransit(targetRoom, tp);
        mapHelper.centerTo(lat, lng);

        if (viewModel.isHost()) {
            String msg = "Rombongan akan singgah di " + placeName + ". Rute diperbarui.";
            if (viewModel.isSimulationMode()) demoEngine.sendBroadcast("Host", msg);
            else roomManager.sendBroadcast(targetRoom, "Host", msg);
            showQuickNotice("Singgah ditambahkan: " + placeName, 2600L);
        } else {
            String info = customReply != null ? customReply : ("Usulan singgah di " + placeName + " dikirim ke Host.");
            ttsManager.speak(info);
            showQuickNotice("Usulan singgah dikirim ke Host: " + placeName, 2600L);
        }
    }

    private void requestNearestTransitByCategory(String category) {
        final String targetRoom = viewModel.getActiveRoomCode();
        if (targetRoom == null) return;
        viewModel.setSearchLoading(true);
        final boolean hasRoute = !viewModel.getLastDrawnRoutePoints().isEmpty();
        final TransitPickerBottomSheet[] activeSheet = new TransitPickerBottomSheet[1];

        // Murni algoritma spasial (Overpass + Photon + Nominatim) — TANPA AI
        routeManager.findNearestPois(category, viewModel.getLastLat(), viewModel.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed() || !targetRoom.equals(viewModel.getActiveRoomCode())) return;
                        if (activeSheet[0] != null && activeSheet[0].isAdded()) {
                            activeSheet[0].updatePlaces(places,
                                    "Diurutkan dari lokasi paling dekat dengan posisimu", false);
                            return;
                        }
                        TransitPickerBottomSheet sheet = new TransitPickerBottomSheet();
                        activeSheet[0] = sheet;
                        sheet.setConfig(
                                "Pilih " + RouteManager.categoryDisplayLabel(category) + " Singgah",
                                places,
                                hasRoute,
                                chosen -> {
                                    String reply = RouteManager.categoryDisplayLabel(category) + " dipilih: "
                                            + chosen.getName() + ", jarak sekitar "
                                            + RoomCodeUtil.formatDistance(chosen.getDistanceMeters()) + ".";
                                    submitTransitPoint(targetRoom, chosen.getName(), category,
                                            chosen.getLat(), chosen.getLng(), reply);
                                },
                                alongRoute -> {
                                    if (alongRoute) {
                                        routeManager.findPoisAlongRoute(
                                                category,
                                                viewModel.getLastLat(),
                                                viewModel.getLastLng(),
                                                viewModel.getLastDrawnRoutePoints(),
                                                new RouteManager.PlaceListCallback() {
                                                    @Override
                                                    public void onPlacesFound(List<PlaceResult> alongPlaces) {
                                                        if (sheet.isAdded()) {
                                                            sheet.updatePlaces(alongPlaces,
                                                                    "Opsi singgah sejalur di depan rute aktif (tanpa putar balik)",
                                                                    true);
                                                        }
                                                    }

                                                    @Override
                                                    public void onError(String message) {
                                                        if (sheet.isAdded()) {
                                                            sheet.setLoading(false);
                                                            showQuickNotice(message);
                                                        }
                                                    }
                                                });
                                    } else {
                                        routeManager.findNearestPois(
                                                category,
                                                viewModel.getLastLat(),
                                                viewModel.getLastLng(),
                                                new RouteManager.PlaceListCallback() {
                                                    @Override
                                                    public void onPlacesFound(List<PlaceResult> nearestPlaces) {
                                                        if (sheet.isAdded()) {
                                                            sheet.updatePlaces(nearestPlaces,
                                                                    "Diurutkan dari lokasi paling dekat dengan posisimu",
                                                                    false);
                                                        }
                                                    }

                                                    @Override
                                                    public void onError(String message) {
                                                        if (sheet.isAdded()) {
                                                            sheet.setLoading(false);
                                                            showQuickNotice(message);
                                                        }
                                                    }
                                                });
                                    }
                                });
                        sheet.show(getSupportFragmentManager(), "TransitPickerSheet");
                    }

                    @Override
                    public void onError(String message) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        showQuickNotice(message);
                    }
                });
    }

    private void requestCustomTransitByQuery(String query) {
        final String targetRoom = viewModel.getActiveRoomCode();
        if (targetRoom == null) return;
        viewModel.setSearchLoading(true);
        routeManager.searchPlaces(query, viewModel.getLastLat(), viewModel.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        PlaceResult first = places.get(0);
                        submitTransitPoint(targetRoom, first.getName(), "CUSTOM",
                                first.getLat(), first.getLng(), null);
                    }

                    @Override
                    public void onError(String message) {
                        viewModel.setSearchLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        showQuickNotice(message);
                    }
                });
    }

    private interface TokenCallback {
        void onTokenReady(String bearerHeaderOrNull);
    }

    private void fetchAuthHeader(TokenCallback callback) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            callback.onTokenReady(null);
            return;
        }
        user.getIdToken(false)
                .addOnSuccessListener(result -> {
                    String token = result.getToken();
                    callback.onTokenReady(token != null ? ("Bearer " + token) : null);
                })
                .addOnFailureListener(e -> callback.onTokenReady(null));
    }

    private String buildConvoyContextSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Tujuan: ").append(viewModel.hasDestination() ? viewModel.getDestName() : "Belum diatur")
                .append(" | Sisa jarak: ").append(String.format(Locale.US, "%.1f", viewModel.getLastRouteDistanceKm()))
                .append(" km (estimasi ").append(Math.round(viewModel.getLastRouteDurationMin())).append(" menit)");
        if (!viewModel.getApprovedTransitNames().isEmpty()) {
            sb.append(" | Singgah aktif: ").append(String.join(", ", viewModel.getApprovedTransitNames()));
        }
        if (!viewModel.getLatestHazards().isEmpty()) {
            sb.append(" | Hambatan dilaporkan: ").append(viewModel.getLatestHazards().size()).append(" titik");
        }
        sb.append(". ");
        List<Member> members = viewModel.getLatestMembers();
        if (members.isEmpty()) {
            sb.append("Belum ada anggota lain di room.");
            return sb.toString();
        }
        Member hostMember = viewModel.findHostMember(members, getCurrentUid());
        List<Member> sorted = sortMembersByDistanceFrom(members, hostMember);
        sb.append("Daftar pengendara: ");
        for (int i = 0; i < sorted.size(); i++) {
            Member m = sorted.get(i);
            int dist = distanceBetweenMembers(hostMember, m);
            if (i > 0) sb.append("; ");
            sb.append(i + 1).append(". ").append(m.getName() != null ? m.getName() : "Rider");
            if (hostMember != null && m.getUid().equals(hostMember.getUid())) sb.append(" [Host]");
            if (viewModel.getSweeperUid() != null && viewModel.getSweeperUid().equals(m.getUid())) sb.append(" [Sweeper]");
            sb.append(" (").append(dist).append("m, ").append(Math.round(m.getSpeed())).append(" km/j, ").append(m.getStatus()).append(")");
        }
        return sb.toString();
    }

    private void sendToAiCopilot(String spokenText) {
        final double snapLat = viewModel.getLastLat();
        final double snapLng = viewModel.getLastLng();
        final String targetRoom = viewModel.getActiveRoomCode();
        final boolean wasSim = viewModel.isSimulationMode();

        // KONSEP 3: Jalur Cepat Lokal (0 ms, Tanpa AI) menggunakan Confidence Gate 3-Bucket
        LocalVoiceRouter.Decision localDecision = LocalVoiceRouter.route(spokenText);
        if (localDecision.action == LocalVoiceRouter.Action.FIND_POI) {
            ttsManager.speak("Mencari " + RouteManager.categoryDisplayLabel(localDecision.category) + " terdekat.");
            if (targetRoom != null) requestNearestTransitByCategory(localDecision.category);
            else searchNearestSoloPoi(localDecision.category);
            return;
        }
        if (localDecision.action == LocalVoiceRouter.Action.REPORT_HAZARD) {
            if (targetRoom != null && targetRoom.equals(viewModel.getActiveRoomCode())) {
                String uname = getCurrentDisplayName();
                Hazard h = new Hazard(null, localDecision.category, snapLat, snapLng, uname, System.currentTimeMillis());
                if (wasSim) demoEngine.addHazard(h);
                else roomManager.reportHazard(targetRoom, h);
                String warn = "Info " + uname + ": hati-hati ada "
                        + localDecision.category.toLowerCase(Locale.ROOT) + " di depan.";
                if (wasSim) demoEngine.sendBroadcast(uname, warn);
                else roomManager.sendBroadcast(targetRoom, uname, warn);
                showQuickNotice("Penanda " + localDecision.category + " dipasang");
            }
            return;
        }
        if (localDecision.action == LocalVoiceRouter.Action.STATUS_BRIEFING) {
            String summary = buildShortVoiceBriefing();
            ttsManager.speak(summary);
            showQuickNotice(summary, 2600L);
            return;
        }

        // Kalimat bebas, panjang, ada negasi, atau butuh penalaran -> teruskan ke AI Co-Pilot
        Map<String, Object> body = new HashMap<>();
        body.put("prompt", spokenText);
        body.put("lat", snapLat);
        body.put("lng", snapLng);
        body.put("room_code", targetRoom);
        body.put("convoy_context", buildConvoyContextSummary());

        viewModel.setAiLoading(true);
        fetchAuthHeader(authHeader -> RetrofitClient.getAiService().askCopilot(authHeader, body)
                .enqueue(new Callback<AiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<AiResponse> call, @NonNull Response<AiResponse> response) {
                        viewModel.setAiLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            AiResponse ai = response.body();
                            if (targetRoom != null && targetRoom.equals(viewModel.getActiveRoomCode())) {
                                String uid = getCurrentUid() != null ? getCurrentUid() : "anon";
                                String uname = getCurrentDisplayName();
                                if ("SUGGEST_TRANSIT".equals(ai.getActionType()) && ai.getSuggestedLat() != 0.0) {
                                    String cat = (ai.getCategory() != null && !ai.getCategory().isEmpty())
                                            ? ai.getCategory() : "SPBU";
                                    TransitPoint tp = new TransitPoint(null, ai.getSuggestedName(), cat,
                                            ai.getSuggestedLat(), ai.getSuggestedLng(),
                                            uid, uname, viewModel.isHost() ? "APPROVED" : "PENDING",
                                            System.currentTimeMillis());
                                    if (wasSim) demoEngine.addTransit(tp);
                                    else roomManager.requestTransit(targetRoom, tp);
                                } else if ("ALERT_GROUP".equals(ai.getActionType())) {
                                    String hazType = (ai.getCategory() != null && !ai.getCategory().isEmpty())
                                            ? ai.getCategory() : "MACET";
                                    Hazard h = new Hazard(null, hazType, snapLat, snapLng, uname, System.currentTimeMillis());
                                    if (wasSim) demoEngine.addHazard(h);
                                    else roomManager.reportHazard(targetRoom, h);
                                }
                                if (wasSim) demoEngine.sendBroadcast("AI Co-Pilot", ai.getReplyText());
                                else roomManager.sendBroadcast(targetRoom, "AI Co-Pilot", ai.getReplyText());
                            } else {
                                ttsManager.speak(ai.getReplyText());
                                showQuickNotice("AI: " + ai.getReplyText(), 2600L);
                            }
                        } else {
                            handleOfflinePttFallback(spokenText, targetRoom, wasSim, snapLat, snapLng);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<AiResponse> call, @NonNull Throwable t) {
                        viewModel.setAiLoading(false);
                        if (isFinishing() || isDestroyed()) return;
                        handleOfflinePttFallback(spokenText, targetRoom, wasSim, snapLat, snapLng);
                    }
                }));
    }

    /**
     * Fallback lokal cerdas saat server AI tidak terjangkau (sinyal lemah/offline):
     * tetap melayani perintah suara inti (cari SPBU/Masjid/Restoran/Bengkel, lapor hambatan,
     * cek ETA & jarak rombongan, atau siarkan pesan suara ke rombongan).
     */
    private void handleOfflinePttFallback(String spokenText, String targetRoom, boolean wasSim,
                                          double lat, double lng) {
        String lower = spokenText != null ? spokenText.toLowerCase(Locale.ROOT) : "";
        String uname = getCurrentDisplayName();

        if (lower.contains("bensin") || lower.contains("spbu") || lower.contains("bbm")) {
            ttsManager.speak("Mencari SPBU terdekat.");
            if (targetRoom != null) requestNearestTransitByCategory("SPBU");
            else searchNearestSoloPoi("SPBU");
            return;
        }
        if (lower.contains("masjid") || lower.contains("mushola") || lower.contains("sholat") || lower.contains("salat")) {
            ttsManager.speak("Mencari masjid terdekat.");
            if (targetRoom != null) requestNearestTransitByCategory("MASJID");
            else searchNearestSoloPoi("MASJID");
            return;
        }
        if (lower.contains("bengkel") || lower.contains("bocor") || lower.contains("mogok") || lower.contains("servis")) {
            ttsManager.speak("Mencari bengkel terdekat.");
            if (targetRoom != null) requestNearestTransitByCategory("BENGKEL");
            else searchNearestSoloPoi("BENGKEL");
            return;
        }
        if (lower.contains("makan") || lower.contains("restoran") || lower.contains("lapar")
                || lower.contains("kopi") || lower.contains("istirahat")) {
            ttsManager.speak("Mencari restoran terdekat.");
            if (targetRoom != null) requestNearestTransitByCategory("REST_AREA");
            else searchNearestSoloPoi("REST_AREA");
            return;
        }
        if (lower.contains("macet") || lower.contains("lubang") || lower.contains("hujan")) {
            String type = lower.contains("lubang") ? "LUBANG" : (lower.contains("hujan") ? "HUJAN" : "MACET");
            if (targetRoom != null && targetRoom.equals(viewModel.getActiveRoomCode())) {
                Hazard h = new Hazard(null, type, lat, lng, uname, System.currentTimeMillis());
                if (wasSim) demoEngine.addHazard(h);
                else roomManager.reportHazard(targetRoom, h);
                String warn = "Info " + uname + ": hati-hati ada " + type.toLowerCase(Locale.ROOT) + " di depan.";
                if (wasSim) demoEngine.sendBroadcast(uname, warn);
                else roomManager.sendBroadcast(targetRoom, uname, warn);
                showQuickNotice("Penanda " + type + " dipasang (mode lokal)");
            }
            return;
        }
        if (lower.contains("berapa") || lower.contains("sampai") || lower.contains("jarak")
                || lower.contains("ketinggalan") || lower.contains("kondisi") || lower.contains("posisi")) {
            String summary = buildShortVoiceBriefing();
            ttsManager.speak(summary);
            showQuickNotice(summary, 2600L);
            return;
        }

        // Default: teruskan pesan suara langsung sebagai broadcast rombongan
        if (targetRoom != null && targetRoom.equals(viewModel.getActiveRoomCode())) {
            if (wasSim) demoEngine.sendBroadcast(uname, spokenText);
            else roomManager.sendBroadcast(targetRoom, uname, spokenText);
            showQuickNotice("Pesan suara dikirim ke rombongan");
        } else {
            showQuickNotice("Co-Pilot offline. Gunakan pencarian atau tombol kategori.");
        }
    }

    private String buildShortVoiceBriefing() {
        StringBuilder sb = new StringBuilder();
        if (viewModel.hasDestination() && viewModel.getLastRouteDistanceKm() > 0) {
            sb.append(String.format(Locale.getDefault(),
                    "Sisa perjalanan %.1f kilometer, sekitar %d menit menuju %s. ",
                    viewModel.getLastRouteDistanceKm(),
                    Math.max(1, Math.round(viewModel.getLastRouteDurationMin())),
                    viewModel.getDestName()));
        }
        List<Member> members = viewModel.getLatestMembers();
        if (members.size() > 1) {
            Member host = viewModel.findHostMember(members, getCurrentUid());
            List<Member> sorted = sortMembersByDistanceFrom(members, host);
            Member farthest = sorted.get(sorted.size() - 1);
            int maxGap = distanceBetweenMembers(host, farthest);
            sb.append("Rombongan ").append(members.size()).append(" kendaraan, terjauh ")
                    .append(farthest.getName()).append(" berjarak ")
                    .append(RoomCodeUtil.formatDistance(maxGap)).append(".");
        } else if (sb.length() == 0) {
            sb.append("Kondisi aman, belum ada rute aktif.");
        }
        return sb.toString().trim();
    }

    /**
     * KONSEP 2: Briefing AI Pra-Perjalanan di Lobi (Cuaca Open-Meteo + Tempo/Formasi +
     * Checklist Interaktif + 1-Tap Terapkan Jarak Pisah + TTS/Siarkan ke Lobi).
     */
    private void openConvoyBriefingSheet() {
        final String room = viewModel.getActiveRoomCode();
        if (room == null) return;
        final String destName = viewModel.hasDestination() ? viewModel.getDestName() : "Tujuan Konvoi";
        final String vehicle = getCurrentVehicleType();
        final int memberCount = Math.max(1, viewModel.getLatestMembers().size());
        final double distKm = viewModel.getLastRouteDistanceKm();
        final double durMin = viewModel.getLastRouteDurationMin();
        final int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        final String timeOfDay = (hour >= 18 || hour < 5) ? "Malam"
                : (hour < 11 ? "Pagi" : (hour < 15 ? "Siang" : "Sore"));

        ConvoyBriefingBottomSheet sheet = new ConvoyBriefingBottomSheet();
        sheet.setConfig(viewModel.isHost(), new ConvoyBriefingBottomSheet.BriefingActionListener() {
            @Override
            public void onApplyRecommendedGap(int gapMeters) {
                prefsManager.setSeparationThresholdMeters(gapMeters);
                viewModel.getConvoyMonitor().setSeparationThresholdMeters(gapMeters);
                showQuickNotice("Jarak pisah rombongan disetel ke " + gapMeters + " m");
            }

            @Override
            public void onSpeakTts(String ttsScript) {
                ttsManager.speak(ttsScript);
            }

            @Override
            public void onBroadcastBriefing(String message) {
                if (viewModel.isSimulationMode()) demoEngine.sendBroadcast("Briefing Host", message);
                else roomManager.sendBroadcast(room, "Briefing Host", message);
                showQuickNotice("Briefing disiarkan ke seluruh anggota");
            }
        });
        sheet.show(getSupportFragmentManager(), "ConvoyBriefingSheet");

        Map<String, Object> body = new HashMap<>();
        body.put("destination_name", destName);
        body.put("dest_lat", viewModel.getDestLat());
        body.put("dest_lng", viewModel.getDestLng());
        body.put("vehicle_type", vehicle);
        body.put("member_count", memberCount);
        body.put("distance_km", distKm);
        body.put("duration_min", durMin);
        body.put("time_of_day", timeOfDay);

        fetchAuthHeader(authHeader -> RetrofitClient.getAiService().requestConvoyBriefing(authHeader, body)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (isFinishing() || isDestroyed()) return;
                        JsonObject data = (response.isSuccessful() && response.body() != null)
                                ? response.body()
                                : TripDebriefCalculator.buildOfflineBriefing(
                                destName, vehicle, memberCount, distKm, durMin, timeOfDay);
                        sheet.bindBriefing(data);
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (isFinishing() || isDestroyed()) return;
                        sheet.bindBriefing(TripDebriefCalculator.buildOfflineBriefing(
                                destName, vehicle, memberCount, distKm, durMin, timeOfDay));
                    }
                }));
    }

    private String getCurrentVehicleType() {
        String myUid = getCurrentUid();
        for (Member m : viewModel.getLatestMembers()) {
            if (myUid != null && myUid.equals(m.getUid()) && m.getVehicleType() != null) {
                return m.getVehicleType();
            }
        }
        return "MOTOR";
    }

    private void showAiTextFallbackDialog() {
        AiCopilotBottomSheet sheet = new AiCopilotBottomSheet();
        sheet.setListener(this::sendToAiCopilot);
        sheet.show(getSupportFragmentManager(), "AiCopilotSheet");
    }

    // ==================== FAILSAFE SOS VIA FOREGROUND SERVICE ====================

    private void startConvoyService(String roomCode, String uid, String userName, boolean isSimulation) {
        if (!hasForegroundLocationPermission()) return;
        Intent svc = new Intent(this, ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_START);
        svc.putExtra(ConvoyForegroundService.EXTRA_ROOM_CODE, roomCode);
        svc.putExtra(ConvoyForegroundService.EXTRA_UID, uid);
        svc.putExtra(ConvoyForegroundService.EXTRA_USER_NAME, userName);
        svc.putExtra(ConvoyForegroundService.EXTRA_SIMULATION, isSimulation);
        ContextCompat.startForegroundService(this, svc);
    }

    private void triggerSosViaService(String source) {
        if (viewModel.getActiveRoomCode() == null) return;
        Intent svc = new Intent(this, ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_TRIGGER_SOS);
        svc.putExtra(ConvoyForegroundService.EXTRA_SOS_SOURCE, source);
        startService(svc);
    }

    private void cancelSosViaService(String source) {
        Intent svc = new Intent(this, ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_CANCEL_SOS);
        startService(svc);
        if (Constants.SOS_SOURCE_CRASH.equals(source) && !viewModel.isSimulationMode()) {
            showFalseAlarmFeedbackDialog();
        }
    }

    private void revokeMySos() {
        Intent svc = new Intent(this, ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_REVOKE_SOS);
        startService(svc);
        if (viewModel.isSimulationMode()) {
            demoEngine.updateHostTelemetry(viewModel.getLastLat(), viewModel.getLastLng(),
                    viewModel.getLastSpeedKmh(), viewModel.getLastAzimuthDeg(), Constants.STATUS_OK);
            demoEngine.sendBroadcast(getCurrentDisplayName(), "Saya sudah aman, status darurat SOS dicabut.");
        }
        showQuickNotice("Status kembali OK (SOS dicabut)");
    }

    private void handleSosStateUpdate(ConvoyServiceBus.SosState state) {
        if (state == null) return;
        if (state.countdownActive) showOrUpdateSosCountdownDialog(state);
        else dismissSosDialogSafely();

        applySosButtonVisual(state.sosSent);

        if (state.sosSent && !lastObservedSosSent) {
            viewModel.incrementSosIncidentCount();
            if (viewModel.isSimulationMode() && demoEngine.isRunning()) {
                demoEngine.setAutoDriveEnabled(false);
                demoEngine.updateHostTelemetry(viewModel.getLastLat(), viewModel.getLastLng(),
                        0f, viewModel.getLastAzimuthDeg(), Constants.STATUS_SOS);
                String msg = Constants.SOS_SOURCE_CRASH.equals(state.source)
                        ? getCurrentDisplayName() + " terdeteksi mengalami benturan keras (Simulasi)!"
                        : getCurrentDisplayName() + " menekan tombol darurat SOS (Simulasi)!";
                demoEngine.sendBroadcast("DARURAT SOS", msg);
            }
            if (!prefsManager.getEmergencyContactPhone().isEmpty()) {
                showEmergencyContactDispatchPrompt();
            }
        }
        lastObservedSosSent = state.sosSent;
    }

    private void applySosButtonVisual(boolean isSafeMode) {
        binding.btnManualSos.setText(isSafeMode ? R.string.btn_sos_safe : R.string.btn_sos);
        binding.btnManualSos.setIconResource(isSafeMode ? R.drawable.ic_shield : R.drawable.ic_warning);
        binding.btnManualSos.setBackgroundTintList(ContextCompat.getColorStateList(
                this, isSafeMode ? R.color.status_ok : R.color.status_sos));
    }

    private void showOrUpdateSosCountdownDialog(ConvoyServiceBus.SosState state) {
        if (isFinishing() || isDestroyed()) return;
        if (activeSosDialog == null || !activeSosDialog.isShowing()) {
            View dialogView = getLayoutInflater().inflate(R.layout.dialog_crash_countdown, null);
            tvSosDialogTitle = dialogView.findViewById(R.id.tvSosTitle);
            tvSosDialogNumber = dialogView.findViewById(R.id.tvCountdownNumber);
            tvSosDialogSubtitle = dialogView.findViewById(R.id.tvCountdown);
            Button btnCancel = dialogView.findViewById(R.id.btnCancelSos);
            Button btnCall112 = dialogView.findViewById(R.id.btnEmergencyCall112);
            Button btnNotifyContact = dialogView.findViewById(R.id.btnNotifyEmergencyContact);

            activeSosDialog = new MaterialAlertDialogBuilder(this)
                    .setView(dialogView)
                    .setCancelable(false)
                    .create();
            if (activeSosDialog.getWindow() != null) {
                activeSosDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }
            final String src = state.source;
            btnCancel.setOnClickListener(v -> cancelSosViaService(src));
            btnCall112.setOnClickListener(v -> dialEmergency112());
            btnNotifyContact.setOnClickListener(v -> sendEmergencySmsIntent());
            activeSosDialog.show();
        }
        if (tvSosDialogTitle != null) {
            tvSosDialogTitle.setText(Constants.SOS_SOURCE_CRASH.equals(state.source)
                    ? R.string.sos_title_crash : R.string.sos_title_manual);
        }
        if (tvSosDialogNumber != null) tvSosDialogNumber.setText(String.valueOf(state.remainingSeconds));
        if (tvSosDialogSubtitle != null) {
            tvSosDialogSubtitle.setText("Mengirim SOS ke rombongan dalam " + state.remainingSeconds + " detik…");
        }
    }

    private void dismissSosDialogSafely() {
        if (activeSosDialog != null && activeSosDialog.isShowing()) activeSosDialog.dismiss();
        activeSosDialog = null;
    }

    private void showFalseAlarmFeedbackDialog() {
        String[] reasons = {"HP terjatuh / terbentur", "Jalan berlubang parah", "Pengereman mendadak", "Lainnya"};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Pemicu Alarm Palsu")
                .setItems(reasons, (d, which) -> {
                    prefsManager.recordFalseAlarmFeedback();
                    showQuickNotice("Terima kasih! Sensitivitas sensor disesuaikan.");
                })
                .setNegativeButton("Lewati", null)
                .show();
    }

    private void showEmergencyContactDispatchPrompt() {
        String contactName = prefsManager.getEmergencyContactName();
        String label = contactName.isEmpty() ? prefsManager.getEmergencyContactPhone() : contactName;
        new MaterialAlertDialogBuilder(this)
                .setTitle("SOS Terkirim ke Rombongan")
                .setMessage("Kirim koordinat lokasimu ke kontak darurat (" + label + ") atau telepon 112?")
                .setPositiveButton("Kirim SMS Lokasi", (d, w) -> sendEmergencySmsIntent())
                .setNeutralButton("Telepon 112", (d, w) -> dialEmergency112())
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void dialEmergency112() {
        startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")));
    }

    private void sendEmergencySmsIntent() {
        String phone = prefsManager.getEmergencyContactPhone();
        if (phone.isEmpty()) {
            showQuickNotice("Atur Kontak Darurat dulu di menu Pengaturan.", 2600L);
            return;
        }
        String mapsLink = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f",
                viewModel.getLastLat(), viewModel.getLastLng());
        String msg = "DARURAT SOS dari KoncoDalan! " + getCurrentDisplayName()
                + " membutuhkan bantuan di lokasi: " + mapsLink;
        Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)));
        sms.putExtra("sms_body", msg);
        startActivity(sms);
    }

    // ==================== EXIT, HOST TAKEOVER, HAZARD & SIGN OUT ====================

    private void confirmTakeoverHost() {
        String room = viewModel.getActiveRoomCode();
        String uid = getCurrentUid();
        if (room == null || uid == null || viewModel.isSimulationMode()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle("Ambil Alih Peran Host?")
                .setMessage("Host asli terputus lebih dari 2 menit. Kamu dapat mengambil alih kontrol rute & akhiri konvoi.")
                .setPositiveButton("Ambil Alih Host", (d, w) -> {
                    roomManager.claimHostRole(room, uid);
                    roomManager.sendBroadcast(room, getCurrentDisplayName(),
                            "Saya mengambil alih peran Host karena Host sebelumnya terputus.");
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void confirmLeaveOrEndConvoy() {
        String room = viewModel.getActiveRoomCode();
        if (room == null) return;
        if (viewModel.isSimulationMode()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Keluar dari Lab Simulasi?")
                    .setMessage("Sandbox offline akan dihentikan dan kamu kembali ke peta utama.")
                    .setPositiveButton("Keluar Simulasi", (d, w) -> exitConvoyOrDemo(false))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
            return;
        }
        if (viewModel.isHost()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Akhiri Konvoi?")
                    .setMessage("Mengakhiri konvoi akan menutup room " + room + " untuk seluruh rombongan dan menyimpan riwayat.")
                    .setPositiveButton("Akhiri untuk Semua", (d, w) -> {
                        roomManager.sendBroadcast(room, "Host", "Konvoi telah diakhiri oleh Host.");
                        roomManager.updateRoomStatus(room, Constants.ROOM_FINISHED);
                        roomManager.cleanupFinishedRoomData(room);
                    })
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
        } else {
            boolean eligiblePartialSave = viewModel.getElapsedTripMinutes() >= 1L;
            MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                    .setTitle("Keluar dari Room?")
                    .setMessage("Kamu akan keluar dari room " + room + " dan kembali ke peta utama.");
            if (eligiblePartialSave) {
                b.setPositiveButton("Keluar & Simpan Riwayat", (d, w) -> exitConvoyOrDemo(true));
                b.setNeutralButton("Keluar Tanpa Simpan", (d, w) -> exitConvoyOrDemo(false));
            } else {
                b.setPositiveButton("Keluar Room", (d, w) -> exitConvoyOrDemo(false));
            }
            b.setNegativeButton("Tetap di Konvoi", null).show();
        }
    }

    private void exitConvoyOrDemo(boolean saveHistory) {
        String endedRoomCode = viewModel.getActiveRoomCode();
        if (endedRoomCode == null) return;
        boolean wasSim = viewModel.isSimulationMode();

        TripHistoryEntity savedSummary = null;
        if (saveHistory && !wasSim) {
            savedSummary = viewModel.buildTripHistoryEntity(endedRoomCode);
            savedSummary.vehicleType = getCurrentVehicleType();
            savedSummary.hazardCount = viewModel.getLatestHazards().size();
            String myUid = getCurrentUid();
            if (viewModel.isHost()) {
                savedSummary.role = "HOST";
            } else if (myUid != null && myUid.equals(viewModel.getSweeperUid())) {
                savedSummary.role = "SWEEPER";
            } else {
                savedSummary.role = "MEMBER";
            }
            final TripHistoryEntity toInsert = savedSummary;
            AppDatabase.databaseWriteExecutor.execute(() -> {
                long newId = AppDatabase.getInstance(this).tripHistoryDao().insert(toInsert);
                toInsert.id = (int) newId;
            });
        }

        if (wasSim) {
            demoEngine.stopSandbox();
        } else {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u != null) roomManager.leaveRoom(endedRoomCode, u.getUid());
            roomManager.detachAllListeners();
        }

        Intent stopSvc = new Intent(this, ConvoyForegroundService.class);
        stopSvc.setAction(ConvoyForegroundService.ACTION_STOP);
        startService(stopSvc);

        viewModel.clearSession();
        hostOfflineBannerActive = false;
        lastObservedSosSent = false;
        dismissSosDialogSafely();
        mapHelper.clearConvoyMarkers();
        mapHelper.setSweeperUid(null);
        binding.tvLogChat.setText("");
        binding.cardLogChat.setVisibility(View.GONE);
        applySosButtonVisual(false);
        updateTelemetryPill();

        showQuickNotice(wasSim ? "Lab Simulasi selesai"
                        : (saveHistory ? "Konvoi berakhir & riwayat disimpan" : "Keluar dari room"));

        if (savedSummary != null) {
            showTouringSummaryCard(savedSummary);
        }
    }

    private void showTouringSummaryCard(TripHistoryEntity trip) {
        View view = getLayoutInflater().inflate(R.layout.dialog_trip_summary, null);
        TextView tvBadge = view.findViewById(R.id.tvSummaryBadge);
        TextView tvDetails = view.findViewById(R.id.tvSummaryDetails);

        String badgeText = (trip.sosCount == 0)
                ? "Zero Accident (0 Insiden SOS)"
                : "Tercatat " + trip.sosCount + " Insiden SOS";
        tvBadge.setText(badgeText);

        String transits = (trip.transitSummary != null && !trip.transitSummary.isEmpty())
                ? trip.transitSummary : "Langsung tanpa transit";
        String detailText = String.format(Locale.getDefault(),
                "Room: %s\nTujuan: %s\nJarak Tempuh Aktual: %.1f km\nDurasi: %d menit\nKecepatan Rata-rata / Maks: %d / %d km/j\nJumlah Rider: %d orang\nTitik Singgah: %s",
                trip.roomCode, trip.destinationName, trip.totalDistanceKm,
                trip.durationMinutes, Math.round(trip.avgSpeedKmh), Math.round(trip.maxSpeedKmh),
                trip.memberCount, transits);
        tvDetails.setText(detailText);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setView(view).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        view.findViewById(R.id.btnShareSummary).setOnClickListener(v -> {
            dialog.dismiss();
            TripDebriefBottomSheet sheet = new TripDebriefBottomSheet();
            sheet.setTrip(trip);
            sheet.show(getSupportFragmentManager(), "TripDebriefSheet");
        });
        view.findViewById(R.id.btnCloseSummary).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void showHazardDialog() {
        String room = viewModel.getActiveRoomCode();
        if (room == null) return;
        final double reportLat = viewModel.getLastLat();
        final double reportLng = viewModel.getLastLng();
        final long reportTime = System.currentTimeMillis();

        HazardReportBottomSheet sheet = new HazardReportBottomSheet();
        sheet.setListener(hazardType -> {
            String uname = getCurrentDisplayName();
            Hazard hazard = new Hazard(null, hazardType, reportLat, reportLng, uname, reportTime);
            String msg = "Hati-hati rombongan belakang, ditandai " + hazardType + " di lokasi saya!";
            if (viewModel.isSimulationMode()) {
                demoEngine.addHazard(hazard);
                demoEngine.sendBroadcast(uname, msg);
            } else {
                roomManager.reportHazard(room, hazard);
                roomManager.sendBroadcast(room, uname, msg);
            }
            mapHelper.centerTo(reportLat, reportLng);
            showQuickNotice("Penanda " + hazardType + " dipasang di peta!");
        });
        sheet.show(getSupportFragmentManager(), "HazardReportSheet");
    }

    private void signOutGoogle() {
        if (viewModel.getActiveRoomCode() != null && !viewModel.isSimulationMode()) {
            exitConvoyOrDemo(false);
        }
        FirebaseAuth.getInstance().signOut();
        com.google.android.gms.auth.api.signin.GoogleSignInOptions gso =
                new com.google.android.gms.auth.api.signin.GoogleSignInOptions.Builder(
                        com.google.android.gms.auth.api.signin.GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestEmail()
                        .build();
        com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(this, gso).signOut();
        showQuickNotice("Berhasil keluar akun");
    }

    // ==================== DEEP LINK, PERMISSIONS & HELPERS ====================

    private void handleDeepLink(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data == null) return;
        boolean isCustomScheme = Constants.DEEP_LINK_SCHEME.equals(data.getScheme());
        boolean isAppLink = "https".equals(data.getScheme()) && "koncodalan.app".equals(data.getHost());
        if (isCustomScheme || isAppLink) {
            String rawCode = data.getQueryParameter("code");
            String normalized = RoomCodeUtil.normalize(rawCode);
            if (RoomCodeUtil.isValid(normalized)) {
                requireAuthThen(() -> openJoinConvoySheet(normalized));
            } else if (rawCode != null && !rawCode.trim().isEmpty()) {
                showQuickNotice("Kode undangan pada tautan tidak valid.");
            }
        }
    }

    private List<Member> sortMembersByDistanceFrom(List<Member> members, Member anchor) {
        List<Member> sorted = new ArrayList<>(members);
        if (anchor != null) {
            sorted.sort((a, b) -> Integer.compare(
                    distanceBetweenMembers(anchor, a),
                    distanceBetweenMembers(anchor, b)));
        }
        return sorted;
    }

    private int distanceBetweenMembers(Member a, Member b) {
        if (a == null || b == null) return 0;
        float[] d = new float[1];
        Location.distanceBetween(a.getLat(), a.getLng(), b.getLat(), b.getLng(), d);
        return Math.round(d[0]);
    }

    private String getCurrentUid() {
        if (viewModel.isSimulationMode()) return OfflineDemoEngine.DEMO_HOST_UID;
        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        return u != null ? u.getUid() : null;
    }

    private String getCurrentDisplayName() {
        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        return (u != null && u.getDisplayName() != null && !u.getDisplayName().isEmpty())
                ? u.getDisplayName() : "Pengendara";
    }

    private boolean hasForegroundLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationPermission() {
        if (!hasForegroundLocationPermission()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    REQ_LOCATION);
        }
    }

    private void requestConvoyPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        requestBackgroundLocationWithProminentDisclosure();
    }

    private void requestBackgroundLocationWithProminentDisclosure() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && hasForegroundLocationPermission()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.disclosure_bg_title)
                    .setMessage(R.string.disclosure_bg_body)
                    .setPositiveButton(R.string.disclosure_accept, (d, w) -> ActivityCompat.requestPermissions(
                            this,
                            new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},
                            REQ_BG_LOCATION))
                    .setNegativeButton(R.string.action_later, null)
                    .show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            if (hasForegroundLocationPermission()) {
                startMyLocationUpdates();
                String room = viewModel.getActiveRoomCode();
                String uid = getCurrentUid();
                if (room != null && uid != null) {
                    startConvoyService(room, uid, getCurrentDisplayName(), viewModel.isSimulationMode());
                }
            } else {
                showQuickNotice("Izin lokasi diperlukan agar posisi GPS tampil di peta.", 2600L);
            }
        } else if (requestCode == REQ_NOTIF) {
            requestBackgroundLocationWithProminentDisclosure();
        } else if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                showQuickNotice("Izin mikrofon aktif, silakan tahan tombol Bicara lagi.");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        binding.mapView.onResume();
        startMyLocationUpdates();
        lightSensorHelper.start();
        compassHelper.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        binding.mapView.onPause();
        stopMyLocationUpdates();
        lightSensorHelper.stop();
        compassHelper.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        dismissSosDialogSafely();
        roomManager.detachAllListeners();
        voicePttHelper.destroy();
        ttsManager.shutdown();
        demoEngine.stopSandbox();
    }
}
