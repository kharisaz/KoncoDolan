package com.koncodalan.sensor;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.CountDownTimer;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.koncodalan.MainActivity;
import com.koncodalan.R;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;

/**
 * Foreground Service Konvoi:
 * - Menjaga pelacakan GPS + Deteksi Benturan tetap hidup walau layar mati (START_REDELIVER_INTENT)
 * - Adaptive GPS polling untuk hemat baterai saat berhenti > 30 detik
 * - Akumulasi jarak tempuh GPS aktual, kecepatan rata-rata, dan kecepatan maksimum
 * - Failsafe SOS Countdown di level Service dengan alarm suara + getar + Full-Screen Intent
 *   sehingga SOS tetap terkirim meski Activity tertutup / layar terkunci
 */
public class ConvoyForegroundService extends Service {

    public static final String EXTRA_ROOM_CODE = "extra_room_code";
    public static final String EXTRA_UID = "extra_uid";
    public static final String EXTRA_USER_NAME = "extra_user_name";
    public static final String EXTRA_IS_HOST = "extra_is_host";
    public static final String EXTRA_SIMULATION = "extra_simulation";
    public static final String EXTRA_SOS_SOURCE = "extra_sos_source";

    public static final String ACTION_START = "com.koncodalan.action.START_CONVOY";
    public static final String ACTION_TRIGGER_SOS = "com.koncodalan.action.TRIGGER_SOS";
    public static final String ACTION_DISPATCH_SOS_NOW = "com.koncodalan.action.DISPATCH_SOS_NOW";
    public static final String ACTION_CANCEL_SOS = "com.koncodalan.action.CANCEL_SOS";
    public static final String ACTION_REVOKE_SOS = "com.koncodalan.action.REVOKE_SOS";
    public static final String ACTION_RELOAD_CALIBRATION = "com.koncodalan.action.RELOAD_CALIBRATION";
    public static final String ACTION_RETRY_PENDING_SOS = "com.koncodalan.action.RETRY_PENDING_SOS";
    public static final String ACTION_STOP = "com.koncodalan.action.STOP_CONVOY";

    public static volatile float latestCompassAzimuth = 0f;

    private static final String CHANNEL_TRACKING_ID = "koncodalan_tracking";
    private static final String CHANNEL_SOS_ID = "koncodalan_sos_alert";
    private static final int NOTIF_TRACKING_ID = 101;
    private static final int NOTIF_SOS_ID = 102;

    private static final long MOVING_INTERVAL_MS = 3500L;
    private static final long STATIONARY_INTERVAL_MS = 10_000L;
    private static final long STATIONARY_THRESHOLD_MS = 30_000L;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private FirebaseRoomManager roomManager;
    private CrashDetector crashDetector;
    private PreferencesManager prefsManager;

    private String roomCode;
    private String uid;
    private String userName = "Pengendara";
    private boolean isSimulation = false;

    private double lastLat = Double.NaN;
    private double lastLng = Double.NaN;
    private float lastSpeedKmh = 0f;
    private double traveledDistanceMeters = 0.0;
    private float maxSpeedKmh = 0f;
    private double speedSumKmh = 0.0;
    private int speedSampleCount = 0;

    private long stationarySinceMs = 0L;
    private boolean isInPowerSaveInterval = false;
    private String myCurrentStatus = Constants.STATUS_OK;
    private boolean sosDeliveredToServer = false;
    private boolean sosBroadcastQueued = false;

    private CountDownTimer sosTimer;
    private Vibrator activeVibrator;
    private Ringtone activeAlarmRingtone;
    private PowerManager.WakeLock sensorWakeLock;
    private String activeSosSource = Constants.SOS_SOURCE_CRASH;

    @Override
    public void onCreate() {
        super.onCreate();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        roomManager = new FirebaseRoomManager();
        prefsManager = new PreferencesManager(this);
        createNotificationChannels();

        crashDetector = new CrashDetector(this, (gForce, rot) -> {
            if (roomCode != null && !ConvoyServiceBus.getCurrentSosState().countdownActive
                    && !ConvoyServiceBus.getCurrentSosState().sosSent) {
                startSosCountdown(Constants.SOS_SOURCE_CRASH);
            }
        });
        crashDetector.applyFalseAlarmCalibration(prefsManager.getFalseAlarmCount());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            cancelSosInternal();
            releaseWakeLock();
            ConvoyServiceBus.reset();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TRIGGER_SOS.equals(action)) {
            if (roomCode != null && !Constants.STATUS_SOS.equals(myCurrentStatus) && sosTimer == null) {
                String src = intent.getStringExtra(EXTRA_SOS_SOURCE);
                startSosCountdown(src != null ? src : Constants.SOS_SOURCE_MANUAL);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_DISPATCH_SOS_NOW.equals(action)) {
            if (sosTimer != null) {
                sosTimer.cancel();
                sosTimer = null;
            }
            stopAlarmFeedback();
            dismissSosNotification();
            if (roomCode != null && !Constants.STATUS_SOS.equals(myCurrentStatus)) {
                dispatchSosNow();
            }
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL_SOS.equals(action)) {
            cancelSosInternal();
            return START_NOT_STICKY;
        }
        if (ACTION_REVOKE_SOS.equals(action)) {
            revokeSosInternal();
            return START_NOT_STICKY;
        }
        if (ACTION_RELOAD_CALIBRATION.equals(action)) {
            if (crashDetector != null && prefsManager != null) {
                crashDetector.applyFalseAlarmCalibration(prefsManager.getFalseAlarmCount());
            }
            return START_NOT_STICKY;
        }
        if (ACTION_RETRY_PENDING_SOS.equals(action)) {
            retryPendingSosIfNeeded();
            return START_NOT_STICKY;
        }

        String newRoom = intent.getStringExtra(EXTRA_ROOM_CODE);
        String newUid = intent.getStringExtra(EXTRA_UID);
        String newName = intent.getStringExtra(EXTRA_USER_NAME);
        boolean newHost = intent.getBooleanExtra(EXTRA_IS_HOST, false);
        boolean newSim = intent.getBooleanExtra(EXTRA_SIMULATION, false);

        if (newRoom == null || newUid == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        boolean isNewSession = !newRoom.equals(roomCode);
        this.roomCode = newRoom;
        this.uid = newUid;
        this.userName = (newName != null && !newName.isEmpty()) ? newName : "Pengendara";
        this.isSimulation = newSim;

        if (isNewSession) {
            resetSessionMetrics();
        }

        ConvoyServiceBus.setActiveSession(new ConvoyServiceBus.ActiveSession(newRoom, newHost, newSim));
        try {
            int fgType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    : 0;
            ServiceCompat.startForeground(this, NOTIF_TRACKING_ID, buildTrackingNotification(), fgType);
        } catch (SecurityException | IllegalStateException e) {
            ConvoyServiceBus.setActiveSession(null);
            stopSelf();
            return START_NOT_STICKY;
        }
        acquireWakeLock();
        startLocationUpdates(MOVING_INTERVAL_MS);
        crashDetector.applyFalseAlarmCalibration(prefsManager.getFalseAlarmCount());
        crashDetector.start();
        return START_REDELIVER_INTENT;
    }

    private void acquireWakeLock() {
        try {
            if (sensorWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    sensorWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                            "KoncoDalan::ConvoySensorLock");
                    sensorWakeLock.setReferenceCounted(false);
                }
            }
            if (sensorWakeLock != null && !sensorWakeLock.isHeld()) {
                // Timeout aman 4 jam agar accelerometer & GPS tetap aktif saat layar mati lama
                sensorWakeLock.acquire(4L * 60L * 60L * 1000L);
            }
        } catch (Exception ignored) {}
    }

    private void releaseWakeLock() {
        try {
            if (sensorWakeLock != null && sensorWakeLock.isHeld()) {
                sensorWakeLock.release();
            }
        } catch (Exception ignored) {}
    }

    private void resetSessionMetrics() {
        lastLat = Double.NaN;
        lastLng = Double.NaN;
        traveledDistanceMeters = 0.0;
        maxSpeedKmh = 0f;
        speedSumKmh = 0.0;
        speedSampleCount = 0;
        stationarySinceMs = 0L;
        isInPowerSaveInterval = false;
        myCurrentStatus = Constants.STATUS_OK;
        sosDeliveredToServer = false;
        sosBroadcastQueued = false;
        ConvoyServiceBus.reset();
    }

    private Notification buildTrackingNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String subtitle = isSimulation
                ? "Mode Simulasi Offline (" + roomCode + ") • Deteksi benturan siap"
                : "Konvoi " + roomCode + " aktif • GPS & Deteksi Benturan siaga";

        return new NotificationCompat.Builder(this, CHANNEL_TRACKING_ID)
                .setContentTitle(getString(R.string.app_name) + " Aktif")
                .setContentText(subtitle)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @SuppressLint("MissingPermission")
    private void startLocationUpdates(long intervalMs) {
        if (locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                .setMinUpdateIntervalMillis(Math.min(2000L, intervalMs))
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location loc = locationResult.getLastLocation();
                if (loc != null && roomCode != null && uid != null) {
                    handleLocationSample(loc);
                }
            }
        };

        try {
            fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper());
        } catch (SecurityException ignored) {
            // Izin dicabut saat berjalan
        }
    }

    private void handleLocationSample(Location loc) {
        long now = System.currentTimeMillis();
        float speedKmh = Math.max(0f, loc.getSpeed() * 3.6f);
        lastSpeedKmh = speedKmh;
        crashDetector.updateCurrentSpeedAt(speedKmh, now);

        // Akumulasi jarak tempuh GPS aktual dengan filter akurasi & lonjakan
        if (!Double.isNaN(lastLat) && !Double.isNaN(lastLng)) {
            float hop = RoomCodeUtil.validGpsHopMeters(
                    lastLat, lastLng, loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
            if (hop > 0f) {
                traveledDistanceMeters += hop;
            }
        }
        lastLat = loc.getLatitude();
        lastLng = loc.getLongitude();

        if (speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh;
        if (speedKmh > 1.5f) {
            speedSumKmh += speedKmh;
            speedSampleCount++;
        }

        // Pemulihan otomatis status mandiri (STOPPED -> OK ketika kembali melaju)
        if (!Constants.STATUS_SOS.equals(myCurrentStatus)) {
            if (speedKmh > 5.0f) {
                myCurrentStatus = Constants.STATUS_OK;
                stationarySinceMs = 0L;
            } else if (speedKmh >= 2.0f) {
                stationarySinceMs = 0L;
            } else if (speedKmh < 1.0f) {
                if (stationarySinceMs == 0L) {
                    stationarySinceMs = now;
                } else if (now - stationarySinceMs >= Constants.STOPPED_DURATION_MS) {
                    myCurrentStatus = Constants.STATUS_STOPPED;
                }
            }
        }

        // Adaptive GPS polling untuk hemat baterai saat berhenti > 30 detik
        boolean shouldPowerSave = speedKmh < 2.0f && stationarySinceMs > 0L
                && (now - stationarySinceMs) >= STATIONARY_THRESHOLD_MS;
        if (shouldPowerSave != isInPowerSaveInterval) {
            isInPowerSaveInterval = shouldPowerSave;
            startLocationUpdates(isInPowerSaveInterval ? STATIONARY_INTERVAL_MS : MOVING_INTERVAL_MS);
        }

        float avgSpeed = speedSampleCount > 0 ? (float) (speedSumKmh / speedSampleCount) : 0f;
        ConvoyServiceBus.postTelemetry(new ConvoyServiceBus.TripTelemetry(
                traveledDistanceMeters / 1000.0, maxSpeedKmh, avgSpeed, isInPowerSaveInterval));

        if (!isSimulation) {
            float bearing = (loc.hasBearing() && loc.getSpeed() > 1.0f)
                    ? loc.getBearing()
                    : latestCompassAzimuth;
            roomManager.updateMemberLocation(
                    roomCode, uid,
                    lastLat, lastLng,
                    speedKmh, bearing, myCurrentStatus
            );
        }
    }

    private void startSosCountdown(String source) {
        if (sosTimer != null) return;
        activeSosSource = source;
        startAlarmFeedback();
        showFullScreenSosNotification(source);

        int totalSec = (int) (Constants.SOS_COUNTDOWN_MS / 1000L);
        ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(true, false, totalSec, source));

        sosTimer = new CountDownTimer(Constants.SOS_COUNTDOWN_MS, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                int sec = (int) Math.max(1L, (millisUntilFinished + 999L) / 1000L);
                ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(true, false, sec, activeSosSource));
            }

            @Override
            public void onFinish() {
                sosTimer = null;
                stopAlarmFeedback();
                dismissSosNotification();
                dispatchSosNow();
            }
        }.start();
    }

    private void dispatchSosNow() {
        if (Constants.STATUS_SOS.equals(myCurrentStatus)) return;
        myCurrentStatus = Constants.STATUS_SOS;
        sosDeliveredToServer = isSimulation;
        sosBroadcastQueued = false;
        // Jujur soal status pengiriman: di mode nyata, sosDelivered = false sampai server RTDB mengonfirmasi
        ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(
                false, true, sosDeliveredToServer, 0, activeSosSource));

        if (!isSimulation && roomCode != null && uid != null) {
            double lat = Double.isNaN(lastLat) ? prefsManager.getLastLat() : lastLat;
            double lng = Double.isNaN(lastLng) ? prefsManager.getLastLng() : lastLng;
            final String src = activeSosSource;
            // Simpan antrean SOS lokal agar tetap terkirim otomatis saat sinyal pulih dari blank spot
            prefsManager.savePendingSos(roomCode, lat, lng, src);
            dispatchSosPayloadToServer(lat, lng, src, true);
        }
    }

    private void retryPendingSosIfNeeded() {
        if (isSimulation || roomCode == null || uid == null || prefsManager == null) return;
        if (sosDeliveredToServer || !prefsManager.hasPendingSosForRoom(roomCode)) return;
        double lat = Double.isNaN(lastLat) ? prefsManager.getPendingSosLat() : lastLat;
        double lng = Double.isNaN(lastLng) ? prefsManager.getPendingSosLng() : lastLng;
        String src = prefsManager.getPendingSosSource();
        myCurrentStatus = Constants.STATUS_SOS;
        dispatchSosPayloadToServer(lat, lng, src, !sosBroadcastQueued);
    }

    private void dispatchSosPayloadToServer(double lat, double lng, String src, boolean includeBroadcast) {
        roomManager.updateMemberLocationWithCallback(
                roomCode, uid, lat, lng, 0f, latestCompassAzimuth, Constants.STATUS_SOS,
                () -> {
                    prefsManager.clearPendingSos();
                    if (Constants.STATUS_SOS.equals(myCurrentStatus)) {
                        sosDeliveredToServer = true;
                        ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(
                                false, true, true, 0, src));
                    }
                });
        if (includeBroadcast) {
            sosBroadcastQueued = true;
            String msg = Constants.SOS_SOURCE_CRASH.equals(src)
                    ? (userName + " terdeteksi mengalami benturan keras dan membutuhkan bantuan segera!")
                    : (userName + " menekan tombol darurat SOS dan membutuhkan bantuan segera!");
            roomManager.sendBroadcast(roomCode, "DARURAT SOS", msg);
        }
    }

    private void cancelSosInternal() {
        if (sosTimer != null) {
            sosTimer.cancel();
            sosTimer = null;
        }
        stopAlarmFeedback();
        dismissSosNotification();
        boolean alreadySent = Constants.STATUS_SOS.equals(myCurrentStatus);
        ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(
                false, alreadySent, alreadySent && sosDeliveredToServer, 0, activeSosSource));
    }

    private void revokeSosInternal() {
        cancelSosInternal();
        if (prefsManager != null) prefsManager.clearPendingSos();
        myCurrentStatus = Constants.STATUS_OK;
        sosDeliveredToServer = false;
        sosBroadcastQueued = false;
        ConvoyServiceBus.postSosState(new ConvoyServiceBus.SosState(false, false, false, 0, ""));
        if (!isSimulation && roomCode != null && uid != null) {
            double lat = Double.isNaN(lastLat) ? prefsManager.getLastLat() : lastLat;
            double lng = Double.isNaN(lastLng) ? prefsManager.getLastLng() : lastLng;
            roomManager.updateMemberLocation(roomCode, uid, lat, lng, lastSpeedKmh, latestCompassAzimuth, Constants.STATUS_OK);
            roomManager.sendBroadcast(roomCode, userName, "Saya sudah aman, status darurat SOS dicabut.");
        }
    }

    private void startAlarmFeedback() {
        try {
            activeVibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (activeVibrator != null && activeVibrator.hasVibrator()) {
                long[] pattern = {0, 450, 250};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activeVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    activeVibrator.vibrate(pattern, 0);
                }
            }
        } catch (Exception ignored) {}

        try {
            Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (alarmUri == null) {
                alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            }
            if (alarmUri != null) {
                activeAlarmRingtone = RingtoneManager.getRingtone(getApplicationContext(), alarmUri);
                if (activeAlarmRingtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        activeAlarmRingtone.setLooping(true);
                    }
                    activeAlarmRingtone.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    activeAlarmRingtone.play();
                }
            }
        } catch (Exception ignored) {}
    }

    private void stopAlarmFeedback() {
        try {
            if (activeVibrator != null) {
                activeVibrator.cancel();
                activeVibrator = null;
            }
        } catch (Exception ignored) {}
        try {
            if (activeAlarmRingtone != null && activeAlarmRingtone.isPlaying()) {
                activeAlarmRingtone.stop();
            }
            activeAlarmRingtone = null;
        } catch (Exception ignored) {}
    }

    private void showFullScreenSosNotification(String source) {
        Intent fullScreenIntent = new Intent(this, MainActivity.class);
        fullScreenIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        fullScreenIntent.putExtra(EXTRA_SOS_SOURCE, source);
        PendingIntent fullScreenPi = PendingIntent.getActivity(
                this, 202, fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent cancelIntent = new Intent(this, ConvoyForegroundService.class);
        cancelIntent.setAction(ACTION_CANCEL_SOS);
        PendingIntent cancelPi = PendingIntent.getService(
                this, 203, cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String title = Constants.SOS_SOURCE_CRASH.equals(source)
                ? "Benturan Terdeteksi! Kamu baik-baik saja?"
                : "Peringatan Darurat SOS Aktif";

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_SOS_ID)
                .setSmallIcon(R.drawable.ic_warning)
                .setContentTitle(title)
                .setContentText("SOS akan dikirim otomatis dalam 10 detik. Ketuk jika baik-baik saja.")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setFullScreenIntent(fullScreenPi, true)
                .addAction(0, getString(R.string.btn_cancel_sos), cancelPi)
                .setOngoing(true)
                .build();

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_SOS_ID, notif);
        }
    }

    private void dismissSosNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(NOTIF_SOS_ID);
        }
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null) return;

            NotificationChannel trackingChannel = new NotificationChannel(
                    CHANNEL_TRACKING_ID, "Pelacakan Konvoi", NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(trackingChannel);

            NotificationChannel sosChannel = new NotificationChannel(
                    CHANNEL_SOS_ID, "Peringatan Darurat SOS", NotificationManager.IMPORTANCE_HIGH);
            sosChannel.enableVibration(true);
            sosChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            manager.createNotificationChannel(sosChannel);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        releaseWakeLock();
        ConvoyServiceBus.setActiveSession(null);
        if (sosTimer != null) {
            sosTimer.cancel();
            sosTimer = null;
        }
        stopAlarmFeedback();
        dismissSosNotification();
        if (crashDetector != null) {
            crashDetector.stop();
        }
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
