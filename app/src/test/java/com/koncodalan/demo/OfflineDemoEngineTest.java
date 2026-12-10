package com.koncodalan.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class OfflineDemoEngineTest {

    private static class CapturingListener implements OfflineDemoEngine.DemoStateListener {
        List<Member> members = new ArrayList<>();
        List<TransitPoint> transits = new ArrayList<>();
        List<Hazard> hazards = new ArrayList<>();
        List<String> broadcasts = new ArrayList<>();
        String sweeperUid;
        boolean crashTriggered = false;
        double lastHostLat, lastHostLng;

        @Override public void onMembersChanged(List<Member> members) { this.members = members; }
        @Override public void onTransitsChanged(List<TransitPoint> transits) { this.transits = transits; }
        @Override public void onHazardsChanged(List<Hazard> hazards) { this.hazards = hazards; }
        @Override public void onBroadcast(String sender, String message) { broadcasts.add(sender + ": " + message); }
        @Override public void onSweeperChanged(String sweeperUid) { this.sweeperUid = sweeperUid; }
        @Override public void onSimulatedCrash() { crashTriggered = true; }
        @Override public void onHostSimulatedPosition(double lat, double lng, float speedKmh, float bearing) {
            this.lastHostLat = lat;
            this.lastHostLng = lng;
        }
    }

    @Test
    public void startSandbox_andSetBotCount_buildsValidFormationAndClampsBounds() {
        OfflineDemoEngine engine = new OfflineDemoEngine();
        CapturingListener l = new CapturingListener();

        engine.startSandbox("Kharis", -7.2823, 112.7949, null, 2, l);
        assertTrue(engine.isRunning());
        assertTrue(engine.isAutoDriveEnabled());
        assertEquals(2, engine.getActiveBotCount());
        assertEquals(3, l.members.size()); // 1 Host + 2 bots

        engine.setBotCount(5);
        assertEquals(5, engine.getActiveBotCount());
        assertEquals(6, l.members.size()); // 1 Host + 5 bots

        // Clamp upper & lower bounds
        engine.setBotCount(99);
        assertEquals(5, engine.getActiveBotCount());
        engine.setBotCount(0);
        assertEquals(1, engine.getActiveBotCount());

        engine.stopSandbox();
        assertFalse(engine.isRunning());
    }

    @Test
    public void scenarios_laggingStoppedSignalLostSosHazardCrashAndRecover() {
        OfflineDemoEngine engine = new OfflineDemoEngine();
        CapturingListener l = new CapturingListener();
        engine.startSandbox("Host", -7.2823, 112.7949, null, 3, l);

        // 1. Lagging bot -> Budi jauh di belakang Host (> 500m)
        engine.triggerLaggingBot();
        Member host = l.members.get(0);
        Member bot1 = l.members.get(1);
        float gap = RoomCodeUtil.distanceMeters(host.getLat(), host.getLng(), bot1.getLat(), bot1.getLng());
        assertTrue("Lagging bot should be > 500m behind host, got " + gap, gap > 500f);

        // 2. Stopped bot
        engine.triggerBotStopped();
        assertEquals(Constants.STATUS_STOPPED, l.members.get(1).getStatus());
        assertEquals(0f, l.members.get(1).getSpeed(), 0.01f);

        // 3. Signal lost
        engine.triggerBotSignalLost();
        assertFalse(l.members.get(1).isOnline());
        assertTrue(ConvoyMonitor.isStaleMember(l.members.get(1), System.currentTimeMillis()));

        // 4. Bot SOS -> status SOS + broadcast DARURAT SOS
        engine.triggerBotSos();
        assertEquals(Constants.STATUS_SOS, l.members.get(1).getStatus());
        assertTrue(l.broadcasts.get(l.broadcasts.size() - 1).startsWith("DARURAT SOS:"));

        // 5. Hazard & Crash
        engine.triggerBotHazard();
        assertEquals(1, l.hazards.size());
        assertEquals("LUBANG", l.hazards.get(0).getType());

        engine.triggerSimulatedCrash();
        assertTrue(l.crashTriggered);

        // 6. Recover all bots -> semua kembali OK & online
        engine.recoverAllBots();
        for (Member m : l.members) {
            assertEquals(Constants.STATUS_OK, m.getStatus());
            assertTrue(m.isOnline());
        }
    }

    @Test
    public void transitWorkflow_requestSpbuApproveArriveAndClear() {
        OfflineDemoEngine engine = new OfflineDemoEngine();
        CapturingListener l = new CapturingListener();
        engine.startSandbox("Host", -7.2823, 112.7949, null, 2, l);

        // Belum ada transit APPROVED -> simulateArriveAtActiveTransit mengembalikan false
        assertFalse(engine.simulateArriveAtActiveTransit());

        // Trigger request singgah -> harus kategori SPBU (konsisten dengan tombol & ikon)
        engine.triggerBotTransitRequest();
        assertEquals(1, l.transits.size());
        TransitPoint tp = l.transits.get(0);
        assertEquals("SPBU", tp.getCategory());
        assertEquals("PENDING", tp.getStatus());

        // Setujui transit -> sekarang simulateArriveAtActiveTransit harus true & memindahkan Host
        engine.updateTransitStatus(tp.getId(), "APPROVED");
        assertTrue(engine.simulateArriveAtActiveTransit());
        assertEquals(tp.getLat(), l.lastHostLat, 0.0001);
        assertEquals(tp.getLng(), l.lastHostLng, 0.0001);

        // Bersihkan transit
        engine.clearTransits();
        assertTrue(l.transits.isEmpty());
    }

    @Test
    public void autoDriveToggle_andRestartRoute_workCleanly() {
        OfflineDemoEngine engine = new OfflineDemoEngine();
        CapturingListener l = new CapturingListener();
        engine.startSandbox("Host", -7.2823, 112.7949, null, 2, l);

        assertTrue(engine.isAutoDriveEnabled());
        engine.toggleAutoDrive();
        assertFalse(engine.isAutoDriveEnabled());

        engine.restartRoute();
        assertTrue("Restarting route should re-enable Auto-Drive", engine.isAutoDriveEnabled());
    }
}
