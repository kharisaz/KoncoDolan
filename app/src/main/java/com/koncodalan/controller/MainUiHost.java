package com.koncodalan.controller;

import android.os.Handler;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.demo.OfflineDemoEngine;
import com.koncodalan.map.OsmMapHelper;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.viewmodel.ConvoyViewModel;
import com.koncodalan.voice.TtsManager;
import java.util.List;
import org.osmdroid.util.GeoPoint;

/**
 * Kontrak tipis antara MainActivity dan 4 controller modular
 * (SearchAndNavigation, ConvoySession, SosAndSensor, VoiceAndCopilot).
 */
public interface MainUiHost {
    AppCompatActivity getActivity();
    ActivityMainBinding getBinding();
    ConvoyViewModel getViewModel();
    PreferencesManager getPrefsManager();
    OsmMapHelper getMapHelper();
    RouteManager getRouteManager();
    FirebaseRoomManager getRoomManager();
    OfflineDemoEngine getDemoEngine();
    TtsManager getTtsManager();
    Handler getMainHandler();

    boolean isUiDestroyed();
    void showQuickNotice(String message);
    void showQuickNotice(String message, long durationMs);

    @Nullable String getCurrentUid();
    String getCurrentDisplayName();
    String getCurrentVehicleType();

    boolean hasForegroundLocationPermission();
    void requestAudioPermission();
    void requireAuthThen(Runnable action);

    void updateTelemetryPill();
    void renderConvoyStage();
    void renderStatusBanner();
    void setHostOfflineBannerActive(boolean active);
    void refreshProfileTabUi();

    void openCreateConvoySheet(@Nullable PlaceResult preselected);
    void openJoinConvoySheet(@Nullable String prefillCode);
    void openRiderRosterSheet();
    void openConvoyBriefingSheet();
    void openAiTextFallbackDialog();

    void drawCurrentRoute(@Nullable List<GeoPoint> transitStops);
    void drawCurrentRouteDebounced(@Nullable List<GeoPoint> transitStops);
    void startCatchUpRouteTo(Member target);
    void searchNearestSoloPoi(String category);
    void requestNearestTransitByCategory(String category);
    void onLocationUpdatedForNavigation(double lat, double lng, float speedKmh);
    void checkTransitStopArrival(double lat, double lng);
    void onSimulationHostMoved(double lat, double lng, float speedKmh, float bearing);

    void startConvoyService(String roomCode, String uid, String userName, boolean isSimulation);
    void triggerSosViaService(String source);
    void revokeMySos();
    void notifyServiceReloadCalibration();
    void dismissSosDialogSafely();
    void applySosButtonVisual(boolean isSafeMode);
    void resetSosObservedFlags();
}
