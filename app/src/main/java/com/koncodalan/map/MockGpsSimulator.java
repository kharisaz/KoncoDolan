package com.koncodalan.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Member;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.osmdroid.util.GeoPoint;

public class MockGpsSimulator {

    private final List<GeoPoint> routePoints = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FirebaseRoomManager roomManager = new FirebaseRoomManager();

    private String activeRoomCode = null;
    private int activeBotCount = 0;
    private int currentIndex = 0;
    private boolean isRunning = false;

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
                routePoints.add(new GeoPoint(pt.get("lat").getAsDouble(), pt.get("lng").getAsDouble()));
            }
        } catch (Exception ignored) {}
    }

    public void startSimulation(String roomCode, int botCount) {
        stopSimulation();
        if (roomCode == null || routePoints.isEmpty()) return;

        this.activeRoomCode = roomCode;
        this.activeBotCount = Math.max(1, Math.min(botCount, 5));
        this.isRunning = true;
        this.currentIndex = activeBotCount;

        Runnable stepRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                for (int i = 0; i < activeBotCount; i++) {
                    int idx = (currentIndex - i + routePoints.size()) % routePoints.size();
                    GeoPoint pt = routePoints.get(idx);
                    String botUid = "bot_demo_" + (i + 1);
                    String vehicle = (i % 2 == 0) ? "MOTOR" : "MOBIL";
                    Member bot = new Member(
                            botUid,
                            "Bot Rider " + (i + 1),
                            "",
                            vehicle,
                            pt.getLatitude(),
                            pt.getLongitude(),
                            45f,
                            90f,
                            "OK",
                            System.currentTimeMillis()
                    );
                    roomManager.upsertMember(activeRoomCode, bot);
                }
                currentIndex = (currentIndex + 1) % routePoints.size();
                handler.postDelayed(this, 3000);
            }
        };
        handler.post(stepRunnable);
    }

    // Skenario 2 Demo: posisikan 1 bot ~900 meter di belakang Host
    public void triggerLaggingBot(String roomCode, double hostLat, double hostLng) {
        if (roomCode == null) return;
        this.activeRoomCode = roomCode;
        if (activeBotCount < 1) activeBotCount = 1;
        Member laggingBot = new Member(
                "bot_demo_1",
                "Bot Rider 1",
                "",
                "MOTOR",
                hostLat - 0.008,
                hostLng - 0.004,
                20f,
                90f,
                "OK",
                System.currentTimeMillis()
        );
        roomManager.upsertMember(roomCode, laggingBot);
    }

    public void stopSimulation() {
        isRunning = false;
        handler.removeCallbacksAndMessages(null);
        if (activeRoomCode != null && activeBotCount > 0) {
            for (int i = 1; i <= activeBotCount; i++) {
                roomManager.leaveRoom(activeRoomCode, "bot_demo_" + i);
            }
        }
        activeBotCount = 0;
    }
}
