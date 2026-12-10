package com.koncodalan.controller;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.koncodalan.R;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.sensor.CompassHelper;
import com.koncodalan.sensor.ConvoyForegroundService;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.sensor.LightSensorHelper;
import com.koncodalan.ui.SensorDashboardSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.viewmodel.ConvoyViewModel;
import java.util.Locale;

/**
 * Mengelola seluruh sensor lokal (GPS, Cahaya, Kompas), Foreground Service Konvoi,
 * alur darurat SOS (countdown, broadcast, SMS darurat, panggilan 112), dan kalibrasi sensor.
 */
public class SosAndSensorController {

    private final MainUiHost host;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private LightSensorHelper lightSensorHelper;
    private CompassHelper compassHelper;

    private boolean hasCenteredToUser = false;
    private AlertDialog activeSosDialog;
    private AlertDialog activeAuxiliaryDialog;
    private TextView tvSosDialogBadge;
    private TextView tvSosDialogTitle;
    private TextView tvSosDialogNumber;
    private TextView tvSosDialogSubtitle;
    private TextView tvSosDialogLocation;
    private TextView tvSosDialogSensor;

    public SosAndSensorController(MainUiHost host) {
        this.host = host;
    }

    public void init() {
        setupLocationClient();
        setupSensors();
    }

    private void setupLocationClient() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(host.getActivity());
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location loc = locationResult.getLastLocation();
                if (loc != null) onNewUserLocation(loc);
            }
        };
    }

    private void setupSensors() {
        lightSensorHelper = new LightSensorHelper(host.getActivity(), isDark ->
                host.getActivity().runOnUiThread(() -> {
                    if (!host.isUiDestroyed()
                            && host.getPrefsManager().getMapThemeMode() == PreferencesManager.THEME_AUTO) {
                        host.getMapHelper().setDarkMode(isDark);
                    }
                }));

        compassHelper = new CompassHelper(host.getActivity(), azimuth -> {
            host.getViewModel().setLastAzimuthDeg(azimuth);
            ConvoyForegroundService.latestCompassAzimuth = azimuth;
            host.getActivity().runOnUiThread(() -> {
                if (host.isUiDestroyed()) return;
                host.getMapHelper().updateMyLocationBearing(azimuth);
                host.updateTelemetryPill();
            });
        });
    }

    public float getLastLux() {
        return lightSensorHelper != null ? lightSensorHelper.getLastLux() : -1f;
    }

    public boolean isLightDark() {
        return lightSensorHelper != null && lightSensorHelper.isDark();
    }

    private void onNewUserLocation(Location loc) {
        ConvoyViewModel vm = host.getViewModel();
        // Jangan timpa posisi/kecepatan/navigasi Simulasi Auto-Drive dengan GPS asli (mis. saat indoor)
        if (vm.isSimulationMode() && host.getDemoEngine().isRunning() && host.getDemoEngine().isAutoDriveEnabled()) {
            return;
        }
        double lat = loc.getLatitude();
        double lng = loc.getLongitude();
        float speedKmh = Math.max(0f, loc.getSpeed() * 3.6f);

        vm.setLastLocation(lat, lng);
        if (!loc.hasAccuracy() || loc.getAccuracy() <= Constants.MAX_VALID_GPS_ACCURACY_METERS) {
            vm.recordTripLocation(lat, lng);
        }
        if (loc.hasAccuracy()) vm.setLastGpsAccuracyMeters(loc.getAccuracy());
        vm.setGpsWeak(loc.hasAccuracy() && loc.getAccuracy() > Constants.MAX_VALID_GPS_ACCURACY_METERS);
        vm.updateSpeedForDrivingMode(speedKmh, host.getPrefsManager().isAutoDrivingModeEnabled());

        host.getPrefsManager().saveLastLocationThrottled(lat, lng);
        host.getMapHelper().updateMyLocation(lat, lng);
        host.updateTelemetryPill();

        if (!hasCenteredToUser) {
            hasCenteredToUser = true;
            host.getMapHelper().centerTo(lat, lng);
        }

        if (vm.isSimulationMode() && host.getDemoEngine().isRunning()) {
            float bearing = (loc.hasBearing() && loc.getSpeed() > 1.0f)
                    ? loc.getBearing() : vm.getLastAzimuthDeg();
            String status = ConvoyServiceBus.getCurrentSosState().sosSent
                    ? Constants.STATUS_SOS : Constants.STATUS_OK;
            host.getDemoEngine().updateHostTelemetry(lat, lng, speedKmh, bearing, status);
        }

        host.checkTransitStopArrival(lat, lng);
        host.onLocationUpdatedForNavigation(lat, lng, speedKmh);
    }

    @SuppressLint("MissingPermission")
    public void startMyLocationUpdates() {
        if (!host.hasForegroundLocationPermission() || fusedLocationClient == null) return;
        fusedLocationClient.getLastLocation().addOnSuccessListener(host.getActivity(), loc -> {
            if (loc != null) onNewUserLocation(loc);
        });
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4000)
                .setMinUpdateIntervalMillis(2000)
                .build();
        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper());
    }

    public void stopMyLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    public void onResume() {
        startMyLocationUpdates();
        if (lightSensorHelper != null) lightSensorHelper.start();
        if (compassHelper != null) compassHelper.start();
    }

    public void onPause() {
        stopMyLocationUpdates();
        if (lightSensorHelper != null) lightSensorHelper.stop();
        if (compassHelper != null) compassHelper.stop();
    }

    public void onDestroy() {
        dismissSosDialogSafely();
        if (activeAuxiliaryDialog != null && activeAuxiliaryDialog.isShowing()) {
            activeAuxiliaryDialog.dismiss();
        }
        activeAuxiliaryDialog = null;
    }

    public void openSensorDashboardSheet() {
        ConvoyViewModel vm = host.getViewModel();
        SensorDashboardSheet sheet = new SensorDashboardSheet();
        sheet.setProvider(new SensorDashboardSheet.SensorDataProvider() {
            @Override public double getLat() { return vm.getLastLat(); }
            @Override public double getLng() { return vm.getLastLng(); }
            @Override public float getSpeedKmh() { return vm.getLastSpeedKmh(); }
            @Override public float getAzimuthDeg() { return vm.getLastAzimuthDeg(); }
            @Override public float getLastLux() { return SosAndSensorController.this.getLastLux(); }
            @Override public boolean isGpsWeak() { return Boolean.TRUE.equals(vm.getGpsWeak().getValue()); }
            @Override public boolean isConvoyActive() { return vm.getActiveRoomCode() != null; }
        });
        sheet.show(host.getActivity().getSupportFragmentManager(), "SensorDashboardSheet");
    }

    // ==================== FOREGROUND SERVICE & SOS ====================

    public void startConvoyService(String roomCode, String uid, String userName, boolean isSimulation) {
        if (!host.hasForegroundLocationPermission()) return;
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_START);
        svc.putExtra(ConvoyForegroundService.EXTRA_ROOM_CODE, roomCode);
        svc.putExtra(ConvoyForegroundService.EXTRA_UID, uid);
        svc.putExtra(ConvoyForegroundService.EXTRA_USER_NAME, userName);
        svc.putExtra(ConvoyForegroundService.EXTRA_IS_HOST, host.getViewModel().isHost());
        svc.putExtra(ConvoyForegroundService.EXTRA_SIMULATION, isSimulation);
        ContextCompat.startForegroundService(host.getActivity(), svc);
    }

    public void triggerSosViaService(String source) {
        if (host.getViewModel().getActiveRoomCode() == null) return;
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_TRIGGER_SOS);
        svc.putExtra(ConvoyForegroundService.EXTRA_SOS_SOURCE, source);
        host.getActivity().startService(svc);
    }

    public void cancelSosViaService(String source) {
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_CANCEL_SOS);
        host.getActivity().startService(svc);
        if (Constants.SOS_SOURCE_CRASH.equals(source) && !host.getViewModel().isSimulationMode()) {
            showFalseAlarmFeedbackDialog();
        }
    }

    public void dispatchSosNowViaService() {
        if (host.getViewModel().getActiveRoomCode() == null) return;
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_DISPATCH_SOS_NOW);
        host.getActivity().startService(svc);
    }

    public void notifyServiceReloadCalibration() {
        if (host.getViewModel().getActiveRoomCode() == null) return;
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_RELOAD_CALIBRATION);
        host.getActivity().startService(svc);
    }

    public void notifyServiceRetryPendingSos() {
        if (host.getViewModel().getActiveRoomCode() == null || host.getViewModel().isSimulationMode()) return;
        if (!host.getPrefsManager().hasPendingSosForRoom(host.getViewModel().getActiveRoomCode())) return;
        if (ConvoyServiceBus.getActiveSession() == null) return;
        try {
            Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
            svc.setAction(ConvoyForegroundService.ACTION_RETRY_PENDING_SOS);
            host.getActivity().startService(svc);
        } catch (IllegalStateException ignored) {}
    }

    public void revokeMySos() {
        Intent svc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        svc.setAction(ConvoyForegroundService.ACTION_REVOKE_SOS);
        host.getActivity().startService(svc);
        if (host.getViewModel().isSimulationMode()) {
            ConvoyViewModel vm = host.getViewModel();
            host.getDemoEngine().updateHostTelemetry(vm.getLastLat(), vm.getLastLng(),
                    vm.getLastSpeedKmh(), vm.getLastAzimuthDeg(), Constants.STATUS_OK);
            host.getDemoEngine().sendBroadcast(host.getCurrentDisplayName(),
                    "Saya sudah aman, status darurat SOS dicabut.");
        }
        host.showQuickNotice("Status kembali OK (SOS dicabut)");
    }

    public void handleSosStateUpdate(ConvoyServiceBus.SosState state) {
        if (state == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            host.getActivity().setShowWhenLocked(state.countdownActive);
            host.getActivity().setTurnScreenOn(state.countdownActive);
        }
        if (state.countdownActive) showOrUpdateSosCountdownDialog(state);
        else dismissSosDialogSafely();

        applySosButtonVisual(state.sosSent);

        ConvoyViewModel vm = host.getViewModel();
        if (state.sosSent && !vm.isLastObservedSosSent()) {
            vm.incrementSosIncidentCount();
            if (vm.isSimulationMode() && host.getDemoEngine().isRunning()) {
                host.getDemoEngine().setAutoDriveEnabled(false);
                host.getDemoEngine().updateHostTelemetry(vm.getLastLat(), vm.getLastLng(),
                        0f, vm.getLastAzimuthDeg(), Constants.STATUS_SOS);
                String msg = Constants.SOS_SOURCE_CRASH.equals(state.source)
                        ? host.getCurrentDisplayName() + " terdeteksi mengalami benturan keras (Simulasi)!"
                        : host.getCurrentDisplayName() + " menekan tombol darurat SOS (Simulasi)!";
                host.getDemoEngine().sendBroadcast("DARURAT SOS", msg);
            } else if (!state.sosDelivered) {
                host.showQuickNotice("SOS tersimpan lokal — otomatis terkirim saat sinyal kembali…", 3200L);
            }
            if (!host.getPrefsManager().getEmergencyContactPhone().isEmpty()) {
                showEmergencyContactDispatchPrompt();
            }
        } else if (state.sosSent && state.sosDelivered && !vm.isLastObservedSosDelivered() && !vm.isSimulationMode()) {
            host.showQuickNotice("SOS terkirim ke seluruh rombongan!", 2600L);
        }
        vm.setLastObservedSosSent(state.sosSent);
        vm.setLastObservedSosDelivered(state.sosDelivered);
    }

    public void resetSosObservedFlags() {
        host.getViewModel().setLastObservedSosSent(false);
        host.getViewModel().setLastObservedSosDelivered(false);
    }

    public void applySosButtonVisual(boolean isSafeMode) {
        String label = isSafeMode ? "OK" : "SOS";
        int colorRes = isSafeMode ? R.color.status_ok : R.color.status_sos;
        host.getBinding().btnManualSos.setText(label);
        host.getBinding().btnManualSos.setBackgroundTintList(
                ContextCompat.getColorStateList(host.getActivity(), colorRes));
        if (host.getBinding().btnFocusSos != null) {
            host.getBinding().btnFocusSos.setText(label);
            host.getBinding().btnFocusSos.setBackgroundTintList(
                    ContextCompat.getColorStateList(host.getActivity(), colorRes));
        }
    }

    private void showOrUpdateSosCountdownDialog(ConvoyServiceBus.SosState state) {
        if (host.isUiDestroyed()) return;
        if (activeSosDialog == null || !activeSosDialog.isShowing()) {
            View dialogView = host.getActivity().getLayoutInflater().inflate(R.layout.dialog_crash_countdown, null);
            tvSosDialogBadge = dialogView.findViewById(R.id.tvSosBadge);
            tvSosDialogTitle = dialogView.findViewById(R.id.tvSosTitle);
            tvSosDialogNumber = dialogView.findViewById(R.id.tvCountdownNumber);
            tvSosDialogSubtitle = dialogView.findViewById(R.id.tvCountdown);
            tvSosDialogLocation = dialogView.findViewById(R.id.tvSosLocationLine);
            tvSosDialogSensor = dialogView.findViewById(R.id.tvSosSensorLine);
            Button btnCancel = dialogView.findViewById(R.id.btnCancelSos);
            Button btnSendNow = dialogView.findViewById(R.id.btnSendSosNow);
            Button btnCall112 = dialogView.findViewById(R.id.btnEmergencyCall112);
            Button btnNotifyContact = dialogView.findViewById(R.id.btnNotifyEmergencyContact);

            activeSosDialog = new MaterialAlertDialogBuilder(host.getActivity())
                    .setView(dialogView)
                    .setCancelable(false)
                    .create();
            if (activeSosDialog.getWindow() != null) {
                activeSosDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }
            final String src = state.source;
            btnCancel.setOnClickListener(v -> cancelSosViaService(src));
            if (btnSendNow != null) {
                btnSendNow.setOnClickListener(v -> dispatchSosNowViaService());
            }
            btnCall112.setOnClickListener(v -> dialEmergency112());
            btnNotifyContact.setOnClickListener(v -> sendEmergencySmsIntent());
            activeSosDialog.show();
        }
        ConvoyViewModel vm = host.getViewModel();
        boolean isCrash = Constants.SOS_SOURCE_CRASH.equals(state.source);
        if (tvSosDialogBadge != null) {
            int spd = Math.round(vm.getLastSpeedKmh());
            tvSosDialogBadge.setText(isCrash
                    ? ("BENTURAN TERDETEKSI · " + spd + " KM/J")
                    : "DARURAT SOS MANUAL");
        }
        if (tvSosDialogTitle != null) {
            tvSosDialogTitle.setText("Apakah kamu baik-baik saja?");
        }
        if (tvSosDialogNumber != null) {
            tvSosDialogNumber.setText(String.format(Locale.US, "%02d", Math.max(0, state.remainingSeconds)));
        }
        if (tvSosDialogSubtitle != null) {
            int memberCount = Math.max(1, vm.getLatestMembers().size());
            tvSosDialogSubtitle.setText("Status SOS & lokasi GPS otomatis dikirim ke "
                    + memberCount + " anggota konvoi jika tidak dibatalkan.");
        }
        if (tvSosDialogLocation != null) {
            tvSosDialogLocation.setText(String.format(Locale.US, "GPS: %.4f, %.4f",
                    vm.getLastLat(), vm.getLastLng()));
        }
        if (tvSosDialogSensor != null) {
            tvSosDialogSensor.setText(isCrash
                    ? "Sensor benturan aktif · Alarm & getar aktif"
                    : "Pemicu manual · Alarm & getar aktif");
        }
    }

    public void dismissSosDialogSafely() {
        if (activeSosDialog != null && activeSosDialog.isShowing()) activeSosDialog.dismiss();
        activeSosDialog = null;
        tvSosDialogBadge = null;
        tvSosDialogTitle = null;
        tvSosDialogNumber = null;
        tvSosDialogSubtitle = null;
        tvSosDialogLocation = null;
        tvSosDialogSensor = null;
    }

    private void showFalseAlarmFeedbackDialog() {
        if (host.isUiDestroyed()) return;
        if (activeAuxiliaryDialog != null && activeAuxiliaryDialog.isShowing()) activeAuxiliaryDialog.dismiss();
        String[] reasons = {"HP terjatuh / terbentur", "Jalan berlubang parah", "Pengereman mendadak", "Lainnya"};
        activeAuxiliaryDialog = new MaterialAlertDialogBuilder(host.getActivity())
                .setTitle("Pemicu Alarm Palsu")
                .setItems(reasons, (d, which) -> {
                    host.getPrefsManager().recordFalseAlarmFeedback();
                    notifyServiceReloadCalibration();
                    host.showQuickNotice("Terima kasih! Sensitivitas sensor disesuaikan.");
                })
                .setNegativeButton("Lewati", null)
                .show();
    }

    private void showEmergencyContactDispatchPrompt() {
        if (host.isUiDestroyed()) return;
        if (activeAuxiliaryDialog != null && activeAuxiliaryDialog.isShowing()) activeAuxiliaryDialog.dismiss();
        String contactName = host.getPrefsManager().getEmergencyContactName();
        String label = contactName.isEmpty() ? host.getPrefsManager().getEmergencyContactPhone() : contactName;
        activeAuxiliaryDialog = new MaterialAlertDialogBuilder(host.getActivity())
                .setTitle("SOS Terkirim ke Rombongan")
                .setMessage("Kirim koordinat lokasimu ke kontak darurat (" + label + ") atau telepon 112?")
                .setPositiveButton("Kirim SMS Lokasi", (d, w) -> sendEmergencySmsIntent())
                .setNeutralButton("Telepon 112", (d, w) -> dialEmergency112())
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void dialEmergency112() {
        host.getActivity().startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")));
    }

    private void sendEmergencySmsIntent() {
        String phone = host.getPrefsManager().getEmergencyContactPhone();
        if (phone.isEmpty()) {
            host.showQuickNotice("Atur Kontak Darurat dulu di menu Pengaturan.", 2600L);
            return;
        }
        String mapsLink = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f",
                host.getViewModel().getLastLat(), host.getViewModel().getLastLng());
        String msg = "DARURAT SOS dari KoncoDalan! " + host.getCurrentDisplayName()
                + " membutuhkan bantuan di lokasi: " + mapsLink;
        Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)));
        sms.putExtra("sms_body", msg);
        host.getActivity().startActivity(sms);
    }
}
