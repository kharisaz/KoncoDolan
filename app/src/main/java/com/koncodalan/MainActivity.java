package com.koncodalan;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.data.remote.RetrofitClient;
import com.koncodalan.map.MockGpsSimulator;
import com.koncodalan.map.OsmMapHelper;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.AiResponse;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.CompassHelper;
import com.koncodalan.sensor.ConvoyForegroundService;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.sensor.CrashDetector;
import com.koncodalan.sensor.LightSensorHelper;
import com.koncodalan.ui.AuthBottomSheet;
import com.koncodalan.ui.HistoryActivity;
import com.koncodalan.ui.LobbyBottomSheet;
import com.koncodalan.ui.TransitBottomSheet;
import com.koncodalan.voice.TtsManager;
import com.koncodalan.voice.VoicePttHelper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_LOCATION = 101;
    private static final int REQ_NOTIF = 102;
    private static final int REQ_BG_LOCATION = 103;
    private static final int REQ_AUDIO = 104;

    private static final String PREFS_NAME = "koncodalan_prefs";
    private static final String KEY_LAST_LAT = "last_lat";
    private static final String KEY_LAST_LNG = "last_lng";

    private MapView mapView;
    private OsmMapHelper mapHelper;
    private RouteManager routeManager;
    private MockGpsSimulator mockSimulator;
    private FirebaseRoomManager roomManager;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private boolean hasCenteredToUser = false;

    private CrashDetector crashDetector;
    private LightSensorHelper lightSensorHelper;
    private CompassHelper compassHelper;
    private final ConvoyMonitor convoyMonitor = new ConvoyMonitor();
    private VoicePttHelper voicePttHelper;
    private TtsManager ttsManager;

    private LinearLayout layoutSearchBar;
    private LinearLayout layoutConvoyHud;
    private TextView tvRoomInfo;
    private TextView tvGapMeter;
    private TextView tvLogChat;
    private EditText etSearch;
    private Button btnHostConvoyAction;
    private Button btnResumeMainDest;
    private final List<String> recentLogs = new ArrayList<>();
    private final List<Member> latestMembers = new ArrayList<>();

    private String activeRoomCode = null;
    private String roomHostUid = null;
    private String sweeperUid = null;
    private String currentRoomStatus = "WAITING";
    private int sosIncidentCount = 0;
    private boolean isHost = false;
    private boolean isBotRunning = false;
    private double lastLat = -7.282356, lastLng = 112.794925;
    private double destLat = -7.291347, destLng = 112.739821;
    private String destName = "Taman Bungkul Surabaya";
    private double lastRouteDistanceKm = 0.0;
    private double lastRouteDurationMin = 0.0;
    private int lastMemberCount = 1;
    private long tripStartTimeMs = 0L;
    private final List<String> approvedTransitNames = new ArrayList<>();
    private TransitPoint latestPendingTransit = null;
    private String lastNotifiedPendingTransitId = null;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        requestLocationPermission();

        mapView = findViewById(R.id.mapView);
        layoutSearchBar = findViewById(R.id.layoutSearchBar);
        etSearch = findViewById(R.id.etSearchDestination);
        layoutConvoyHud = findViewById(R.id.layoutConvoyHud);
        tvRoomInfo = findViewById(R.id.tvRoomInfo);
        tvGapMeter = findViewById(R.id.tvGapMeter);
        tvLogChat = findViewById(R.id.tvLogChat);
        btnHostConvoyAction = findViewById(R.id.btnHostConvoyAction);
        btnResumeMainDest = findViewById(R.id.btnResumeMainDest);

        loadCachedLastLocation();

        mapHelper = new OsmMapHelper(this, mapView);
        mapHelper.centerTo(lastLat, lastLng);
        routeManager = new RouteManager();
        mockSimulator = new MockGpsSimulator(this);
        roomManager = new FirebaseRoomManager();
        ttsManager = new TtsManager(this);

        setupLocationClient();
        setupSensors();
        setupVoicePtt();
        setupButtons();
        handleDeepLink(getIntent());
    }

    private void setupLocationClient() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location loc = locationResult.getLastLocation();
                if (loc != null) {
                    onNewUserLocation(loc);
                }
            }
        };
    }

    private void loadCachedLastLocation() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        lastLat = Double.longBitsToDouble(prefs.getLong(KEY_LAST_LAT, Double.doubleToLongBits(lastLat)));
        lastLng = Double.longBitsToDouble(prefs.getLong(KEY_LAST_LNG, Double.doubleToLongBits(lastLng)));
    }

    private void saveCachedLastLocation(double lat, double lng) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_LAT, Double.doubleToLongBits(lat))
                .putLong(KEY_LAST_LNG, Double.doubleToLongBits(lng))
                .apply();
    }

    private void onNewUserLocation(Location loc) {
        lastLat = loc.getLatitude();
        lastLng = loc.getLongitude();
        saveCachedLastLocation(lastLat, lastLng);
        mapHelper.updateMyLocation(lastLat, lastLng);
        // Fokuskan kamera ke posisi user hanya sekali di awal
        if (!hasCenteredToUser) {
            hasCenteredToUser = true;
            mapHelper.centerTo(lastLat, lastLng);
        }
    }

    @SuppressLint("MissingPermission")
    private void startMyLocationUpdates() {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) return;

        // Ambil lokasi terakhir yang tersimpan di sistem agar peta cepat terarah
        fusedLocationClient.getLastLocation().addOnSuccessListener(this, loc -> {
            if (loc != null) {
                onNewUserLocation(loc);
            }
        });

        // Minta pembaruan GPS berkala tiap 4 detik saat layar aktif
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

    private void setupSensors() {
        lightSensorHelper = new LightSensorHelper(this, isDark ->
                runOnUiThread(() -> mapHelper.setDarkMode(isDark)));

        compassHelper = new CompassHelper(this, azimuth -> {
            ConvoyForegroundService.latestCompassAzimuth = azimuth;
            runOnUiThread(() -> mapHelper.updateMyLocationBearing(azimuth));
        });

        crashDetector = new CrashDetector(this, (gForce, rot) -> {
            if (activeRoomCode != null) {
                runOnUiThread(this::showCrashCountdownDialog);
            }
        });
    }

    private void setupVoicePtt() {
        voicePttHelper = new VoicePttHelper(this, new VoicePttHelper.VoiceCallback() {
            @Override
            public void onResult(String spokenText) {
                Toast.makeText(MainActivity.this, "Suara: " + spokenText, Toast.LENGTH_SHORT).show();
                sendToAiCopilot(spokenText);
            }

            @Override
            public void onError(String errorMsg) {
                Toast.makeText(MainActivity.this, errorMsg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupButtons() {
        findViewById(R.id.btnSearch).setOnClickListener(v -> {
            String query = etSearch.getText().toString().trim();
            if (query.isEmpty()) return;
            routeManager.searchDestination(query, new RouteManager.SearchCallback() {
                @Override
                public void onPlaceFound(String displayName, double lat, double lng) {
                    destName = displayName;
                    destLat = lat;
                    destLng = lng;
                    mapHelper.centerTo(lat, lng);
                    drawCurrentRoute(null);
                }

                @Override
                public void onError(String message) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        findViewById(R.id.btnHistory).setOnClickListener(v ->
                startActivity(new Intent(this, HistoryActivity.class)));

        findViewById(R.id.btnConvoyMode).setOnClickListener(v -> openConvoyFlow(null));

        findViewById(R.id.btnRequestTransit).setOnClickListener(v -> {
            TransitBottomSheet sheet = new TransitBottomSheet();
            sheet.setConfig(isHost, latestPendingTransit, new TransitBottomSheet.TransitActionListener() {
                @Override
                public void onCategoryRequested(String category) {
                    requestTransitFromAi(category);
                }

                @Override
                public void onHostDecision(TransitPoint point, boolean approved) {
                    String status = approved ? "APPROVED" : "REJECTED";
                    roomManager.updateTransitStatus(activeRoomCode, point.getId(), status);
                    if (approved) {
                        roomManager.sendBroadcast(activeRoomCode, "Host",
                                "Rombongan disetujui singgah di " + point.getName());
                    }
                }
            });
            sheet.show(getSupportFragmentManager(), "TransitSheet");
        });

        Button btnSim = findViewById(R.id.btnSimulateBot);
        btnSim.setOnClickListener(v -> showDemoBotDialog());

        findViewById(R.id.btnLeaveRoom).setOnClickListener(v -> leaveConvoyRoom(false));

        btnHostConvoyAction.setOnClickListener(v -> {
            if (activeRoomCode == null || !isHost) return;
            if (!"ACTIVE".equals(currentRoomStatus)) {
                roomManager.updateRoomStatus(activeRoomCode, "ACTIVE");
                roomManager.sendBroadcast(activeRoomCode, "Host", "Konvoi dimulai! Tetap jaga jarak aman.");
            } else {
                roomManager.updateRoomStatus(activeRoomCode, "FINISHED");
                roomManager.sendBroadcast(activeRoomCode, "Host", "Konvoi telah berakhir. Terima kasih!");
            }
        });

        btnResumeMainDest.setOnClickListener(v -> {
            if (activeRoomCode == null || !isHost) return;
            roomManager.clearTransits(activeRoomCode);
            roomManager.sendBroadcast(activeRoomCode, "Host", "Istirahat selesai. Lanjut ke tujuan utama.");
        });

        findViewById(R.id.btnManualSos).setOnClickListener(v -> {
            if (activeRoomCode != null) {
                showCrashCountdownDialog();
            }
        });

        tvGapMeter.setOnClickListener(v -> {
            if (isHost && activeRoomCode != null) {
                showPickSweeperDialog();
            }
        });

        findViewById(R.id.btnReportHazard).setOnClickListener(v -> showHazardDialog());

        findViewById(R.id.btnShareRoom).setOnClickListener(v -> {
            if (activeRoomCode == null) return;
            String shareText = "Gabung konvoi KoncoDalan ke " + destName
                    + "!\nKode Room: " + activeRoomCode
                    + "\nKlik link: koncodalan://join?code=" + activeRoomCode;
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            sendIntent.putExtra(Intent.EXTRA_TEXT, shareText);
            startActivity(Intent.createChooser(sendIntent, "Bagikan Undangan Konvoi"));
        });

        findViewById(R.id.btnPtt).setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(
                            this,
                            new String[]{Manifest.permission.RECORD_AUDIO},
                            REQ_AUDIO
                    );
                    return true;
                }
                voicePttHelper.startListening();
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    voicePttHelper.stopListening();
                }
                return true;
            }
            return false;
        });
    }

    private void openConvoyFlow(String prefillCode) {
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            AuthBottomSheet authSheet = new AuthBottomSheet();
            authSheet.setAuthSuccessListener(() -> showLobbySheet(prefillCode));
            authSheet.show(getSupportFragmentManager(), "AuthSheet");
        } else {
            showLobbySheet(prefillCode);
        }
    }

    private void showLobbySheet(String prefillCode) {
        LobbyBottomSheet lobby = new LobbyBottomSheet();
        lobby.setPrefillCode(prefillCode);
        lobby.setCurrentLocation(lastLat, lastLng);
        lobby.setDestination(destName, destLat, destLng);
        lobby.setListener((roomCode, host) -> enterConvoyMode(roomCode, host));
        lobby.show(getSupportFragmentManager(), "LobbySheet");
    }

    private void enterConvoyMode(String roomCode, boolean host) {
        this.activeRoomCode = roomCode;
        this.isHost = host;
        this.currentRoomStatus = "WAITING";
        this.tripStartTimeMs = System.currentTimeMillis();
        this.approvedTransitNames.clear();
        this.latestMembers.clear();
        this.sweeperUid = null;
        this.sosIncidentCount = 0;
        mapHelper.setSweeperUid(null);
        layoutSearchBar.setVisibility(View.GONE);
        tvGapMeter.setVisibility(View.VISIBLE);
        tvGapMeter.setText("Formasi Konvoi: Memuat posisi anggota...");
        layoutConvoyHud.setVisibility(View.VISIBLE);
        btnHostConvoyAction.setVisibility(host ? View.VISIBLE : View.GONE);
        btnHostConvoyAction.setText("Mulai Konvoi");
        btnResumeMainDest.setVisibility(View.GONE);
        tvRoomInfo.setText("Room: " + roomCode + (host ? " (Host)" : " (Anggota)"));

        requestConvoyPermissions();

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null && hasForegroundLocationPermission()) {
            Intent svc = new Intent(this, ConvoyForegroundService.class);
            svc.putExtra(ConvoyForegroundService.EXTRA_ROOM_CODE, roomCode);
            svc.putExtra(ConvoyForegroundService.EXTRA_UID, user.getUid());
            ContextCompat.startForegroundService(this, svc);
        }

        roomManager.detachAllListeners();

        // Sinkronkan tujuan Host ke HP Anggota
        roomManager.fetchRoomMeta(roomCode, meta -> {
            roomHostUid = meta.getHostUid();
            if (meta.getDestinationName() != null && !meta.getDestinationName().isEmpty()) {
                destName = meta.getDestinationName();
                destLat = meta.getDestLat();
                destLng = meta.getDestLng();
                drawCurrentRoute(null);
            }
        });

        roomManager.listenSweeper(roomCode, uid -> {
            sweeperUid = uid;
            mapHelper.setSweeperUid(uid);
            mapHelper.updateMemberMarkers(latestMembers);
            updateGapMeter(latestMembers);
        });

        roomManager.listenRoomStatus(roomCode, status -> {
            currentRoomStatus = status;
            if ("ACTIVE".equals(status)) {
                btnHostConvoyAction.setText("Akhiri Konvoi");
            } else if ("FINISHED".equals(status) && activeRoomCode != null) {
                leaveConvoyRoom(true);
            }
        });

        roomManager.listenMembers(roomCode, members -> {
            latestMembers.clear();
            latestMembers.addAll(members);
            lastMemberCount = members.size();
            tvRoomInfo.setText("Room: " + roomCode + " | Anggota: " + lastMemberCount);
            mapHelper.updateMemberMarkers(members);
            updateGapMeter(members);

            FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
            if (isHost && currentUser != null) {
                convoyMonitor.evaluate(currentUser.getUid(), members, new ConvoyMonitor.MonitorListener() {
                    @Override
                    public void onMemberSeparated(Member member, float distanceMeters) {
                        int safeSpeed = distanceMeters > 1000 ? 30 : 40;
                        String msg = member.getName() + " tertinggal " + Math.round(distanceMeters)
                                + " meter. Disarankan turunkan kecepatan ke " + safeSpeed
                                + " km/jam selama 2 menit sambil mencari SPBU terdekat.";
                        ttsManager.speak(msg);
                        roomManager.sendBroadcast(activeRoomCode, "AI Strategist", msg);
                        requestTransitFromAi("SPBU");
                    }

                    @Override
                    public void onMemberStoppedTooLong(Member member) {
                        roomManager.updateMemberLocation(activeRoomCode, member.getUid(),
                                member.getLat(), member.getLng(), member.getSpeed(), member.getBearing(), "STOPPED");
                        ttsManager.speak("Perhatian Host, " + member.getName() + " berhenti lebih dari 2 menit.");
                    }
                });
            }
        });

        roomManager.listenTransits(roomCode, transits -> {
            mapHelper.updateTransitMarkers(transits);
            latestPendingTransit = null;
            List<GeoPoint> approvedStops = new ArrayList<>();
            for (TransitPoint tp : transits) {
                if ("PENDING".equals(tp.getStatus())) latestPendingTransit = tp;
                if ("APPROVED".equals(tp.getStatus())) {
                    approvedStops.add(new GeoPoint(tp.getLat(), tp.getLng()));
                    if (tp.getName() != null && !approvedTransitNames.contains(tp.getName())) {
                        approvedTransitNames.add(tp.getName());
                    }
                }
            }
            // Beri tahu Host lewat TTS jika ada permintaan transit PENDING baru
            if (isHost && latestPendingTransit != null
                    && latestPendingTransit.getId() != null
                    && !latestPendingTransit.getId().equals(lastNotifiedPendingTransitId)) {
                lastNotifiedPendingTransitId = latestPendingTransit.getId();
                String notif = "Permintaan singgah di " + latestPendingTransit.getName()
                        + " dari " + latestPendingTransit.getRequestedByName()
                        + ". Buka Request Istirahat untuk menyetujui.";
                Toast.makeText(this, notif, Toast.LENGTH_LONG).show();
                ttsManager.speak(notif);
            }
            btnResumeMainDest.setVisibility(isHost && !approvedStops.isEmpty() ? View.VISIBLE : View.GONE);
            drawCurrentRoute(approvedStops);
        });

        roomManager.listenHazards(roomCode, hazards -> mapHelper.updateHazardMarkers(hazards));

        roomManager.listenBroadcast(roomCode, (sender, msg) -> {
            appendLogChat(sender + ": " + msg);
            Toast.makeText(this, sender + ": " + msg, Toast.LENGTH_LONG).show();
            ttsManager.speak(sender + " mengatakan, " + msg);
        });

        drawCurrentRoute(null);
    }

    private void drawCurrentRoute(List<GeoPoint> transitStops) {
        List<GeoPoint> waypoints = new ArrayList<>();
        waypoints.add(new GeoPoint(lastLat, lastLng));
        if (transitStops != null) waypoints.addAll(transitStops);
        waypoints.add(new GeoPoint(destLat, destLng));

        routeManager.fetchRoute(waypoints, new RouteManager.RouteCallback() {
            @Override
            public void onRouteReady(List<GeoPoint> routePoints, double distanceKm, double durationMin) {
                lastRouteDistanceKm = distanceKm;
                lastRouteDurationMin = durationMin;
                mapHelper.drawRoute(routePoints);
            }

            @Override
            public void onError(String message) {}
        });
    }

    private String buildConvoyContextSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Tujuan: ").append(destName)
                .append(" | Sisa jarak: ").append(String.format(java.util.Locale.US, "%.1f", lastRouteDistanceKm))
                .append(" km (estimasi ").append(Math.round(lastRouteDurationMin)).append(" menit). ");
        sb.append("Jumlah anggota: ").append(latestMembers.size()).append(". ");
        if (!latestMembers.isEmpty()) {
            sb.append("Formasi: ").append(tvGapMeter.getText().toString().replace("\n", " | "));
        }
        return sb.toString();
    }

    private void sendToAiCopilot(String spokenText) {
        Map<String, Object> body = new HashMap<>();
        body.put("prompt", spokenText);
        body.put("lat", lastLat);
        body.put("lng", lastLng);
        body.put("room_code", activeRoomCode);
        body.put("convoy_context", buildConvoyContextSummary());

        RetrofitClient.getAiService().askCopilot(body).enqueue(new Callback<AiResponse>() {
            @Override
            public void onResponse(@NonNull Call<AiResponse> call, @NonNull Response<AiResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    AiResponse ai = response.body();
                    ttsManager.speak(ai.getReplyText());
                    if (activeRoomCode != null) {
                        if ("SUGGEST_TRANSIT".equals(ai.getActionType()) && ai.getSuggestedLat() != 0.0) {
                            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                            String uid = u != null ? u.getUid() : "anon";
                            String uname = (u != null && u.getDisplayName() != null) ? u.getDisplayName() : "Anggota";
                            String cat = (ai.getCategory() != null && !ai.getCategory().isEmpty())
                                    ? ai.getCategory() : "SPBU";
                            TransitPoint tp = new TransitPoint(null, ai.getSuggestedName(), cat,
                                    ai.getSuggestedLat(), ai.getSuggestedLng(),
                                    uid, uname, "PENDING", System.currentTimeMillis());
                            roomManager.requestTransit(activeRoomCode, tp);
                        }
                        roomManager.sendBroadcast(activeRoomCode, "AI Co-Pilot", ai.getReplyText());
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiResponse> call, @NonNull Throwable t) {
                Toast.makeText(MainActivity.this, "Backend AI belum aktif", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void requestTransitFromAi(String category) {
        Map<String, Object> body = new HashMap<>();
        body.put("category", category);
        body.put("lat", lastLat);
        body.put("lng", lastLng);

        RetrofitClient.getAiService().findTransit(body).enqueue(new Callback<AiResponse>() {
            @Override
            public void onResponse(@NonNull Call<AiResponse> call, @NonNull Response<AiResponse> response) {
                FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                String uid = u != null ? u.getUid() : "anon";
                String uname = (u != null && u.getDisplayName() != null) ? u.getDisplayName() : "Anggota";

                if (response.isSuccessful() && response.body() != null) {
                    AiResponse ai = response.body();
                    // Jika Host yang meminta langsung, otomatis APPROVED tanpa perlu menyetujui diri sendiri
                    String initialStatus = isHost ? "APPROVED" : "PENDING";
                    TransitPoint tp = new TransitPoint(null, ai.getSuggestedName(), category,
                            ai.getSuggestedLat(), ai.getSuggestedLng(),
                            uid, uname, initialStatus, System.currentTimeMillis());
                    roomManager.requestTransit(activeRoomCode, tp);
                    if (isHost) {
                        String msg = "Rombongan akan singgah di " + ai.getSuggestedName() + ". Rute diperbarui.";
                        roomManager.sendBroadcast(activeRoomCode, "Host", msg);
                    } else {
                        ttsManager.speak(ai.getReplyText());
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<AiResponse> call, @NonNull Throwable t) {
                Toast.makeText(MainActivity.this, "Gagal menghubungi AI Transit", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showCrashCountdownDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_crash_countdown, null);
        TextView tvCount = dialogView.findViewById(R.id.tvCountdown);
        Button btnCancel = dialogView.findViewById(R.id.btnCancelSos);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(false)
                .create();

        CountDownTimer timer = new CountDownTimer(10000, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                tvCount.setText("Mengirim SOS dalam " + (millisUntilFinished / 1000) + " detik...");
            }

            @Override
            public void onFinish() {
                dialog.dismiss();
                sosIncidentCount++;
                FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                if (activeRoomCode != null && u != null) {
                    roomManager.updateMemberLocation(activeRoomCode, u.getUid(), lastLat, lastLng, 0, 0, "SOS");
                    roomManager.sendBroadcast(activeRoomCode, "DARURAT SOS",
                            (u.getDisplayName() != null ? u.getDisplayName() : "Anggota") + " terdeteksi mengalami benturan!");
                }
            }
        }.start();

        btnCancel.setOnClickListener(v -> {
            timer.cancel();
            dialog.dismiss();
        });
        dialog.show();
    }

    private void leaveConvoyRoom(boolean saveHistory) {
        if (activeRoomCode == null) return;
        String endedRoomCode = activeRoomCode;
        activeRoomCode = null;

        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        if (u != null) roomManager.leaveRoom(endedRoomCode, u.getUid());
        roomManager.detachAllListeners();

        TripHistoryEntity savedSummary = null;
        if (saveHistory) {
            TripHistoryEntity entity = new TripHistoryEntity();
            entity.roomCode = endedRoomCode;
            entity.destinationName = destName;
            entity.timestamp = System.currentTimeMillis();
            entity.totalDistanceKm = lastRouteDistanceKm;
            entity.memberCount = lastMemberCount;
            long elapsedMin = tripStartTimeMs > 0
                    ? Math.max(1L, (System.currentTimeMillis() - tripStartTimeMs) / 60_000L)
                    : 1L;
            entity.durationMinutes = elapsedMin;
            entity.transitSummary = String.join(", ", approvedTransitNames);
            savedSummary = entity;
            AppDatabase.databaseWriteExecutor.execute(() ->
                    AppDatabase.getInstance(this).tripHistoryDao().insert(entity));
        }

        int finalSosCount = sosIncidentCount;
        stopService(new Intent(this, ConvoyForegroundService.class));
        mockSimulator.stopSimulation();
        convoyMonitor.reset();
        mapHelper.clearConvoyMarkers();
        isBotRunning = false;
        currentRoomStatus = "WAITING";
        lastNotifiedPendingTransitId = null;
        recentLogs.clear();
        latestMembers.clear();
        sweeperUid = null;
        roomHostUid = null;
        sosIncidentCount = 0;
        mapHelper.setSweeperUid(null);
        tvLogChat.setText("Log konvoi aktif...");
        tvGapMeter.setVisibility(View.GONE);
        layoutConvoyHud.setVisibility(View.GONE);
        layoutSearchBar.setVisibility(View.VISIBLE);
        Toast.makeText(this,
                saveHistory ? "Konvoi berakhir & riwayat disimpan" : "Keluar dari room",
                Toast.LENGTH_SHORT).show();

        if (savedSummary != null) {
            showTouringSummaryCard(savedSummary, finalSosCount);
        }
    }

    private void showTouringSummaryCard(TripHistoryEntity trip, int sosCount) {
        View view = getLayoutInflater().inflate(R.layout.dialog_trip_summary, null);
        TextView tvBadge = view.findViewById(R.id.tvSummaryBadge);
        TextView tvDetails = view.findViewById(R.id.tvSummaryDetails);

        String badgeText = (sosCount == 0)
                ? "Zero Accident (0 Insiden SOS)"
                : "Tercatat " + sosCount + " Insiden SOS";
        tvBadge.setText(badgeText);

        String transits = (trip.transitSummary != null && !trip.transitSummary.isEmpty())
                ? trip.transitSummary : "Langsung tanpa transit";
        String detailText = String.format(java.util.Locale.getDefault(),
                "Room: %s\nTujuan: %s\nTotal Jarak: %.1f km\nDurasi: %d menit\nJumlah Rider: %d orang\nTitik Singgah: %s",
                trip.roomCode, trip.destinationName, trip.totalDistanceKm,
                trip.durationMinutes, trip.memberCount, transits);
        tvDetails.setText(detailText);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(view)
                .create();

        view.findViewById(R.id.btnShareSummary).setOnClickListener(v -> {
            String shareText = "Rekap Touring KoncoDalan\n" + badgeText + "\n\n" + detailText;
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, shareText);
            startActivity(Intent.createChooser(intent, "Bagikan Rekap Touring"));
        });
        view.findViewById(R.id.btnCloseSummary).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void updateGapMeter(List<Member> members) {
        if (members == null || members.isEmpty()) {
            tvGapMeter.setText("Formasi Konvoi: Menunggu anggota...");
            return;
        }
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        String anchorUid = roomHostUid != null ? roomHostUid
                : (isHost && currentUser != null ? currentUser.getUid() : members.get(0).getUid());

        Member anchor = members.get(0);
        for (Member m : members) {
            if (anchorUid.equals(m.getUid())) {
                anchor = m;
                break;
            }
        }

        final Member hostMember = anchor;
        List<Member> sorted = new ArrayList<>(members);
        sorted.sort((a, b) -> {
            float[] da = new float[1];
            float[] db = new float[1];
            Location.distanceBetween(hostMember.getLat(), hostMember.getLng(), a.getLat(), a.getLng(), da);
            Location.distanceBetween(hostMember.getLat(), hostMember.getLng(), b.getLat(), b.getLng(), db);
            return Float.compare(da[0], db[0]);
        });

        StringBuilder chain = new StringBuilder();
        float maxSpanMeters = 0f;
        float prevDist = 0f;
        for (int i = 0; i < sorted.size(); i++) {
            Member m = sorted.get(i);
            float[] d = new float[1];
            Location.distanceBetween(hostMember.getLat(), hostMember.getLng(), m.getLat(), m.getLng(), d);
            float distFromHost = d[0];
            maxSpanMeters = Math.max(maxSpanMeters, distFromHost);

            if (i > 0) {
                int gap = Math.round(Math.abs(distFromHost - prevDist));
                chain.append(" ── ").append(gap).append("m");
                if (distFromHost > 500f) chain.append(" ⚠");
                chain.append(" ── ");
            }
            String shortName = m.getName() != null ? m.getName().split(" ")[0] : "Rider";
            boolean isSwp = sweeperUid != null && sweeperUid.equals(m.getUid());
            chain.append("[").append(shortName);
            if (m.getUid().equals(hostMember.getUid())) chain.append("★");
            if (isSwp) chain.append("/SWP");
            chain.append("]");
            prevDist = distFromHost;
        }

        String footer = "\nRentang konvoi: " + Math.round(maxSpanMeters) + "m"
                + (isHost ? " | Tap untuk pilih Sweeper" : "");
        tvGapMeter.setText(chain + footer);
    }

    private void showPickSweeperDialog() {
        if (latestMembers.isEmpty()) return;
        String[] names = new String[latestMembers.size()];
        for (int i = 0; i < latestMembers.size(); i++) {
            Member m = latestMembers.get(i);
            names[i] = (m.getName() != null ? m.getName() : "Rider") + " (" + m.getVehicleType() + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Pilih Sweeper (Penjaga Belakang)")
                .setItems(names, (dialog, which) -> {
                    Member chosen = latestMembers.get(which);
                    roomManager.setSweeper(activeRoomCode, chosen.getUid());
                    roomManager.sendBroadcast(activeRoomCode, "Host",
                            chosen.getName() + " ditunjuk sebagai Sweeper penjaga belakang rombongan.");
                })
                .show();
    }

    private void showDemoBotDialog() {
        if (activeRoomCode == null) return;
        String[] options = {
                "Jalankan 2 Bot Konvoi",
                "Jalankan 3 Bot Konvoi",
                "Jalankan 4 Bot Konvoi",
                "Jalankan 5 Bot Konvoi",
                "Simulasi Bot Tertinggal (> 500 m)",
                "Hentikan Semua Bot"
        };
        new AlertDialog.Builder(this)
                .setTitle("Mode Simulasi Demo")
                .setItems(options, (dialog, which) -> {
                    if (which <= 3) {
                        int count = which + 2; // 2, 3, 4, atau 5 bot
                        mockSimulator.startSimulation(activeRoomCode, count);
                        isBotRunning = true;
                        Toast.makeText(this, count + " bot konvoi aktif", Toast.LENGTH_SHORT).show();
                    } else if (which == 4) {
                        mockSimulator.triggerLaggingBot(activeRoomCode, lastLat, lastLng);
                        String msg = "Bot Rider 1 tertinggal lebih dari 500 meter! Disarankan turunkan kecepatan ke 40 km/jam selama 2 menit, AI mencari SPBU terdekat.";
                        ttsManager.speak(msg);
                        roomManager.sendBroadcast(activeRoomCode, "AI Strategist", msg);
                        requestTransitFromAi("SPBU");
                    } else {
                        mockSimulator.stopSimulation();
                        isBotRunning = false;
                        Toast.makeText(this, "Semua bot dihentikan", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void showHazardDialog() {
        if (activeRoomCode == null) return;
        String[] options = {"MACET", "LUBANG", "HUJAN"};
        String[] labels = {"Macet di depan", "Jalan Berlubang", "Hujan Deras"};
        new AlertDialog.Builder(this)
                .setTitle("Tandai Hambatan Jalan")
                .setItems(labels, (dialog, which) -> {
                    FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                    String uname = (u != null && u.getDisplayName() != null) ? u.getDisplayName() : "Anggota";
                    Hazard hazard = new Hazard(null, options[which], lastLat, lastLng, uname, System.currentTimeMillis());
                    roomManager.reportHazard(activeRoomCode, hazard);
                    roomManager.sendBroadcast(activeRoomCode, uname, "Hati-hati, ada " + labels[which] + " di depan!");
                })
                .show();
    }

    private void appendLogChat(String line) {
        recentLogs.add(line);
        if (recentLogs.size() > 3) {
            recentLogs.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < recentLogs.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(recentLogs.get(i));
        }
        tvLogChat.setText(sb.toString());
    }

    private void handleDeepLink(Intent intent) {
        Uri data = intent.getData();
        if (data != null && "koncodalan".equals(data.getScheme())) {
            String code = data.getQueryParameter("code");
            if (code != null && !code.isEmpty()) {
                openConvoyFlow(code);
            }
        }
    }

    private boolean hasForegroundLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    // Tahap 1 (Buka Peta Reguler): hanya minta izin lokasi foreground
    private void requestLocationPermission() {
        if (!hasForegroundLocationPermission()) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    REQ_LOCATION
            );
        }
    }

    // Tahap 2 (Masuk Mode Konvoi): minta notifikasi (Android 13+) lalu background location (Android 10+)
    private void requestConvoyPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIF
            );
            return;
        }
        requestBackgroundLocationIfNeeded();
    }

    private void requestBackgroundLocationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && hasForegroundLocationPermission()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this)
                    .setTitle("Izin Lokasi Latar Belakang")
                    .setMessage("Pilih 'Izinkan sepanjang waktu' agar GPS konvoi tetap terkirim saat layar HP dimatikan.")
                    .setPositiveButton("Lanjutkan", (d, w) -> ActivityCompat.requestPermissions(
                            this,
                            new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},
                            REQ_BG_LOCATION
                    ))
                    .setNegativeButton("Nanti", null)
                    .show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            startMyLocationUpdates();
        } else if (requestCode == REQ_NOTIF) {
            requestBackgroundLocationIfNeeded();
        } else if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Izin mikrofon aktif, silakan tahan tombol PTT lagi", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        mapView.onResume();
        startMyLocationUpdates();
        lightSensorHelper.start();
        compassHelper.start();
        crashDetector.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mapView.onPause();
        stopMyLocationUpdates();
        lightSensorHelper.stop();
        compassHelper.stop();
        crashDetector.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        roomManager.detachAllListeners();
        voicePttHelper.destroy();
        ttsManager.shutdown();
        mockSimulator.stopSimulation();
    }
}