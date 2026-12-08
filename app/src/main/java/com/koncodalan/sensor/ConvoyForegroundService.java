package com.koncodalan.sensor;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.koncodalan.R;
import com.koncodalan.data.remote.FirebaseRoomManager;

public class ConvoyForegroundService extends Service {

    public static final String EXTRA_ROOM_CODE = "room_code";
    public static final String EXTRA_UID = "uid";
    public static volatile float latestCompassAzimuth = 0f;
    private static final String CHANNEL_ID = "koncodalan_tracking";
    private static final int NOTIF_ID = 101;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private FirebaseRoomManager roomManager;

    private String roomCode;
    private String uid;

    @Override
    public void onCreate() {
        super.onCreate();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        roomManager = new FirebaseRoomManager();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            roomCode = intent.getStringExtra(EXTRA_ROOM_CODE);
            uid = intent.getStringExtra(EXTRA_UID);
        }
        // Jika OS me-restart service tanpa data room/uid, hentikan agar tidak hidup kosong
        if (roomCode == null || uid == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("KoncoDalan Aktif")
                .setContentText("Berbagi lokasi konvoi di room " + (roomCode != null ? roomCode : ""))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .build();

        startForeground(NOTIF_ID, notification);
        startLocationUpdates();
        return START_NOT_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void startLocationUpdates() {
        // Hapus callback lama jika onStartCommand dipanggil ulang agar tidak double-update Firebase
        if (locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3500)
                .setMinUpdateIntervalMillis(2000)
                .build();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location loc = locationResult.getLastLocation();
                if (loc != null && roomCode != null && uid != null) {
                    float speedKmh = loc.getSpeed() * 3.6f;
                    float bearing = (loc.hasBearing() && loc.getSpeed() > 1.0f)
                            ? loc.getBearing()
                            : latestCompassAzimuth;
                    roomManager.updateMemberLocation(
                            roomCode, uid,
                            loc.getLatitude(), loc.getLongitude(),
                            speedKmh, bearing, null
                    );
                }
            }
        };

        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper());
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Pelacakan Konvoi", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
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