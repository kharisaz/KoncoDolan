package com.koncodalan;

import static org.junit.Assert.assertEquals;

import com.koncodalan.model.Member;
import com.koncodalan.sensor.ConvoyMonitor;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class ConvoyMonitorTest {

    private Member makeMember(String uid, double lat, double lng, float speed, String status) {
        return new Member(uid, uid, "", "MOTOR", lat, lng, speed, 0f, status, 0L);
    }

    @Test
    public void memberWithinOneKm_neverTriggersSeparated() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger sepCount = new AtomicInteger();
        // ~780 m apart (< 1000 m)
        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK"),
                makeMember("m1", -7.2893, 112.7949, 40f, "OK")
        );
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters) { sepCount.incrementAndGet(); }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };
        monitor.evaluateAt("host", members, 1_000L, listener);
        monitor.evaluateAt("host", members, 65_000L, listener);
        assertEquals(0, sepCount.get());
    }

    @Test
    public void memberBeyondOneKmFor30s_triggersOnceWithCooldown() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger sepCount = new AtomicInteger();
        // ~1.33 km apart (> 1000 m)
        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK"),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK")
        );
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters) { sepCount.incrementAndGet(); }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };
        monitor.evaluateAt("host", members, 10_000L, listener);
        monitor.evaluateAt("host", members, 30_000L, listener); // baru 20 detik -> belum trigger
        assertEquals(0, sepCount.get());
        monitor.evaluateAt("host", members, 41_000L, listener); // 31 detik -> trigger ke-1
        assertEquals(1, sepCount.get());
        monitor.evaluateAt("host", members, 60_000L, listener); // masih dalam cooldown 60 dtk -> tidak spam
        assertEquals(1, sepCount.get());
        monitor.evaluateAt("host", members, 102_000L, listener); // lewat cooldown -> boleh trigger lagi
        assertEquals(2, sepCount.get());
    }

    @Test
    public void memberCatchesUpBefore30s_resetsTimer() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger sepCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters) { sepCount.incrementAndGet(); }
            @Override public void onMemberStoppedTooLong(Member member) {}
        };
        List<Member> far = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK"),
                makeMember("m1", -7.2943, 112.7949, 40f, "OK")
        );
        List<Member> close = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 40f, "OK"),
                makeMember("m1", -7.2830, 112.7949, 40f, "OK")
        );
        monitor.evaluateAt("host", far, 10_000L, listener);
        monitor.evaluateAt("host", close, 25_000L, listener); // mendekat -> reset
        monitor.evaluateAt("host", far, 30_000L, listener);   // mulai timer baru di 30s
        monitor.evaluateAt("host", far, 50_000L, listener);   // baru 20s dari reset -> belum trigger
        assertEquals(0, sepCount.get());
    }

    @Test
    public void memberStopped2MinWhileHostMoving_triggersStopped() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger stopCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters) {}
            @Override public void onMemberStoppedTooLong(Member member) { stopCount.incrementAndGet(); }
        };
        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 45f, "OK"),
                makeMember("m1", -7.2840, 112.7949, 0f, "OK")
        );
        monitor.evaluateAt("host", members, 1_000L, listener);
        monitor.evaluateAt("host", members, 100_000L, listener); // belum 2 menit
        assertEquals(0, stopCount.get());
        monitor.evaluateAt("host", members, 125_000L, listener); // > 2 menit -> trigger
        assertEquals(1, stopCount.get());
    }

    @Test
    public void bothStoppedAtRedLight_doesNotTriggerStopped() {
        ConvoyMonitor monitor = new ConvoyMonitor();
        AtomicInteger stopCount = new AtomicInteger();
        ConvoyMonitor.MonitorListener listener = new ConvoyMonitor.MonitorListener() {
            @Override public void onMemberSeparated(Member member, float distanceMeters) {}
            @Override public void onMemberStoppedTooLong(Member member) { stopCount.incrementAndGet(); }
        };
        List<Member> members = Arrays.asList(
                makeMember("host", -7.2823, 112.7949, 0f, "OK"),
                makeMember("m1", -7.2825, 112.7949, 0f, "OK")
        );
        monitor.evaluateAt("host", members, 1_000L, listener);
        monitor.evaluateAt("host", members, 200_000L, listener);
        assertEquals(0, stopCount.get());
    }
}
