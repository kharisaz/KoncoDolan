package com.koncodalan;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.controller.ConvoySessionController;
import com.koncodalan.controller.MainUiHost;
import com.koncodalan.controller.SearchAndNavigationController;
import com.koncodalan.controller.SosAndSensorController;
import com.koncodalan.controller.VoiceAndCopilotController;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.demo.OfflineDemoEngine;
import com.koncodalan.map.OsmMapHelper;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.ui.AuthBottomSheet;
import com.koncodalan.ui.HistoryActivity;
import com.koncodalan.ui.OnboardingBottomSheet;
import com.koncodalan.ui.ProfileBottomSheet;
import com.koncodalan.ui.SettingsBottomSheet;
import com.koncodalan.ui.TripDebriefBottomSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.util.CrashReporter;
import com.koncodalan.util.RoomCodeUtil;
import com.koncodalan.viewmodel.ConvoyViewModel;
import com.koncodalan.voice.TtsManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.osmdroid.util.GeoPoint;

/**
 * Shell Activity utama yang ramping: mengelola lifecycle Android, window insets,
 * navigasi 4 tab, izin runtime, deep link, dan menyatukan 4 controller modular.
 */
public class MainActivity extends AppCompatActivity implements MainUiHost {

    private static final int REQ_LOCATION = 101;
    private static final int REQ_NOTIF = 102;
    private static final int REQ_AUDIO = 104;

    private ActivityMainBinding binding;
    private ConvoyViewModel viewModel;
    private PreferencesManager prefsManager;

    private OsmMapHelper mapHelper;
    private RouteManager routeManager;
    private FirebaseRoomManager roomManager;
    private OfflineDemoEngine demoEngine;
    private TtsManager ttsManager;

    private SearchAndNavigationController searchNavController;
    private SosAndSensorController sosSensorController;
    private VoiceAndCopilotController voiceController;
    private ConvoySessionController convoyController;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable hideTopToastRunnable;
    private boolean hostOfflineBannerActive = false;
    private boolean followSimulationHost = true;
    private int activeTabIndex = 0; // 0=Peta, 1=Konvoi, 2=Riwayat, 3=Profil
    private TripHistoryEntity latestTabTrip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Terapkan tema (Terang/Gelap/Auto) ke SELURUH aplikasi sebelum UI dibuat
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                nightModeFor(new PreferencesManager(this).getMapThemeMode()));
        super.onCreate(savedInstanceState);
        CrashReporter.install(this);

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyResponsiveWindowInsets();

        viewModel = new ViewModelProvider(this).get(ConvoyViewModel.class);
        prefsManager = new PreferencesManager(this);
        viewModel.setLastLocation(prefsManager.getLastLat(), prefsManager.getLastLng());

        mapHelper = new OsmMapHelper(this, binding.mapView);
        mapHelper.centerTo(viewModel.getLastLat(), viewModel.getLastLng());

        routeManager = new RouteManager();
        roomManager = new FirebaseRoomManager();
        demoEngine = new OfflineDemoEngine(this);
        ttsManager = new TtsManager(this);

        searchNavController = new SearchAndNavigationController(this);
        sosSensorController = new SosAndSensorController(this);
        voiceController = new VoiceAndCopilotController(this);
        convoyController = new ConvoySessionController(
                this,
                (senderName, audioBase64) -> voiceController.playIncomingVoiceClip(senderName, audioBase64),
                () -> sosSensorController.notifyServiceRetryPendingSos()
        );

        mapHelper.setMemberClickListener(member -> convoyController.openRiderRosterSheet());
        mapHelper.setMapLongPressListener(searchNavController::handleMapLongPressDropPin);
        mapHelper.setUserMapDragListener(() -> followSimulationHost = false);

        sosSensorController.init();
        voiceController.init();

        wireCoreViews();
        searchNavController.wireViews();
        voiceController.wireViews();
        convoyController.wireViews();

        setupObservers();
        setupBackNavigation();
        applySavedMapThemeMode();
        convoyController.restoreActiveConvoySessionIfRunning();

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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (voiceController != null && voiceController.handleHardwareKeyDown(keyCode)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void applyResponsiveWindowInsets() {
        final int padH = Math.round(12 * getResources().getDisplayMetrics().density);
        final int basePad = Math.round(12 * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets sys = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            boolean isLandscapeLayout = (binding.layoutConvoyTabPage == null);
            if (isLandscapeLayout) {
                binding.overlayTop.setPadding(
                        sys.left + padH, sys.top + basePad,
                        sys.right + padH, sys.bottom + basePad);
            } else {
                float density = getResources().getDisplayMetrics().density;
                int edge = Math.round(16 * density);
                binding.overlayTop.setPadding(edge, sys.top + Math.round(8 * density), edge, 0);
                binding.overlayBottom.setPadding(edge, 0, edge, sys.bottom + edge);
                int tabTop = sys.top + basePad;
                int tabBottom = sys.bottom + Math.round(108 * getResources().getDisplayMetrics().density);
                if (binding.layoutConvoyTabPage != null) {
                    binding.layoutConvoyTabPage.setPadding(0, tabTop, 0, tabBottom);
                }
                if (binding.layoutHistoryTabPage != null) {
                    binding.layoutHistoryTabPage.setPadding(0, tabTop, 0, tabBottom);
                }
                if (binding.layoutProfileTabPage != null) {
                    binding.layoutProfileTabPage.setPadding(0, tabTop, 0, tabBottom);
                }
            }
            return windowInsets;
        });
    }

    private void showOnboarding() {
        if (isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
        OnboardingBottomSheet sheet = new OnboardingBottomSheet();
        sheet.setListener(() -> {
            prefsManager.setOnboardingDone(true);
            requestLocationPermission();
        });
        sheet.show(getSupportFragmentManager(), "OnboardingSheet");
    }

    private void wireCoreViews() {
        binding.btnSettings.setOnClickListener(v -> openSettingsSheet());
        if (binding.navTabPeta != null) binding.navTabPeta.setOnClickListener(v -> switchMainTab(0));
        if (binding.navTabKonvoi != null) binding.navTabKonvoi.setOnClickListener(v -> switchMainTab(1));
        binding.btnHistory.setOnClickListener(v -> {
            if (binding.layoutHistoryTabPage != null) switchMainTab(2);
            else startActivity(new Intent(this, HistoryActivity.class));
        });
        binding.btnAccount.setOnClickListener(v -> {
            if (binding.layoutProfileTabPage != null) switchMainTab(3);
            else openProfileSheet();
        });

        if (binding.cardTabLastConvoy != null) {
            binding.cardTabLastConvoy.setOnClickListener(v -> openDebriefForLatestTrip("TripDebriefLast"));
        }
        if (binding.btnTabOpenFullHistory != null) {
            binding.btnTabOpenFullHistory.setOnClickListener(v -> startActivity(new Intent(this, HistoryActivity.class)));
        }
        if (binding.btnTabOpenStoryCard != null) {
            binding.btnTabOpenStoryCard.setOnClickListener(v -> openDebriefForLatestTrip("TripDebriefStory"));
        }
        if (binding.cardTabAccount != null) binding.cardTabAccount.setOnClickListener(v -> openProfileSheet());
        if (binding.cardTabSensors != null) binding.cardTabSensors.setOnClickListener(v -> sosSensorController.openSensorDashboardSheet());


        binding.cardTelemetry.setOnClickListener(v -> sosSensorController.openSensorDashboardSheet());
        binding.btnZoomIn.setOnClickListener(v -> mapHelper.zoomIn());
        binding.btnZoomOut.setOnClickListener(v -> mapHelper.zoomOut());
        binding.fabToggleMapTheme.setOnClickListener(v -> cycleMapThemeMode());
        binding.fabRecenter.setOnClickListener(v -> {
            followSimulationHost = true;
            mapHelper.clearCatchUpRoute();
            mapHelper.centerToWithZoom(viewModel.getLastLat(), viewModel.getLastLng(), 16.5);
        });
    }


    private void openDebriefForLatestTrip(String tag) {
        if (latestTabTrip == null || isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
        TripDebriefBottomSheet debrief = new TripDebriefBottomSheet();
        debrief.setTrip(latestTabTrip);
        debrief.show(getSupportFragmentManager(), tag);
    }

    // ==================== STATE OBSERVERS ====================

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

        viewModel.getNextTurnDistance().observe(this, dist -> {
            if (binding.tvNextTurnDist != null) {
                boolean has = dist != null && !dist.isEmpty();
                binding.tvNextTurnDist.setVisibility(has ? View.VISIBLE : View.GONE);
                if (has) binding.tvNextTurnDist.setText(dist);
            }
        });

        viewModel.getNextTurnAfterInstruction().observe(this, after -> {
            if (binding.cardNextTurnAfter != null && binding.tvNextTurnAfter != null) {
                ConvoyViewModel.BottomUiMode mode = viewModel.getCurrentUiMode();
                boolean show = after != null && !after.isEmpty()
                        && mode == ConvoyViewModel.BottomUiMode.SOLO_NAV;
                binding.cardNextTurnAfter.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) binding.tvNextTurnAfter.setText(after);
            }
        });

        viewModel.getDrivingModeActive().observe(this, driving -> {
            if (viewModel.getActiveRoomCode() == null
                    || !Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus())) return;
            applyDrivingFocusVisibility(Boolean.TRUE.equals(driving));
        });

        viewModel.getGapSummary().observe(this, summary -> {
            if (summary == null || viewModel.getActiveRoomCode() == null) return;
            boolean compact = binding.cockpitShortcuts != null;
            binding.tvGapMeter.setText(compact ? String.valueOf(viewModel.getLatestMembers().size()) : summary.text);
            binding.cardGapMeter.setContentDescription("Rombongan dan singgah. " + summary.text);
            int bgColorRes = summary.severity == ConvoyViewModel.GapSummary.SEVERITY_SOS
                    ? R.color.status_sos
                    : (summary.severity == ConvoyViewModel.GapSummary.SEVERITY_WARNING
                    ? R.color.status_warning : R.color.cockpit_pill_bg);
            binding.cardGapMeter.setCardBackgroundColor(ContextCompat.getColor(this, bgColorRes));
            hostOfflineBannerActive = summary.hostOfflineLong;
            convoyController.updateLaggingActionBanner(summary);
            renderStatusBanner();
        });

        ConvoyServiceBus.getSosState().observe(this, sosSensorController::handleSosStateUpdate);
        ConvoyServiceBus.getTelemetry().observe(this, tel -> updateTelemetryPill());
    }

    private void applyDrivingFocusVisibility(boolean isFocus) {
        binding.layoutConvoyTools.setVisibility(isFocus ? View.GONE : View.VISIBLE);
        if (binding.layoutDrivingFocusDock != null) {
            binding.layoutDrivingFocusDock.setVisibility(isFocus ? View.VISIBLE : View.GONE);
            binding.btnExpandFocusTools.setVisibility(View.GONE);
        } else {
            binding.btnExpandFocusTools.setVisibility(isFocus ? View.VISIBLE : View.GONE);
        }
        if (isFocus) {
            binding.cardLogChat.setVisibility(View.GONE);
        }
    }

    private void renderUiMode(ConvoyViewModel.BottomUiMode mode) {
        if (mode == null) mode = ConvoyViewModel.BottomUiMode.REGULAR;
        if (mode != ConvoyViewModel.BottomUiMode.REGULAR && activeTabIndex != 0) {
            switchMainTab(0);
        }

        boolean isRegular = (mode == ConvoyViewModel.BottomUiMode.REGULAR);
        boolean isRegularOrPreview = (isRegular
                || mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW
                || mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW);
        binding.layoutSearchBar.setVisibility(isRegularOrPreview ? View.VISIBLE : View.GONE);
        binding.layoutQuickPoi.setVisibility(isRegular ? View.VISIBLE : View.GONE);

        boolean isSoloNav = (mode == ConvoyViewModel.BottomUiMode.SOLO_NAV);
        boolean inConvoy = (mode == ConvoyViewModel.BottomUiMode.CONVOY);
        // Screen 7: Cockpit 2-col telemetry saat konvoi aktif; Screen 8: Kotak 70x70dp speedometer + speaker saat Solo Nav
        if (binding.soloMapControlSpacer != null) {
            binding.soloMapControlSpacer.setVisibility(inConvoy ? View.GONE : View.VISIBLE);
        }
        binding.cardTelemetry.setVisibility(inConvoy ? View.VISIBLE : View.GONE);
        if (binding.cardSoloSpeedBadge != null) {
            binding.cardSoloSpeedBadge.setVisibility(isSoloNav ? View.VISIBLE : View.GONE);
        }
        if (binding.fabSoloReplayVoice != null) {
            binding.fabSoloReplayVoice.setVisibility(isSoloNav ? View.VISIBLE : View.GONE);
        }
        binding.cardZoomControls.setVisibility(activeTabIndex == 0 ? View.VISIBLE : View.GONE);

        binding.layoutRegularDock.setVisibility(isRegular ? View.VISIBLE : View.GONE);
        binding.cardPlacePreview.setVisibility(mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW ? View.VISIBLE : View.GONE);
        binding.cardRoutePreview.setVisibility(mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW ? View.VISIBLE : View.GONE);
        binding.cardSoloNavHud.setVisibility(isSoloNav ? View.VISIBLE : View.GONE);
        binding.layoutConvoyHud.setVisibility(inConvoy ? View.VISIBLE : View.GONE);

        if (!inConvoy && binding.cockpitShortcuts != null) binding.cockpitShortcuts.setVisibility(View.GONE);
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

    @Override
    public void renderConvoyStage() {
        boolean isActive = Constants.ROOM_ACTIVE.equals(viewModel.getCurrentRoomStatus());
        if (binding.cardNextTurnAfter != null) binding.cardNextTurnAfter.setVisibility(View.GONE);
        if (binding.cockpitShortcuts != null) binding.cockpitShortcuts.setVisibility(isActive ? View.VISIBLE : View.GONE);
        binding.layoutConvoyLobby.setVisibility(isActive ? View.GONE : View.VISIBLE);
        binding.layoutConvoyDriving.setVisibility(isActive ? View.VISIBLE : View.GONE);

        if (!isActive) {
            binding.tvLobbyRoomCode.setText(viewModel.getActiveRoomCode());
            int count = Math.max(1, viewModel.getLatestMembers().size());
            String dest = viewModel.hasDestination() ? viewModel.getDestName() : "Memuat tujuan…";
            String veh = "MOBIL".equalsIgnoreCase(getCurrentVehicleType()) ? "Mobil" : "Motor";
            int sep = Math.round(viewModel.getConvoyMonitor().getSeparationThresholdMeters());
            binding.tvLobbyMeta.setText("Tujuan: " + dest + " • " + veh + " • pisah " + sep + " m");
            if (binding.tvLobbyHostBadge != null) {
                binding.tvLobbyHostBadge.setVisibility(viewModel.isHost() ? View.VISIBLE : View.GONE);
            }
            renderLobbyMembersList();
            binding.btnHostStartConvoy.setVisibility(viewModel.isHost() ? View.VISIBLE : View.GONE);
            binding.tvWaitingHostInfo.setVisibility(viewModel.isHost() ? View.GONE : View.VISIBLE);
            binding.btnShareRoom.setVisibility(viewModel.isSimulationMode() ? View.GONE : View.VISIBLE);
            binding.btnCopyRoomCode.setVisibility(viewModel.isSimulationMode() ? View.GONE : View.VISIBLE);
            binding.cardNextTurn.setVisibility(View.GONE);
            if (binding.cardNextTurnAfter != null) binding.cardNextTurnAfter.setVisibility(View.GONE);
        } else {
            String turn = viewModel.getNextTurnInstruction().getValue();
            binding.cardNextTurn.setVisibility(turn != null && !turn.isEmpty() ? View.VISIBLE : View.GONE);
            applyDrivingFocusVisibility(Boolean.TRUE.equals(viewModel.getDrivingModeActive().getValue()));
        }
    }

    @Override
    public void renderStatusBanner() {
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
            binding.cardStatusBanner.setOnClickListener(v -> convoyController.confirmTakeoverHost());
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
                    convoyController.confirmLeaveOrEndConvoy();
                } else if (mode == ConvoyViewModel.BottomUiMode.SOLO_NAV) {
                    searchNavController.stopSoloNavigation();
                } else if (mode == ConvoyViewModel.BottomUiMode.PLACE_PREVIEW
                        || mode == ConvoyViewModel.BottomUiMode.ROUTE_PREVIEW) {
                    searchNavController.cancelPlaceAndRoutePreview();
                } else if (activeTabIndex != 0) {
                    switchMainTab(0);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    // ==================== 4-TAB NAVIGATION & PROFILE/HISTORY TABS ====================

    private void switchMainTab(int tabIndex) {
        activeTabIndex = tabIndex;
        boolean onMap = (tabIndex == 0);
        if (binding.layoutConvoyTabPage != null) binding.layoutConvoyTabPage.setVisibility(tabIndex == 1 ? View.VISIBLE : View.GONE);
        if (binding.layoutHistoryTabPage != null) binding.layoutHistoryTabPage.setVisibility(tabIndex == 2 ? View.VISIBLE : View.GONE);
        if (binding.layoutProfileTabPage != null) binding.layoutProfileTabPage.setVisibility(tabIndex == 3 ? View.VISIBLE : View.GONE);
        binding.overlayTop.setVisibility(onMap ? View.VISIBLE : View.GONE);
        binding.cardZoomControls.setVisibility(onMap ? View.VISIBLE : View.GONE);
        binding.fabToggleMapTheme.setVisibility(onMap ? View.VISIBLE : View.GONE);
        binding.fabRecenter.setVisibility(onMap ? View.VISIBLE : View.GONE);

        int activeColor = ContextCompat.getColor(this, R.color.primary);
        int inactiveColor = ContextCompat.getColor(this, R.color.text_secondary);

        if (binding.navTabPeta != null) {
            binding.navTabPeta.setBackgroundResource(tabIndex == 0 ? R.drawable.bg_nav_tab_active : 0);
            if (binding.ivNavPeta != null) binding.ivNavPeta.setColorFilter(tabIndex == 0 ? activeColor : inactiveColor);
            if (binding.tvNavPeta != null) binding.tvNavPeta.setTextColor(tabIndex == 0 ? activeColor : inactiveColor);
        }
        if (binding.navTabKonvoi != null) {
            binding.navTabKonvoi.setBackgroundResource(tabIndex == 1 ? R.drawable.bg_nav_tab_active : 0);
            if (binding.ivNavKonvoi != null) binding.ivNavKonvoi.setColorFilter(tabIndex == 1 ? activeColor : inactiveColor);
            if (binding.tvNavKonvoi != null) binding.tvNavKonvoi.setTextColor(tabIndex == 1 ? activeColor : inactiveColor);
        }
        if (binding.ivNavHistory != null && binding.tvNavHistory != null) {
            binding.btnHistory.setBackgroundResource(tabIndex == 2 ? R.drawable.bg_nav_tab_active : 0);
            binding.ivNavHistory.setColorFilter(tabIndex == 2 ? activeColor : inactiveColor);
            binding.tvNavHistory.setTextColor(tabIndex == 2 ? activeColor : inactiveColor);
        }
        if (binding.ivNavProfile != null && binding.tvNavProfile != null) {
            binding.btnAccount.setBackgroundResource(tabIndex == 3 ? R.drawable.bg_nav_tab_active : 0);
            binding.ivNavProfile.setColorFilter(tabIndex == 3 ? activeColor : inactiveColor);
            binding.tvNavProfile.setTextColor(tabIndex == 3 ? activeColor : inactiveColor);
        }

        if (tabIndex == 1 || tabIndex == 2) refreshTabsFromRoomDb();
        else if (tabIndex == 3) refreshProfileTabUi();
    }

    @Override
    public void refreshProfileTabUi() {
        if (binding.layoutProfileTabPage == null) return;
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            String name = (user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty())
                    ? user.getDisplayName().trim() : "Pengendara";
            if (binding.tvTabProfileName != null) binding.tvTabProfileName.setText(name);
            if (binding.tvTabProfileEmail != null) {
                binding.tvTabProfileEmail.setText(user.getEmail() != null ? user.getEmail() : "Akun Google terhubung");
            }
            if (binding.tvTabProfileInitials != null) {
                String[] parts = name.trim().split("\\s+");
                String init = parts.length >= 2
                        ? ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.US)
                        : name.substring(0, Math.min(2, name.length())).toUpperCase(Locale.US);
                binding.tvTabProfileInitials.setText(init);
            }
        } else {
            if (binding.tvTabProfileName != null) binding.tvTabProfileName.setText("Pengguna Tamu");
            if (binding.tvTabProfileEmail != null) binding.tvTabProfileEmail.setText("Ketuk untuk masuk dengan Google");
            if (binding.tvTabProfileInitials != null) binding.tvTabProfileInitials.setText("KD");
        }
        updateProfileSensorCards();
    }


    private void renderLobbyMembersList() {
        if (binding.layoutLobbyMembersSection == null || binding.layoutLobbyMembers == null) return;
        List<Member> members = viewModel.getLatestMembers();
        if (members.isEmpty()) {
            binding.layoutLobbyMembersSection.setVisibility(View.GONE);
            return;
        }
        binding.layoutLobbyMembersSection.setVisibility(View.VISIBLE);
        if (binding.tvLobbyMembersHeader != null) {
            binding.tvLobbyMembersHeader.setText("Anggota (" + members.size() + ")");
        }
        binding.layoutLobbyMembers.removeAllViews();
        String myUid = getCurrentUid();
        long now = viewModel.isSimulationMode() ? System.currentTimeMillis() : FirebaseRoomManager.currentServerTimeMs();
        int limit = Math.min(members.size(), 4);
        for (int i = 0; i < limit; i++) {
            Member m = members.get(i);
            boolean isStale = com.koncodalan.sensor.ConvoyMonitor.isStaleMember(m, now);
            boolean isRoomHost = viewModel.getRoomHostUid() != null && viewModel.getRoomHostUid().equals(m.getUid());
            boolean isSweeper = viewModel.getSweeperUid() != null && viewModel.getSweeperUid().equals(m.getUid());
            boolean isMe = myUid != null && myUid.equals(m.getUid());

            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, 8, 0, 8);

            TextView av = new TextView(this);
            android.widget.LinearLayout.LayoutParams avLp = new android.widget.LinearLayout.LayoutParams(68, 68);
            avLp.setMarginEnd(20);
            av.setLayoutParams(avLp);
            av.setGravity(android.view.Gravity.CENTER);
            av.setBackgroundResource(R.drawable.bg_circle_primary);
            int avTint = isStale ? R.color.status_offline : (isSweeper ? R.color.status_sweeper : R.color.status_ok);
            av.setBackgroundTintList(ContextCompat.getColorStateList(this, avTint));
            String name = m.getName() != null && !m.getName().isEmpty() ? m.getName() : "Rider";
            av.setText(name.substring(0, 1).toUpperCase(Locale.US));
            av.setTextColor(ContextCompat.getColor(this, R.color.white));
            av.setTextSize(13f);
            av.setTypeface(null, android.graphics.Typeface.BOLD);

            android.widget.LinearLayout col = new android.widget.LinearLayout(this);
            col.setOrientation(android.widget.LinearLayout.VERTICAL);
            col.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvName = new TextView(this);
            tvName.setText(isMe ? (name + " (kamu)") : name);
            tvName.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            tvName.setTextSize(13f);
            tvName.setTypeface(null, android.graphics.Typeface.BOLD);

            String veh = "MOBIL".equalsIgnoreCase(m.getVehicleType()) ? "Mobil" : "Motor";
            String role = isRoomHost ? " • Host" : (isSweeper ? " • Sweeper" : "");
            TextView tvRole = new TextView(this);
            tvRole.setText(veh + role);
            tvRole.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            tvRole.setTextSize(11f);
            col.addView(tvName);
            col.addView(tvRole);

            TextView badge = new TextView(this);
            badge.setBackgroundResource(R.drawable.bg_pill_badge);
            int bgRes = isStale ? R.color.status_offline_container
                    : (isSweeper ? R.color.status_sweeper_container : R.color.status_ok_container);
            int txtRes = isStale ? R.color.status_offline
                    : (isSweeper ? R.color.status_sweeper : R.color.status_ok);
            badge.setBackgroundTintList(ContextCompat.getColorStateList(this, bgRes));
            badge.setTextColor(ContextCompat.getColor(this, txtRes));
            badge.setPadding(20, 6, 20, 6);
            badge.setTextSize(10.5f);
            badge.setTypeface(null, android.graphics.Typeface.BOLD);
            badge.setText(isStale ? "Offline" : "Siap");

            row.addView(av);
            row.addView(col);
            row.addView(badge);
            binding.layoutLobbyMembers.addView(row);
        }
    }

    private void updateProfileSensorCards() {
        if (binding.tvTabSensorGps == null) return;
        int spd = Math.round(viewModel.getLastSpeedKmh());
        int deg = ((Math.round(viewModel.getLastAzimuthDeg()) % 360) + 360) % 360;
        float acc = viewModel.getLastGpsAccuracyMeters();
        binding.tvTabSensorGps.setText(acc > 0f
                ? String.format(Locale.getDefault(), "±%.1f m • %d km/j", acc, spd)
                : (spd + " km/j • GPS Aktif"));
        if (binding.tvTabSensorCrash != null) {
            float thresh = 3.0f + Math.min(0.8f, prefsManager.getFalseAlarmCount() * 0.2f);
            binding.tvTabSensorCrash.setText(String.format(Locale.getDefault(), "%.1fG • Siaga", thresh));
        }
        if (binding.tvTabSensorCompass != null) binding.tvTabSensorCompass.setText(deg + "° " + cardinalFull(deg));
        if (binding.tvTabSensorLight != null) {
            float lux = sosSensorController != null ? sosSensorController.getLastLux() : -1f;
            if (lux >= 0f) {
                String modeStr = lux < 25f ? "Malam" : "Siang";
                binding.tvTabSensorLight.setText(String.format(Locale.getDefault(), "%.0f lux • %s", lux, modeStr));
            } else {
                binding.tvTabSensorLight.setText("Sensor Cahaya Siap");
            }
        }
    }

    private void refreshTabsFromRoomDb() {
        AppDatabase.databaseWriteExecutor.execute(() -> {
            List<TripHistoryEntity> trips = AppDatabase.getInstance(this).tripHistoryDao().getAllTrips();
            runOnUiThread(() -> {
                if (isUiDestroyed()) return;
                if (trips == null || trips.isEmpty()) {
                    latestTabTrip = null;
                    if (binding.cardTabLastConvoy != null) binding.cardTabLastConvoy.setVisibility(View.GONE);
                    if (binding.cardTabHistoryEmpty != null) binding.cardTabHistoryEmpty.setVisibility(View.VISIBLE);
                    if (binding.cardTabLatestTrip != null) binding.cardTabLatestTrip.setVisibility(View.GONE);
                    if (binding.tvTabEarlierHeader != null) binding.tvTabEarlierHeader.setVisibility(View.GONE);
                    if (binding.layoutTabEarlierTrips != null) binding.layoutTabEarlierTrips.removeAllViews();
                    return;
                }

                TripHistoryEntity latest = trips.get(0);
                latestTabTrip = latest;
                SimpleDateFormat df = new SimpleDateFormat("dd MMM yyyy", Locale.getDefault());
                String dest = latest.destinationName != null ? latest.destinationName : "Tujuan Konvoi";
                String veh = "MOBIL".equalsIgnoreCase(latest.vehicleType) ? "Mobil" : "Motor";
                String dateStr = df.format(new Date(latest.timestamp > 0 ? latest.timestamp : System.currentTimeMillis()));

                if (binding.cardTabLastConvoy != null) {
                    binding.cardTabLastConvoy.setVisibility(View.VISIBLE);
                    if (binding.tvTabLastConvoyTitle != null) binding.tvTabLastConvoyTitle.setText(dest);
                    if (binding.tvTabLastConvoyMeta != null) {
                        binding.tvTabLastConvoyMeta.setText(String.format(Locale.getDefault(),
                                "%s • %.1f km • %d anggota", dateStr, latest.totalDistanceKm, Math.max(1, latest.memberCount)));
                    }
                }

                if (binding.cardTabHistoryEmpty != null) binding.cardTabHistoryEmpty.setVisibility(View.GONE);
                if (binding.cardTabLatestTrip != null) binding.cardTabLatestTrip.setVisibility(View.VISIBLE);
                if (binding.tvTabTripDest != null) binding.tvTabTripDest.setText(dest);
                if (binding.tvTabTripMeta != null) binding.tvTabTripMeta.setText(dateStr + "\n" + Math.max(1, latest.memberCount) + " pengendara · " + veh);
                if (binding.tvTabTripDist != null) binding.tvTabTripDist.setText(String.format(Locale.getDefault(), "%.1f km", latest.totalDistanceKm));
                if (binding.tvTabTripDur != null) binding.tvTabTripDur.setText(Math.max(1L, latest.durationMinutes) + " mnt");
                if (binding.tvTabTripAvg != null) binding.tvTabTripAvg.setText(Math.round(latest.avgSpeedKmh) + " km/j");
                if (binding.tvTabTripMax != null) binding.tvTabTripMax.setText(Math.round(latest.maxSpeedKmh) + " km/j");
                if (binding.tvTabTripSos != null) binding.tvTabTripSos.setText(latest.sosCount > 0 ? (latest.sosCount + " SOS") : "0 SOS");
                if (binding.tvTabTripHazards != null) binding.tvTabTripHazards.setText(latest.hazardCount + " Hambatan");
                if (binding.tvTabTripStops != null) {
                    boolean hasStops = latest.transitSummary != null && !latest.transitSummary.trim().isEmpty();
                    binding.tvTabTripStops.setText(hasStops ? "Dengan Singgah" : "Langsung");
                }
                if (binding.tvTabTripAiNote != null) {
                    String note = "Perjalanan menuju " + dest + ". "
                            + (latest.transitSummary == null || latest.transitSummary.trim().isEmpty()
                            ? "Tidak ada titik singgah tercatat." : "Singgah di " + latest.transitSummary + ".");
                    binding.tvTabTripAiNote.setText(note);
                }

                if (binding.layoutTabEarlierTrips != null) {
                    binding.layoutTabEarlierTrips.removeAllViews();
                    int limit = Math.min(trips.size(), 5);
                    if (binding.tvTabEarlierHeader != null) {
                        binding.tvTabEarlierHeader.setVisibility(limit > 1 ? View.VISIBLE : View.GONE);
                    }
                    for (int i = 1; i < limit; i++) {
                        TripHistoryEntity t = trips.get(i);
                        View row = getLayoutInflater().inflate(R.layout.item_trip_history, binding.layoutTabEarlierTrips, false);
                        ((TextView) row.findViewById(R.id.tvHistoryDestination)).setText(
                                t.destinationName != null ? t.destinationName : "Perjalanan");
                        ((TextView) row.findViewById(R.id.tvHistoryRoomBadge)).setText(
                                t.roomCode != null ? t.roomCode : "SOLO");
                        ((TextView) row.findViewById(R.id.tvHistoryMeta)).setText(String.format(Locale.getDefault(),
                                "Jarak: %.1f km\nDurasi: %d mnt\nRombongan: %d pengendara", t.totalDistanceKm, Math.max(1L, t.durationMinutes), Math.max(1, t.memberCount)));
                        ((TextView) row.findViewById(R.id.tvHistoryDate)).setText(
                                df.format(new Date(t.timestamp > 0 ? t.timestamp : System.currentTimeMillis())));
                        row.setOnClickListener(v -> {
                            TripDebriefBottomSheet debrief = new TripDebriefBottomSheet();
                            debrief.setTrip(t);
                            debrief.show(getSupportFragmentManager(), "TripDebriefTab");
                        });
                        binding.layoutTabEarlierTrips.addView(row);
                    }
                }
            });
        });
    }

    // ==================== TELEMETRY, THEME, PROFILE, SETTINGS, AUTH ====================

    @Override
    public void updateTelemetryPill() {
        int spd = Math.round(viewModel.getLastSpeedKmh());
        int deg = ((Math.round(viewModel.getLastAzimuthDeg()) % 360) + 360) % 360;
        if (binding.tvSoloSpeedNum != null) {
            binding.tvSoloSpeedNum.setText(String.valueOf(spd));
        }
        if (binding.tvSpeedBig != null) {
            binding.tvSpeedBig.setText(String.valueOf(spd));
        }

        if (viewModel.getActiveRoomCode() != null) {
            long etaMin = Math.max(1L, Math.round(viewModel.getLastRouteDurationMin()));
            SimpleDateFormat hhmm = new SimpleDateFormat("HH.mm", Locale.getDefault());
            String etaClock = viewModel.getLastRouteDurationMin() > 0
                    ? ("Tiba " + hhmm.format(new Date(System.currentTimeMillis() + etaMin * 60_000L)))
                    : (deg + "° " + cardinalShort(deg));
            binding.tvSpeedPrimary.setText(binding.tvSpeedBig != null ? etaClock : (spd + " km/j  •  " + etaClock));
            int membersCount = Math.max(1, viewModel.getLatestMembers().size());
            binding.tvTelemetry.setText(String.format(Locale.getDefault(),
                    "Sisa %.1f km • %d anggota",
                    viewModel.getLastRouteDistanceKm(), membersCount));
        } else if (viewModel.getLastRouteDistanceKm() > 0.0) {
            binding.tvSpeedPrimary.setText(spd + " km/j  •  " + deg + "° " + cardinalShort(deg));
            binding.tvTelemetry.setText(String.format(Locale.getDefault(),
                    "%.1f km  •  %d mnt  •  %s",
                    viewModel.getLastRouteDistanceKm(),
                    Math.max(1, Math.round(viewModel.getLastRouteDurationMin())),
                    cardinalFull(deg)));
        } else {
            binding.tvSpeedPrimary.setText(spd + " km/j  •  " + deg + "° " + cardinalShort(deg));
            binding.tvTelemetry.setText(cardinalFull(deg) + " • Sensor aktif");
        }
        updateProfileSensorCards();
    }

    private String cardinalShort(int deg) {
        String[] dirs = {"U", "TL", "T", "TG", "S", "BD", "B", "BL"};
        return dirs[(int) Math.round(((double) deg % 360) / 45.0) % 8];
    }

    private String cardinalFull(int deg) {
        String[] dirs = {"Utara", "Timur Laut", "Timur", "Tenggara", "Selatan", "Barat Daya", "Barat", "Barat Laut"};
        return dirs[(int) Math.round(((double) deg % 360) / 45.0) % 8];
    }

    private static int nightModeFor(int themeMode) {
        if (themeMode == PreferencesManager.THEME_DARK) {
            return androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;
        }
        if (themeMode == PreferencesManager.THEME_LIGHT) {
            return androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;
        }
        return androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    private void applySavedMapThemeMode() {
        int mode = prefsManager.getMapThemeMode();
        // Tema aplikasi menyeluruh (otomatis me-recreate Activity hanya jika mode berubah)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(nightModeFor(mode));
        if (mode == PreferencesManager.THEME_DARK) {
            mapHelper.setDarkMode(true);
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_dark_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.primary));
        } else if (mode == PreferencesManager.THEME_LIGHT) {
            mapHelper.setDarkMode(false);
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_light_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.accent));
        } else {
            mapHelper.setDarkMode(sosSensorController != null && sosSensorController.isLightDark());
            binding.fabToggleMapTheme.setIconResource(R.drawable.ic_auto_mode);
            binding.fabToggleMapTheme.setIconTint(ContextCompat.getColorStateList(this, R.color.primary));
        }
    }

    private void cycleMapThemeMode() {
        int next = (prefsManager.getMapThemeMode() + 1) % 3;
        prefsManager.setMapThemeMode(next);
        applySavedMapThemeMode();
        String label = next == PreferencesManager.THEME_AUTO ? "Tema: Otomatis (ikuti sistem)"
                : (next == PreferencesManager.THEME_DARK ? "Tema: Mode Gelap" : "Tema: Mode Terang");
        showQuickNotice(label, 1200L);
    }

    private void openProfileSheet() {
        if (isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
        ProfileBottomSheet sheet = new ProfileBottomSheet();
        sheet.setListener(new ProfileBottomSheet.ProfileListener() {
            @Override
            public void onSignInRequested() {
                if (isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
                AuthBottomSheet auth = new AuthBottomSheet();
                auth.setAuthSuccessListener(() -> {
                    refreshProfileTabUi();
                    showQuickNotice("Selamat datang di KoncoDalan!");
                });
                auth.show(getSupportFragmentManager(), "AuthSheet");
            }
            @Override public void onSignOutRequested() { signOutGoogle(); refreshProfileTabUi(); }
            @Override public void onOpenHistoryRequested() { startActivity(new Intent(MainActivity.this, HistoryActivity.class)); }
            @Override public void onOpenSensorsRequested() { sosSensorController.openSensorDashboardSheet(); }
            @Override public void onOpenSettingsRequested() { openSettingsSheet(); }
        });
        sheet.show(getSupportFragmentManager(), "ProfileSheet");
    }

    private void openSettingsSheet() {
        if (isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
        SettingsBottomSheet sheet = new SettingsBottomSheet();
        sheet.setListener(new SettingsBottomSheet.SettingsListener() {
            @Override
            public void onSeparationThresholdChanged(float meters) {
                viewModel.getConvoyMonitor().setSeparationThresholdMeters(meters);
                if (viewModel.getActiveRoomCode() != null && viewModel.isHost() && !viewModel.isSimulationMode()) {
                    roomManager.updateSeparationThreshold(viewModel.getActiveRoomCode(), meters);
                }
            }
            @Override public void onMapThemeModeChanged(int themeMode) { applySavedMapThemeMode(); }
            @Override public void onLaunchSimulationLab() { convoyController.enterSimulationMode(); }
            @Override public void onCrashCalibrationReset() { sosSensorController.notifyServiceReloadCalibration(); }
        });
        sheet.show(getSupportFragmentManager(), "SettingsSheet");
    }

    @Override
    public void requireAuthThen(Runnable action) {
        if (viewModel.isSimulationMode()) {
            convoyController.exitConvoyOrDemo(false);
        }
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            if (isUiDestroyed() || getSupportFragmentManager().isStateSaved()) return;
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

    private void signOutGoogle() {
        if (viewModel.getActiveRoomCode() != null && !viewModel.isSimulationMode()) {
            convoyController.exitConvoyOrDemo(false);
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

    // ==================== DEEP LINK & PERMISSIONS ====================

    private void handleDeepLink(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data == null) return;
        boolean isCustomScheme = Constants.DEEP_LINK_SCHEME.equals(data.getScheme());
        boolean isAppLink = "https".equals(data.getScheme()) && "koncodalan.app".equals(data.getHost());
        if (isCustomScheme || isAppLink) {
            String rawCode = data.getQueryParameter("code");
            String normalized = RoomCodeUtil.isValid(rawCode)
                    ? RoomCodeUtil.normalize(rawCode)
                    : RoomCodeUtil.extractInviteCode(data.toString());
            if (RoomCodeUtil.isValid(normalized)) {
                if (viewModel.getActiveRoomCode() != null && !viewModel.isSimulationMode()) {
                    showQuickNotice("Keluar dari konvoi aktif dulu sebelum bergabung room lain.", 2600L);
                    return;
                }
                requireAuthThen(() -> convoyController.openJoinConvoySheet(normalized));
            } else if (rawCode != null && !rawCode.trim().isEmpty()) {
                showQuickNotice("Kode undangan pada tautan tidak valid.");
            }
        }
    }

    @Override
    public boolean hasForegroundLocationPermission() {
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
        }
    }

    @Override
    public void requestAudioPermission() {
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            if (hasForegroundLocationPermission()) {
                sosSensorController.startMyLocationUpdates();
                String room = viewModel.getActiveRoomCode();
                String uid = getCurrentUid();
                if (room != null && uid != null) {
                    sosSensorController.startConvoyService(room, uid, getCurrentDisplayName(), viewModel.isSimulationMode());
                }
            } else {
                showQuickNotice("Izin lokasi diperlukan agar posisi GPS tampil di peta.", 2600L);
            }
        } else if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                showQuickNotice("Izin mikrofon aktif, silakan tahan tombol Bicara lagi.");
            }
        }
    }

    // ==================== MAINUIHOST DELEGATION & LIFECYCLE ====================

    @Override public AppCompatActivity getActivity() { return this; }
    @Override public ActivityMainBinding getBinding() { return binding; }
    @Override public ConvoyViewModel getViewModel() { return viewModel; }
    @Override public PreferencesManager getPrefsManager() { return prefsManager; }
    @Override public OsmMapHelper getMapHelper() { return mapHelper; }
    @Override public RouteManager getRouteManager() { return routeManager; }
    @Override public FirebaseRoomManager getRoomManager() { return roomManager; }
    @Override public OfflineDemoEngine getDemoEngine() { return demoEngine; }
    @Override public TtsManager getTtsManager() { return ttsManager; }
    @Override public Handler getMainHandler() { return mainHandler; }
    @Override public boolean isUiDestroyed() { return isFinishing() || isDestroyed() || binding == null; }
    @Override public void setHostOfflineBannerActive(boolean active) { this.hostOfflineBannerActive = active; }

    @Override
    public void showQuickNotice(String message) {
        showQuickNotice(message, 1800L);
    }

    @Override
    public void showQuickNotice(String message, long durationMs) {
        if (message == null || message.trim().isEmpty() || isUiDestroyed()) return;
        runOnUiThread(() -> {
            if (isUiDestroyed()) return;
            if (hideTopToastRunnable != null) mainHandler.removeCallbacks(hideTopToastRunnable);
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

    @Override
    @Nullable
    public String getCurrentUid() {
        if (viewModel.isSimulationMode()) return OfflineDemoEngine.DEMO_HOST_UID;
        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        return u != null ? u.getUid() : null;
    }

    @Override
    public String getCurrentDisplayName() {
        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        return (u != null && u.getDisplayName() != null && !u.getDisplayName().isEmpty())
                ? u.getDisplayName() : "Pengendara";
    }

    @Override
    public String getCurrentVehicleType() {
        String myUid = getCurrentUid();
        for (Member m : viewModel.getLatestMembers()) {
            if (myUid != null && myUid.equals(m.getUid()) && m.getVehicleType() != null) {
                return m.getVehicleType();
            }
        }
        return "MOTOR";
    }

    @Override public void openCreateConvoySheet(@Nullable PlaceResult preselected) { convoyController.openCreateConvoySheet(preselected); }
    @Override public void openJoinConvoySheet(@Nullable String prefillCode) { convoyController.openJoinConvoySheet(prefillCode); }
    @Override public void openRiderRosterSheet() { convoyController.openRiderRosterSheet(); }
    @Override public void openConvoyBriefingSheet() { voiceController.openConvoyBriefingSheet(); }
    @Override public void resetTurnTracker() { searchNavController.resetTurnTracker(); }
    @Override public void drawCurrentRoute(@Nullable List<GeoPoint> transitStops) { searchNavController.drawCurrentRoute(transitStops); }
    @Override public void drawCurrentRouteDebounced(@Nullable List<GeoPoint> transitStops) { searchNavController.drawCurrentRouteDebounced(transitStops); }
    @Override public void startCatchUpRouteTo(Member target) { searchNavController.startCatchUpRouteTo(target); }
    @Override public void searchNearestSoloPoi(String category) { searchNavController.searchNearestSoloPoi(category); }
    @Override public void requestNearestTransitByCategory(String category) { convoyController.requestNearestTransitByCategory(category); }
    @Override public void onLocationUpdatedForNavigation(double lat, double lng, float speedKmh) { searchNavController.onLocationUpdate(lat, lng, speedKmh); }
    @Override public void checkTransitStopArrival(double lat, double lng) { convoyController.checkTransitStopArrival(lat, lng); }

    @Override
    public void onSimulationHostMoved(double lat, double lng, float speedKmh, float bearing) {
        viewModel.setLastLocation(lat, lng);
        viewModel.setLastAzimuthDeg(bearing);
        viewModel.updateSpeedForDrivingMode(speedKmh, false);
        if (followSimulationHost) {
            mapHelper.centerTo(lat, lng);
        }
        updateTelemetryPill();
        convoyController.checkTransitStopArrival(lat, lng);
        searchNavController.onLocationUpdate(lat, lng, speedKmh);
    }

    @Override
    public void startConvoyService(String roomCode, String uid, String userName, boolean isSimulation) {
        requestConvoyPermissions();
        sosSensorController.startConvoyService(roomCode, uid, userName, isSimulation);
    }

    @Override public void triggerSosViaService(String source) { sosSensorController.triggerSosViaService(source); }
    @Override public void revokeMySos() { sosSensorController.revokeMySos(); }
    @Override public void notifyServiceReloadCalibration() { sosSensorController.notifyServiceReloadCalibration(); }
    @Override public void dismissSosDialogSafely() { sosSensorController.dismissSosDialogSafely(); }
    @Override public void applySosButtonVisual(boolean isSafeMode) { sosSensorController.applySosButtonVisual(isSafeMode); }
    @Override public void resetSosObservedFlags() { sosSensorController.resetSosObservedFlags(); }

    @Override
    protected void onResume() {
        super.onResume();
        binding.mapView.onResume();
        sosSensorController.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        binding.mapView.onPause();
        sosSensorController.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        if (searchNavController != null) searchNavController.onDestroy();
        if (convoyController != null) convoyController.onDestroy();
        if (sosSensorController != null) sosSensorController.onDestroy();
        if (voiceController != null) voiceController.onDestroy();
        roomManager.detachAllListeners();
        ttsManager.shutdown();
        demoEngine.stopSandbox();
    }
}
