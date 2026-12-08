package com.koncodalan.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.osmdroid.util.GeoPoint;

public class MockGpsSimulator {

    private static final String[] BOT_NAMES = {"Budi", "Raka", "Dina", "Fajar", "Gilang"};
    private static final String[] BOT_VEHICLES = {"MOTOR", "MOBIL", "MOTOR", "MOBIL", "MOTOR"};

    private final List<GeoPoint> fallbackRoute = new ArrayList<>();
    private List<GeoPoint> activePoints = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FirebaseRoomManager roomManager = new FirebaseRoomManager();

    private String activeRoomCode = null;
    private int activeBotCount = 0;
    private int currentIndex = 0;
    private boolean isRunning = false;
    private boolean bot1Overridden = false;

    public MockGpsSimulator(Context context) {
        loadRouteFromAssets(context);
    }

    private void loadRouteFromAssets(Context context) {
        try (InputStream is = context.getAssets().open("mock_route.json")) {
            byte[] buffer = new byte[is.available()];
            is.read(buffer);
            String json = new String(buffer, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray waypoints = root.getAsJsonArray("waypoints");
            for (int i = 0; i < waypoints.size(); i++) {
                JsonObject pt = waypoints.get(i).getAsJsonObject();
                fallbackRoute.add(new GeoPoint(pt.get("lat").getAsDouble(), pt.get("lng").getAsDouble()));
            }
        } catch (Exception ignored) {}
    }

    // Buat rute melingkar halus di sekitar posisi user jika belum ada rute OSRM aktif
    private List<GeoPoint> buildLocalLoopRoute(double centerLat, double centerLng) {
        List<GeoPoint> loop = new ArrayList<>();
        double radius = 0.0025; // ~270 meter
        int steps = 20;
        for (int i = 0; i < steps; i++) {
            double angle = (2.0 * Math.PI * i) / steps;
            loop.add(new GeoPoint(
                    centerLat + radius * Math.cos(angle),
                    centerLng + radius * Math.sin(angle)
            ));
        }
        return loop;
    }

    private float calculateBearing(GeoPoint from, GeoPoint to) {
        double lat1 = Math.toRadians(from.getLatitude());
        double lat2 = Math.toRadians(to.getLatitude());
        double dLng = Math.toRadians(to.getLongitude() - from.getLongitude());
        double y = Math.sin(dLng) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng);
        double deg = Math.toDegrees(Math.atan2(y, x));
        return (float) ((deg + 360.0) % 360.0);
    }

    public void startSimulation(String roomCode, int botCount, List<GeoPoint> osrmRoute,
                                double hostLat, double hostLng) {
        stopSimulation();
        if (roomCode == null) return;

        if (osrmRoute != null && osrmRoute.size() >= 6) {
            // Ambil maksimal ~30 titik sampel dari rute OSRM agar gerakan bot mulus
            activePoints = new ArrayList<>();
            int stride = Math.max(1, osrmRoute.size() / 30);
            for (int i = 0; i < osrmRoute.size(); i += stride) {
                activePoints.add(osrmRoute.get(i));
            }
        } else if (hostLat != 0.0 || hostLng != 0.0) {
            activePoints = buildLocalLoopRoute(hostLat, hostLng);
        } else {
            activePoints = new ArrayList<>(fallbackRoute);
        }
        if (activePoints.isEmpty()) return;

        this.activeRoomCode = roomCode;
        this.activeBotCount = Math.max(1, Math.min(botCount, 5));
        this.isRunning = true;
        this.bot1Overridden = false;
        this.currentIndex = activeBotCount;

        Runnable stepRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                int n = activePoints.size();
                for (int i = 0; i < activeBotCount; i++) {
                    // Jangan timpa bot_demo_1 jika sedang menjalankan skenario khusus (SOS/Tertinggal/Berhenti/Sinyal Hilang)
                    if (i == 0 && bot1Overridden) continue;
                    int idx = (currentIndex - i + n) % n;
                    int prevIdx = (idx - 1 + n) % n;
                    GeoPoint pt = activePoints.get(idx);
                    GeoPoint prevPt = activePoints.get(prevIdx);
                    float bearing = calculateBearing(prevPt, pt);
                    float speed = 40f + ((i * 3 + currentIndex) % 12);

                    Member bot = new Member(
                            "bot_demo_" + (i + 1),
                            BOT_NAMES[i],
                            "",
                            BOT_VEHICLES[i],
                            pt.getLatitude(),
                            pt.getLongitude(),
                            speed,
                            bearing,
                            "OK",
                            System.currentTimeMillis()
                    );
                    roomManager.upsertMember(activeRoomCode, bot);
                }
                currentIndex = (currentIndex + 1) % n;
                handler.postDelayed(this, 2500);
            }
        };
        handler.post(stepRunnable);
    }

    // Skenario 2: Bot tertinggal ~1.35 km (> 1 km) di belakang Host
    public void triggerLaggingBot(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        ensureBotTracked(roomCode);
        this.bot1Overridden = true;
        Member laggingBot = new Member(
                "bot_demo_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                hostLat - 0.0110, hostLng - 0.0055,
                22f, 45f, "OK", System.currentTimeMillis()
        );
        roomManager.upsertMember(roomCode, laggingBot);
    }

    // Skenario Berhenti Mendadak (Kuning)
    public void triggerBotStopped(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        ensureBotTracked(roomCode);
        this.bot1Overridden = true;
        Member stoppedBot = new Member(
                "bot_demo_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                hostLat - 0.0018, hostLng + 0.0012,
                0f, 120f, "STOPPED", System.currentTimeMillis()
        );
        roomManager.upsertMember(roomCode, stoppedBot);
    }

    // Skenario Sinyal Hilang > 1 Menit (Abu-abu / Last Known Location)
    public void triggerBotSignalLost(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        ensureBotTracked(roomCode);
        this.bot1Overridden = true;
        long twoMinutesAgo = System.currentTimeMillis() - 125_000L;
        Member lostBot = new Member(
                "bot_demo_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                hostLat - 0.0025, hostLng - 0.0015,
                0f, 90f, "OK", twoMinutesAgo
        );
        roomManager.upsertMember(roomCode, lostBot);
    }

    // Skenario Darurat SOS (Merah)
    public void triggerBotSos(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        ensureBotTracked(roomCode);
        this.bot1Overridden = true;
        Member sosBot = new Member(
                "bot_demo_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                hostLat - 0.0015, hostLng - 0.0015,
                0f, 0f, "SOS", System.currentTimeMillis()
        );
        roomManager.upsertMember(roomCode, sosBot);
    }

    // Skenario Bot Minta Singgah (Request Transit PENDING)
    public void triggerBotTransitRequest(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        TransitPoint tp = new TransitPoint(
                null,
                "Masjid Al-Ikhlas (Rekomendasi AI)",
                "MASJID",
                hostLat + 0.0032,
                hostLng + 0.0024,
                "bot_demo_1",
                BOT_NAMES[0],
                "PENDING",
                System.currentTimeMillis()
        );
        roomManager.requestTransit(roomCode, tp);
    }

    // Skenario Bot Lapor Hazard Jalan di Depan
    public void triggerBotHazard(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        Hazard hazard = new Hazard(
                null,
                "LUBANG",
                hostLat + 0.0020,
                hostLng + 0.0015,
                BOT_NAMES[0],
                System.currentTimeMillis()
        );
        roomManager.reportHazard(roomCode, hazard);
    }

    private void ensureBotTracked(String roomCode) {
        this.activeRoomCode = roomCode;
        if (this.activeBotCount < 1) this.activeBotCount = 1;
    }

    public void stopSimulation() {
        isRunning = false;
        bot1Overridden = false;
        handler.removeCallbacksAndMessages(null);
        if (activeRoomCode != null && activeBotCount > 0) {
            for (int i = 1; i <= activeBotCount; i++) {
                roomManager.leaveRoom(activeRoomCode, "bot_demo_" + i);
            }
        }
        activeBotCount = 0;
    }
}
