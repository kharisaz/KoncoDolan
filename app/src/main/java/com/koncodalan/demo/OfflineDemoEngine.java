package com.koncodalan.demo;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.util.Constants;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.osmdroid.util.GeoPoint;

/**
 * Mesin Mode Simulasi 100% Offline (In-Memory Sandbox).
 * Terpisah total dari FirebaseRoomManager sehingga tidak pernah mencemari room nyata
 * atau bentrok dengan Firebase Security Rules.
 */
public class OfflineDemoEngine {

    public static final String DEMO_ROOM_CODE = "SIM001";
    public static final String DEMO_HOST_UID = "sim_host_self";

    private static final String[] BOT_NAMES = {"Budi", "Raka", "Dina", "Fajar", "Gilang"};
    private static final String[] BOT_VEHICLES = {"MOTOR", "MOBIL", "MOTOR", "MOBIL", "MOTOR"};

    public interface DemoStateListener {
        void onMembersChanged(List<Member> members);
        void onTransitsChanged(List<TransitPoint> transits);
        void onHazardsChanged(List<Hazard> hazards);
        void onBroadcast(String sender, String message);
        void onSweeperChanged(String sweeperUid);
        void onSimulatedCrash();
        void onHostSimulatedPosition(double lat, double lng, float speedKmh, float bearing);
    }

    private final List<GeoPoint> fallbackRoute = new ArrayList<>();
    private final Handler handler;
    private final List<Member> botMembers = new ArrayList<>();
    private final List<TransitPoint> transits = new ArrayList<>();
    private final List<Hazard> hazards = new ArrayList<>();

    private List<GeoPoint> activePoints = new ArrayList<>();
    private DemoStateListener listener;
    private Member hostMember;
    private int activeBotCount = 2;
    private int currentIndex = 0;
    private boolean running = false;
    private boolean autoDriveEnabled = true;
    private boolean reachedDestination = false;
    private boolean bot1Overridden = false;
    private Member overriddenBot1 = null;

    public OfflineDemoEngine(Context context) {
        this.handler = new Handler(Looper.getMainLooper());
        loadRouteFromAssets(context);
    }

    /** Konstruktor headless khusus unit test tanpa Android Context/Looper. */
    OfflineDemoEngine() {
        this.handler = null;
    }

    private void loadRouteFromAssets(Context context) {
        try (InputStream is = context.getAssets().open("mock_route.json")) {
            byte[] buffer = new byte[is.available()];
            int read = is.read(buffer);
            if (read <= 0) return;
            String json = new String(buffer, 0, read, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray waypoints = root.getAsJsonArray("waypoints");
            for (int i = 0; i < waypoints.size(); i++) {
                JsonObject pt = waypoints.get(i).getAsJsonObject();
                fallbackRoute.add(new GeoPoint(pt.get("lat").getAsDouble(), pt.get("lng").getAsDouble()));
            }
        } catch (Exception ignored) {}
    }

    private List<GeoPoint> buildLocalLoopRoute(double centerLat, double centerLng) {
        List<GeoPoint> loop = new ArrayList<>();
        double radius = 0.004;
        int steps = 28;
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

    public boolean isRunning() {
        return running;
    }

    public boolean isAutoDriveEnabled() {
        return autoDriveEnabled;
    }

    public int getActiveBotCount() {
        return activeBotCount;
    }

    public boolean hasApprovedTransit() {
        for (TransitPoint tp : transits) {
            if ("APPROVED".equals(tp.getStatus())) return true;
        }
        return false;
    }

    public void setAutoDriveEnabled(boolean enabled) {
        if (!running) return;
        this.autoDriveEnabled = enabled;
    }

    public void toggleAutoDrive() {
        if (!running) return;
        if (reachedDestination) {
            restartRoute();
            return;
        }
        autoDriveEnabled = !autoDriveEnabled;
        if (listener != null) {
            listener.onBroadcast("Mode Simulasi", autoDriveEnabled
                    ? "Auto-Drive dilanjutkan. Rombongan kembali melaju."
                    : "Auto-Drive dijeda. Posisi rombongan ditahan sementara.");
        }
    }

    public void restartRoute() {
        if (!running) return;
        reachedDestination = false;
        autoDriveEnabled = true;
        bot1Overridden = false;
        overriddenBot1 = null;
        currentIndex = Math.min(activeBotCount + 1, Math.max(0, activePoints.size() - 1));
        stepOnce();
        if (listener != null) {
            listener.onBroadcast("Mode Simulasi", "Perjalanan simulasi diulang dari awal rute.");
        }
    }

    public void startSandbox(String hostName, double hostLat, double hostLng,
                             List<GeoPoint> osrmRoute, int initialBotCount,
                             DemoStateListener listener) {
        stopSandbox();
        this.listener = listener;
        this.activeBotCount = Math.max(1, Math.min(initialBotCount, BOT_NAMES.length));
        this.autoDriveEnabled = true;
        this.reachedDestination = false;
        this.bot1Overridden = false;
        this.overriddenBot1 = null;
        this.transits.clear();
        this.hazards.clear();

        this.hostMember = new Member(
                DEMO_HOST_UID,
                hostName != null && !hostName.isEmpty() ? hostName : "Saya (Host)",
                "",
                "MOTOR",
                hostLat,
                hostLng,
                0f,
                0f,
                Constants.STATUS_OK,
                System.currentTimeMillis()
        );

        updateRoutePoints(osrmRoute, hostLat, hostLng);
        this.running = true;
        this.currentIndex = Math.min(activeBotCount + 1, Math.max(0, activePoints.size() - 1));

        if (handler != null) {
            handler.post(tickRunnable);
        } else {
            stepOnce();
        }
        if (listener != null) {
            listener.onTransitsChanged(new ArrayList<>(transits));
            listener.onHazardsChanged(new ArrayList<>(hazards));
            listener.onBroadcast("Mode Simulasi", "Sandbox offline aktif (" + activeBotCount
                    + " rider + Auto-Drive). Data tidak dikirim ke server.");
        }
    }

    public void updateRoutePoints(List<GeoPoint> osrmRoute, double hostLat, double hostLng) {
        List<GeoPoint> nextPoints;
        if (osrmRoute != null && osrmRoute.size() >= 6) {
            nextPoints = new ArrayList<>();
            int stride = Math.max(1, osrmRoute.size() / 40);
            for (int i = 0; i < osrmRoute.size(); i += stride) {
                nextPoints.add(osrmRoute.get(i));
            }
            GeoPoint last = osrmRoute.get(osrmRoute.size() - 1);
            if (!nextPoints.get(nextPoints.size() - 1).equals(last)) {
                nextPoints.add(last);
            }
        } else if (hostLat != 0.0 || hostLng != 0.0) {
            nextPoints = buildLocalLoopRoute(hostLat, hostLng);
        } else {
            nextPoints = new ArrayList<>(fallbackRoute);
        }
        this.activePoints = nextPoints;
        // Clamp currentIndex agar tidak teleport saat rute berubah (misal setelah tambah/hapus singgah)
        if (!activePoints.isEmpty()) {
            this.currentIndex = Math.min(Math.max(1, this.currentIndex), activePoints.size() - 1);
        } else {
            this.currentIndex = 0;
        }
        this.reachedDestination = false;
    }

    public void updateHostTelemetry(double lat, double lng, float speedKmh, float bearing, String status) {
        if (!running || hostMember == null) return;
        // Saat Auto-Drive aktif, jangan timpa posisi simulasi Host dengan GPS indoor yang diam 0 km/j
        if (!autoDriveEnabled) {
            hostMember.setLat(lat);
            hostMember.setLng(lng);
            hostMember.setSpeed(speedKmh);
            hostMember.setBearing(bearing);
        }
        if (status != null) hostMember.setStatus(status);
        hostMember.setLastUpdated(System.currentTimeMillis());
        hostMember.setOnline(true);
        emitMembers();
    }

    public void setBotCount(int count) {
        if (!running) return;
        this.activeBotCount = Math.max(1, Math.min(count, BOT_NAMES.length));
        this.bot1Overridden = false;
        this.overriddenBot1 = null;
        stepOnce();
        if (listener != null) {
            listener.onBroadcast("Mode Simulasi", "Jumlah rider simulasi diubah menjadi " + activeBotCount + " orang.");
        }
    }

    private GeoPoint getPointAheadOnRoute(int stepsAhead) {
        if (activePoints.isEmpty()) {
            return new GeoPoint(hostMember.getLat() + 0.003, hostMember.getLng() + 0.002);
        }
        int idx = Math.min(currentIndex + stepsAhead, activePoints.size() - 1);
        return activePoints.get(idx);
    }

    private GeoPoint getPointBehindOnRoute(int stepsBehind) {
        if (activePoints.isEmpty()) {
            return new GeoPoint(hostMember.getLat() - 0.008, hostMember.getLng() - 0.004);
        }
        int idx = Math.max(0, currentIndex - stepsBehind);
        return activePoints.get(idx);
    }

    private void applyOverriddenBot1Now() {
        if (overriddenBot1 == null) return;
        if (botMembers.isEmpty()) {
            botMembers.add(overriddenBot1);
        } else {
            botMembers.set(0, overriddenBot1);
        }
        emitMembers();
    }

    public void triggerLaggingBot() {
        if (!running || hostMember == null) return;
        bot1Overridden = true;
        // Letakkan Budi jauh di belakang rute agar realistis & memicu ConvoyMonitor secara alami (tanpa alert ganda)
        GeoPoint behind = getPointBehindOnRoute(14);
        double lagLat = behind.getLatitude() - 0.0065;
        double lagLng = behind.getLongitude() - 0.0040;
        overriddenBot1 = new Member(
                "sim_bot_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                lagLat, lagLng,
                22f, hostMember.getBearing(), Constants.STATUS_OK, System.currentTimeMillis()
        );
        applyOverriddenBot1Now();
    }

    public void triggerBotStopped() {
        if (!running || hostMember == null) return;
        bot1Overridden = true;
        GeoPoint behind = getPointBehindOnRoute(3);
        overriddenBot1 = new Member(
                "sim_bot_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                behind.getLatitude(), behind.getLongitude(),
                0f, hostMember.getBearing(), Constants.STATUS_STOPPED, System.currentTimeMillis()
        );
        applyOverriddenBot1Now();
    }

    public void triggerBotSignalLost() {
        if (!running || hostMember == null) return;
        bot1Overridden = true;
        long twoMinAgo = System.currentTimeMillis() - 135_000L;
        GeoPoint behind = getPointBehindOnRoute(4);
        overriddenBot1 = new Member(
                "sim_bot_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                behind.getLatitude(), behind.getLongitude(),
                0f, hostMember.getBearing(), Constants.STATUS_OK, twoMinAgo
        );
        overriddenBot1.setOnline(false);
        applyOverriddenBot1Now();
        if (listener != null) {
            listener.onBroadcast("Monitor Konvoi", "Sinyal Budi terputus > 1 menit. Menampilkan Last Known Location.");
        }
    }

    public void triggerBotSos() {
        if (!running || hostMember == null) return;
        bot1Overridden = true;
        GeoPoint behind = getPointBehindOnRoute(2);
        overriddenBot1 = new Member(
                "sim_bot_1", BOT_NAMES[0], "", BOT_VEHICLES[0],
                behind.getLatitude(), behind.getLongitude(),
                0f, 0f, Constants.STATUS_SOS, System.currentTimeMillis()
        );
        applyOverriddenBot1Now();
        if (listener != null) {
            listener.onBroadcast("DARURAT SOS", BOT_NAMES[0] + " memicu sinyal darurat SOS (Simulasi)!");
        }
    }

    public void triggerBotTransitRequest() {
        if (!running || hostMember == null) return;
        // Letakkan titik singgah TEPAT di atas rute OSRM beberapa langkah di depan Host!
        GeoPoint onRouteAhead = getPointAheadOnRoute(6);
        TransitPoint tp = new TransitPoint(
                "sim_tr_" + UUID.randomUUID().toString().substring(0, 6),
                "SPBU Pertamina (Sejalur)",
                "SPBU",
                onRouteAhead.getLatitude(),
                onRouteAhead.getLongitude(),
                "sim_bot_1",
                BOT_NAMES[0],
                "PENDING",
                System.currentTimeMillis()
        );
        transits.add(tp);
        if (listener != null) {
            listener.onTransitsChanged(new ArrayList<>(transits));
        }
    }

    /**
     * Simulasi langsung tiba di titik singgah aktif (<= 60m) untuk menguji fitur
     * auto-hapus singgah & promosi rute lanjutan (shade redup) menjadi rute utama warna penuh.
     */
    public boolean simulateArriveAtActiveTransit() {
        if (!running || hostMember == null) return false;
        TransitPoint approved = null;
        for (TransitPoint tp : transits) {
            if ("APPROVED".equals(tp.getStatus())) {
                approved = tp;
                break;
            }
        }
        if (approved == null) return false;

        hostMember.setLat(approved.getLat());
        hostMember.setLng(approved.getLng());
        hostMember.setSpeed(18f);
        hostMember.setLastUpdated(System.currentTimeMillis());
        emitMembers();
        if (listener != null) {
            listener.onHostSimulatedPosition(approved.getLat(), approved.getLng(), 18f, hostMember.getBearing());
        }
        return true;
    }

    public void addTransit(TransitPoint tp) {
        if (!running) return;
        if (tp.getId() == null) {
            tp.setId("sim_tr_" + UUID.randomUUID().toString().substring(0, 6));
        }
        transits.add(tp);
        if (listener != null) {
            listener.onTransitsChanged(new ArrayList<>(transits));
        }
    }

    public void updateTransitStatus(String id, String status) {
        if (!running || id == null) return;
        for (TransitPoint tp : transits) {
            if (id.equals(tp.getId())) {
                tp.setStatus(status);
                break;
            }
        }
        if (listener != null) {
            listener.onTransitsChanged(new ArrayList<>(transits));
        }
    }

    public void clearTransits() {
        if (!running) return;
        transits.clear();
        if (listener != null) {
            listener.onTransitsChanged(new ArrayList<>(transits));
        }
    }

    public void triggerBotHazard() {
        if (!running || hostMember == null) return;
        GeoPoint ahead = getPointAheadOnRoute(4);
        addHazard(new Hazard(
                "sim_hz_" + UUID.randomUUID().toString().substring(0, 6),
                "LUBANG",
                ahead.getLatitude(),
                ahead.getLongitude(),
                BOT_NAMES[0],
                System.currentTimeMillis()
        ));
        if (listener != null) {
            listener.onBroadcast(BOT_NAMES[0], "Hati-hati rombongan belakang, ada jalan berlubang di depan!");
        }
    }

    public void addHazard(Hazard hazard) {
        if (!running) return;
        if (hazard.getId() == null) {
            hazard.setId("sim_hz_" + UUID.randomUUID().toString().substring(0, 6));
        }
        hazards.add(hazard);
        if (listener != null) {
            listener.onHazardsChanged(new ArrayList<>(hazards));
        }
    }

    public void triggerSimulatedCrash() {
        if (!running || listener == null) return;
        listener.onSimulatedCrash();
    }

    public void assignSweeper(String uid) {
        if (!running || listener == null) return;
        listener.onSweeperChanged(uid);
    }

    public void sendBroadcast(String sender, String message) {
        if (!running || listener == null) return;
        listener.onBroadcast(sender, message);
    }

    public void recoverAllBots() {
        if (!running) return;
        bot1Overridden = false;
        overriddenBot1 = null;
        if (reachedDestination) {
            reachedDestination = false;
            currentIndex = Math.min(activeBotCount + 1, Math.max(0, activePoints.size() - 1));
        }
        autoDriveEnabled = true;
        if (hostMember != null) hostMember.setStatus(Constants.STATUS_OK);
        stepOnce();
        if (listener != null) {
            listener.onBroadcast("Mode Simulasi", "Semua rider virtual kembali rapi (OK) & Auto-Drive aktif.");
        }
    }

    public void stopSandbox() {
        running = false;
        autoDriveEnabled = true;
        reachedDestination = false;
        bot1Overridden = false;
        overriddenBot1 = null;
        if (handler != null) handler.removeCallbacksAndMessages(null);
        botMembers.clear();
        transits.clear();
        hazards.clear();
        hostMember = null;
        listener = null;
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (autoDriveEnabled && !reachedDestination) {
                stepOnce();
            }
            if (handler != null) handler.postDelayed(this, 1800L);
        }
    };

    private void stepOnce() {
        if (activePoints.isEmpty()) return;
        int n = activePoints.size();

        // 1. Gerakkan Host (Saya) di posisi terdepan rute
        int hostIdx = Math.min(currentIndex, n - 1);
        int hostPrevIdx = Math.max(0, hostIdx - 1);
        GeoPoint hostPt = activePoints.get(hostIdx);
        GeoPoint hostPrevPt = activePoints.get(hostPrevIdx);
        float hostBearing = hostIdx > hostPrevIdx
                ? calculateBearing(hostPrevPt, hostPt)
                : (hostMember != null ? hostMember.getBearing() : 0f);
        float hostSpeed = reachedDestination ? 0f : (44f + (currentIndex % 7));

        if (hostMember != null) {
            hostMember.setLat(hostPt.getLatitude());
            hostMember.setLng(hostPt.getLongitude());
            hostMember.setSpeed(hostSpeed);
            hostMember.setBearing(hostBearing);
            hostMember.setLastUpdated(System.currentTimeMillis());
            hostMember.setOnline(true);
        }

        // 2. Gerakkan bot mengikuti rapi 1..k langkah di belakang Host
        botMembers.clear();
        for (int i = 0; i < activeBotCount; i++) {
            if (i == 0 && bot1Overridden && overriddenBot1 != null) {
                // Segarkan lastUpdated untuk bot yang tetap online (STOPPED/LAGGING/SOS)
                // agar tidak salah dianggap Sinyal Hilang di detik ke-61
                if (overriddenBot1.isOnline()) {
                    overriddenBot1.setLastUpdated(System.currentTimeMillis());
                }
                botMembers.add(overriddenBot1);
                continue;
            }
            int idx = Math.max(0, hostIdx - (i + 1));
            int prevIdx = Math.max(0, idx - 1);
            GeoPoint pt = activePoints.get(idx);
            GeoPoint prevPt = activePoints.get(prevIdx);
            float bearing = idx > prevIdx ? calculateBearing(prevPt, pt) : hostBearing;
            float speed = reachedDestination ? 0f : (41f + ((i * 2 + currentIndex) % 8));

            Member bot = new Member(
                    "sim_bot_" + (i + 1),
                    BOT_NAMES[i],
                    "",
                    BOT_VEHICLES[i],
                    pt.getLatitude(),
                    pt.getLongitude(),
                    speed,
                    bearing,
                    Constants.STATUS_OK,
                    System.currentTimeMillis()
            );
            botMembers.add(bot);
        }

        emitMembers();
        if (listener != null && hostMember != null) {
            listener.onHostSimulatedPosition(hostPt.getLatitude(), hostPt.getLongitude(), hostSpeed, hostBearing);
        }

        // 3. Berhenti halus saat tiba di tujuan (tidak teleport ke awal!)
        if (currentIndex >= n - 1) {
            reachedDestination = true;
            autoDriveEnabled = false;
            if (listener != null) {
                listener.onBroadcast("Mode Simulasi", "Tiba di tujuan simulasi! Buka Panel untuk mengulang rute.");
            }
        } else {
            currentIndex++;
        }
    }

    private void emitMembers() {
        if (!running || listener == null) return;
        List<Member> all = new ArrayList<>();
        if (hostMember != null) all.add(hostMember);
        all.addAll(botMembers);
        listener.onMembersChanged(all);
    }
}
