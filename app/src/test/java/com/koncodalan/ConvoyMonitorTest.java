package com.koncodalan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.koncodalan.model.Member;
import com.koncodalan.sensor.ConvoyMonitor;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class ConvoyMonitorTest {

    private Member makeMember(String uid, double lat, double lng, float speed, String status, long lastUpdated, boolean online) {
        Member m = new Member(uid, uid, "", "MOTOR", lat, lng, speed, 0f, status, lastUpdated);
        m.setOnline(online);
        return m;
    }

    @Test
    public void distanceMeters_isAccurate() {
        float dist = ConvoyMonitor.distanceMeters(-7.2823, 112.7949, -7.2913, 112.7949);
        assertTrue("Expected ~1000m, got " + dist, dist > 950f && dist < 1050f);
    }

    @Test
    public void memberSeparatedMoreThan1KmFor30s_triggersAlertAndSingleTransitSuggestion() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger sepCount = new AtomicInteger();
        AtomicInteger transitCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                sepCount.incrementAndGet();
                if (shouldSuggestTransit) transitCount.incrementAndGet();
            }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };

        // ~1.33 km apart, fresh GPS
        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 10_000L, true),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK", 10_000L, true)
        );
        monitor.evaluateAt("host", members, 10_000L, listener);
        assertEquals(0, sepCount.get());

        // Refresh timestamps so members stay fresh
        members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 40_000L, true),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK", 40_000L, true)
        );
        monitor.evaluateAt("host", members, 41_000L, listener);
        assertEquals(1, sepCount.get());
        assertEquals(1, transitCount.get());

        // Within 60s cooldown -> no alert
        members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 60_000L, true),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK", 60_000L, true)
        );
        monitor.evaluateAt("host", members, 60_000L, listener);
        assertEquals(1, sepCount.get());

        // Past cooldown -> alerts again, but DOES NOT spam transit suggestion
        members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 102_000L, true),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK", 102_000L, true)
        );
        monitor.evaluateAt("host", members, 102_000L, listener);
        assertEquals(2, sepCount.get());
        assertEquals("Should only suggest AI transit once per separation episode", 1, transitCount.get());
    }

    @Test
    public void staleOfflineMember_triggersSignalLostOnceAndSkipsSeparationAlert() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger sepCount = new AtomicInteger();
        AtomicInteger lostCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                sepCount.incrementAndGet();
            }
            @Override public void onMemberStoppedTooLong(Member member) {}
            @Override public void onMemberSignalLost(Member member) { lostCount.incrementAndGet(); }
        };

        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 45f, "OK", 200_000L, true),
                makeMember("m1", -7.2990, 112.7949, 0f, "OK", 50_000L, false) // offline & stale
        );
        monitor.evaluateAt("host", members, 200_000L, listener);
        monitor.evaluateAt("host", members, 250_000L, listener);
        assertEquals(0, sepCount.get());
        assertEquals("Signal lost should fire once until member reconnects", 1, lostCount.get());
    }

    @Test
    public void staleHostGps_doesNotMarkMembersSeparated() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicBoolean anyAlert = new AtomicBoolean(false);
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                anyAlert.set(true);
            }
            @Override public void onMemberStoppedTooLong(Member member) { anyAlert.set(true); }
        };

        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 10_000L, true), // host stale at 200s
                makeMember("m1", -7.2990, 112.7949, 40f, "OK", 200_000L, true)
        );
        monitor.evaluateAt("host", members, 200_000L, listener);
        monitor.evaluateAt("host", members, 240_000L, listener);
        assertFalse(anyAlert.get());
    }

    @Test
    public void customSeparationThreshold_isRespected() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        monitor.setSeparationThresholdMeters(500f);
        AtomicInteger sepCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                sepCount.incrementAndGet();
            }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };

        // ~670m apart (> 500m custom threshold, < 1000m default)
        List<Member> mT0 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 10_000L, true),
                makeMember("m1", -7.2883, 112.7949, 40f, "OK", 10_000L, true)
        );
        List<Member> mT1 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK", 45_000L, true),
                makeMember("m1", -7.2883, 112.7949, 40f, "OK", 45_000L, true)
        );
        monitor.evaluateAt("host", mT0, 10_000L, listener);
        monitor.evaluateAt("host", mT1, 45_000L, listener);
        assertEquals(1, sepCount.get());
    }

    @Test
    public void longIntactConvoy_doesNotFalseAlarmRearRider() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        monitor.setSeparationThresholdMeters(500f);
        AtomicInteger sepCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                sepCount.incrementAndGet();
            }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };

        // 5 kendaraan berjarak ~220m antar-anggota (ekor ~880m dari Host > 500m, tapi formasi utuh!)
        List<Member> t0 = Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m1", -7.2820, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m2", -7.2840, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m3", -7.2860, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m4", -7.2880, 112.7949, 45f, "OK", 10_000L, true)
        );
        List<Member> t1 = Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 50_000L, true),
                makeMember("m1", -7.2820, 112.7949, 45f, "OK", 50_000L, true),
                makeMember("m2", -7.2840, 112.7949, 45f, "OK", 50_000L, true),
                makeMember("m3", -7.2860, 112.7949, 45f, "OK", 50_000L, true),
                makeMember("m4", -7.2880, 112.7949, 45f, "OK", 50_000L, true)
        );
        monitor.evaluateAt("host", t0, 10_000L, listener);
        monitor.evaluateAt("host", t1, 50_000L, listener);
        assertEquals("Intact long convoy must not trigger false separation", 0, sepCount.get());
    }

    @Test
    public void memberStopped2MinWhileHostMoving_triggersStopped() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger stopCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {}
            @Override public void onMemberStoppedTooLong(Member member) { stopCount.incrementAndGet(); }
        };

        List<Member> t1 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 45f, "OK", 1_000L, true),
                makeMember("m1", -7.2840, 112.7949, 0f, "OK", 1_000L, true)
        );
        List<Member> t2 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 45f, "OK", 125_000L, true),
                makeMember("m1", -7.2840, 112.7949, 0f, "OK", 125_000L, true)
        );
        monitor.evaluateAt("host", t1, 1_000L, listener);
        assertEquals(0, stopCount.get());
        monitor.evaluateAt("host", t2, 125_000L, listener);
        assertEquals(1, stopCount.get());
    }

    @Test
    public void hostStopped_doesNotFalseAlarmStoppedMember() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger stopCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {}
            @Override public void onMemberStoppedTooLong(Member member) { stopCount.incrementAndGet(); }
        };

        // Lampu merah / istirahat: Host dan m1 sama-sama berhenti (speed 0) > 2 menit
        List<Member> t1 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 0f, "OK", 1_000L, true),
                makeMember("m1", -7.2825, 112.7949, 0f, "OK", 1_000L, true)
        );
        List<Member> t2 = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 0f, "OK", 150_000L, true),
                makeMember("m1", -7.2825, 112.7949, 0f, "OK", 150_000L, true)
        );
        monitor.evaluateAt("host", t1, 1_000L, listener);
        monitor.evaluateAt("host", t2, 150_000L, listener);
        assertEquals("Both stopped at traffic light must not alert", 0, stopCount.get());
    }

    @Test
    public void memberRejoinsFormation_resetsTransitSuggestionForNextEpisode() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger transitSuggestions = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override
            public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                if (shouldSuggestTransit) transitSuggestions.incrementAndGet();
            }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };

        // Insiden 1: m1 tertinggal > 1km selama 35s
        monitor.evaluateAt("host", Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m1", -7.2950, 112.7949, 40f, "OK", 10_000L, true)
        ), 10_000L, listener);
        monitor.evaluateAt("host", Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 45_000L, true),
                makeMember("m1", -7.2950, 112.7949, 40f, "OK", 45_000L, true)
        ), 45_000L, listener);
        assertEquals(1, transitSuggestions.get());

        // m1 berhasil menyusul kembali (< 100m)
        monitor.evaluateAt("host", Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 80_000L, true),
                makeMember("m1", -7.2805, 112.7949, 45f, "OK", 80_000L, true)
        ), 80_000L, listener);

        // Insiden 2: m1 terpisah lagi setelah cooldown -> harus boleh menyarankan transit baru
        monitor.evaluateAt("host", Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 120_000L, true),
                makeMember("m1", -7.2950, 112.7949, 40f, "OK", 120_000L, true)
        ), 120_000L, listener);
        monitor.evaluateAt("host", Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 160_000L, true),
                makeMember("m1", -7.2950, 112.7949, 40f, "OK", 160_000L, true)
        ), 160_000L, listener);
        assertEquals(2, transitSuggestions.get());
    }

    @Test
    public void sosMember_isExcludedFromSeparationAndStoppedAlerts() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicBoolean anyAlert = new AtomicBoolean(false);
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member m, float d, boolean s) { anyAlert.set(true); }
            @Override public void onMemberStoppedTooLong(Member m) { anyAlert.set(true); }
            @Override public void onMemberSignalLost(Member m) { anyAlert.set(true); }
        };

        List<Member> t0 = Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 10_000L, true),
                makeMember("m1", -7.3000, 112.7949, 0f, "SOS", 10_000L, true)
        );
        List<Member> t1 = Arrays.asList(
                makeMember("host", -7.2800, 112.7949, 45f, "OK", 160_000L, true),
                makeMember("m1", -7.3000, 112.7949, 0f, "SOS", 160_000L, true)
        );
        monitor.evaluateAt("host", t0, 10_000L, listener);
        monitor.evaluateAt("host", t1, 160_000L, listener);
        assertFalse("SOS member must not be downgraded to separation/stopped alert", anyAlert.get());
    }
}
