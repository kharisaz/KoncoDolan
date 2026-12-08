package com.koncodalan.sensor;

import android.location.Location;
import com.koncodalan.model.Member;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ConvoyMonitor {

    public interface MonitorListener {
        void onMemberSeparated(Member member, float distanceMeters);
        void onMemberStoppedTooLong(Member member);
    }

    private static final float SEPARATION_METERS = 500f;
    private static final long SEPARATION_DURATION_MS = 30_000L;  // 30 detik
    private static final long STOPPED_DURATION_MS = 120_000L;    // 2 menit
    private static final long ALERT_COOLDOWN_MS = 60_000L;       // jeda 60 detik antar alert

    private final Map<String, Long> separatedSince = new HashMap<>();
    private final Map<String, Long> stoppedSince = new HashMap<>();
    private final Map<String, Long> lastAlertTime = new HashMap<>();

    public void evaluate(String hostUid, List<Member> members, MonitorListener listener) {
        if (hostUid == null || members == null || listener == null) return;

        Member host = null;
        for (Member m : members) {
            if (hostUid.equals(m.getUid())) {
                host = m;
                break;
            }
        }
        if (host == null) return;

        long now = System.currentTimeMillis();
        float[] distResult = new float[1];

        for (Member m : members) {
            if (m.getUid() == null || hostUid.equals(m.getUid())) continue;
            if ("SOS".equals(m.getStatus())) continue;

            // 1. Cek terpisah > 500 m selama > 30 detik
            Location.distanceBetween(host.getLat(), host.getLng(), m.getLat(), m.getLng(), distResult);
            float distance = distResult[0];

            if (distance > SEPARATION_METERS) {
                Long since = separatedSince.get(m.getUid());
                if (since == null) {
                    separatedSince.put(m.getUid(), now);
                } else if (now - since >= SEPARATION_DURATION_MS && canAlert(m.getUid() + "_sep", now)) {
                    listener.onMemberSeparated(m, distance);
                }
            } else {
                separatedSince.remove(m.getUid());
            }

            // 2. Cek berhenti (speed < 1 km/j) selama > 2 menit saat Host melaju (> 5 km/j)
            if (m.getSpeed() < 1.0f && host.getSpeed() > 5.0f) {
                Long since = stoppedSince.get(m.getUid());
                if (since == null) {
                    stoppedSince.put(m.getUid(), now);
                } else if (now - since >= STOPPED_DURATION_MS && canAlert(m.getUid() + "_stop", now)) {
                    listener.onMemberStoppedTooLong(m);
                }
            } else {
                stoppedSince.remove(m.getUid());
            }
        }
    }

    private boolean canAlert(String key, long now) {
        Long last = lastAlertTime.get(key);
        if (last == null || (now - last) >= ALERT_COOLDOWN_MS) {
            lastAlertTime.put(key, now);
            return true;
        }
        return false;
    }

    public void reset() {
        separatedSince.clear();
        stoppedSince.clear();
        lastAlertTime.clear();
    }
}
