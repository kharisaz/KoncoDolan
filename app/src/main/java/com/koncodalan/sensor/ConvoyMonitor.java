package com.koncodalan.sensor;

import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Member;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Monitor formasi konvoi secara lokal pada perangkat Host:
 * - Melewati anggota yang sinyal putus / offline agar tidak spam alert palsu
 * - Memastikan GPS Host masih segar sebelum mengevaluasi keterpisahan
 * - Ambang jarak pisah dapat dikonfigurasi Host (500 m / 1 km / 2 km)
 * - Saran transit AI hanya dipicu 1 kali per insiden terpisah (tidak spam tiap 60 detik)
 */
public class ConvoyMonitor {

    public interface MonitorListener {
        void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit);
        void onMemberStoppedTooLong(Member member);
        default void onMemberSignalLost(Member member) {}
    }

    public static final float SEPARATION_METERS = Constants.DEFAULT_SEPARATION_METERS;
    public static final long SEPARATION_DURATION_MS = Constants.SEPARATION_DURATION_MS;
    public static final long STOPPED_DURATION_MS = Constants.STOPPED_DURATION_MS;
    public static final long ALERT_COOLDOWN_MS = Constants.ALERT_COOLDOWN_MS;
    public static final long SIGNAL_LOST_MS = Constants.SIGNAL_LOST_MS;

    private float separationThresholdMeters = SEPARATION_METERS;
    private final Map<String, Long> separatedSince = new HashMap<>();
    private final Set<String> transitSuggestedForSeparation = new HashSet<>();
    private final Map<String, Long> stoppedSince = new HashMap<>();
    private final Set<String> signalLostAlerted = new HashSet<>();
    private final Map<String, Long> lastAlertTime = new HashMap<>();

    public void setSeparationThresholdMeters(float meters) {
        this.separationThresholdMeters = Math.max(250f, meters);
    }

    public float getSeparationThresholdMeters() {
        return separationThresholdMeters;
    }

    public void evaluate(String hostUid, List<Member> members, MonitorListener listener) {
        evaluateAt(hostUid, members, FirebaseRoomManager.currentServerTimeMs(), listener);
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

        // Jika data GPS Host sendiri sudah basi (> 1 menit), jangan tandai semua anggota tertinggal
        if (isStaleMember(host, now)) return;

        // Susun formasi aktif terurut dari Host ke belakang agar jarak diukur antar-anggota berurutan
        // (mencegah false alarm pada rombongan panjang yang tetap utuh)
        final Member finalHost = host;
        List<Member> activeFormation = new ArrayList<>();
        activeFormation.add(host);
        for (Member m : members) {
            if (m.getUid() == null || hostUid.equals(m.getUid())) continue;
            if (Constants.STATUS_SOS.equals(m.getStatus())) continue;
            if (!isStaleMember(m, now)) {
                activeFormation.add(m);
            }
        }
        activeFormation.sort(Comparator.comparingDouble(m ->
                distanceMeters(finalHost.getLat(), finalHost.getLng(), m.getLat(), m.getLng())));

        Map<String, Float> formationGapMap = new HashMap<>();
        for (int i = 1; i < activeFormation.size(); i++) {
            Member cur = activeFormation.get(i);
            float minGapToAhead = Float.MAX_VALUE;
            for (int j = 0; j < i; j++) {
                Member ahead = activeFormation.get(j);
                float d = distanceMeters(ahead.getLat(), ahead.getLng(), cur.getLat(), cur.getLng());
                if (d < minGapToAhead) minGapToAhead = d;
            }
            formationGapMap.put(cur.getUid(), minGapToAhead);
        }

        for (Member m : members) {
            if (m.getUid() == null || hostUid.equals(m.getUid())) continue;
            if (Constants.STATUS_SOS.equals(m.getStatus())) continue;

            // Cek apakah sinyal anggota terputus / offline
            if (isStaleMember(m, now)) {
                separatedSince.remove(m.getUid());
                stoppedSince.remove(m.getUid());
                if (signalLostAlerted.add(m.getUid())) {
                    listener.onMemberSignalLost(m);
                }
                continue;
            } else {
                signalLostAlerted.remove(m.getUid());
            }

            // 1. Cek celah formasi berurutan > separationThresholdMeters selama >= 30 detik
            float gap = formationGapMap.containsKey(m.getUid())
                    ? formationGapMap.get(m.getUid())
                    : distanceMeters(host.getLat(), host.getLng(), m.getLat(), m.getLng());
            if (gap > separationThresholdMeters) {
                Long since = separatedSince.get(m.getUid());
                if (since == null) {
                    separatedSince.put(m.getUid(), now);
                } else if (now - since >= SEPARATION_DURATION_MS && canAlert(m.getUid() + "_sep", now)) {
                    boolean firstSuggestion = transitSuggestedForSeparation.add(m.getUid());
                    listener.onMemberSeparated(m, gap, firstSuggestion);
                }
            } else {
                separatedSince.remove(m.getUid());
                transitSuggestedForSeparation.remove(m.getUid());
            }

            // 2. Cek berhenti (speed < 1 km/j) selama >= 2 menit saat Host melaju (> 5 km/j)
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

    public static boolean isStaleMember(Member m, long now) {
        if (m == null) return true;
        if (!m.isOnline()) return true;
        return m.getLastUpdated() > 0L && (now - m.getLastUpdated()) > SIGNAL_LOST_MS;
    }

    public static float distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        return RoomCodeUtil.distanceMeters(lat1, lng1, lat2, lng2);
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
        transitSuggestedForSeparation.clear();
        stoppedSince.clear();
        signalLostAlerted.clear();
        lastAlertTime.clear();
    }
}
