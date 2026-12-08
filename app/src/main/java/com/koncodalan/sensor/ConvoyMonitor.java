package com.koncodalan.sensor;

import com.koncodalan.model.Member;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ConvoyMonitor {

    public interface MonitorListener {
        void onMemberSeparated(Member member, float distanceMeters);
        void onMemberStoppedTooLong(Member member);
    }

    public static final float SEPARATION_METERS = 1000f;        // > 1 km dianggap keluar/terpisah dari rombongan
    public static final long SEPARATION_DURATION_MS = 30_000L;  // 30 detik
    public static final long STOPPED_DURATION_MS = 120_000L;    // 2 menit
    public static final long ALERT_COOLDOWN_MS = 60_000L;       // jeda 60 detik antar alert

    private final Map<String, Long> separatedSince = new HashMap<>();
    private final Map<String, Long> stoppedSince = new HashMap<>();
    private final Map<String, Long> lastAlertTime = new HashMap<>();

    public void evaluate(String hostUid, List<Member> members, MonitorListener listener) {
        evaluateAt(hostUid, members, System.currentTimeMillis(), listener);
    }

    public void evaluateAt(String hostUid, List<Member> members, long now, MonitorListener listener) {
        if (hostUid == null || members == null || listener == null) return;

        Member host = null;
        for (Member m : members) {
            if (hostUid.equals(m.getUid())) {
                host = m;
                break;
            }
        }
        if (host == null) return;

        for (Member m : members) {
            if (m.getUid() == null || hostUid.equals(m.getUid())) continue;
            if ("SOS".equals(m.getStatus())) continue;

            // 1. Cek terpisah > 1 km (1000 m) selama > 30 detik
            float distance = distanceMeters(host.getLat(), host.getLng(), m.getLat(), m.getLng());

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

    public static float distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double earthRadius = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return (float) (2.0 * earthRadius * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a)));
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
