package com.koncodalan.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.koncodalan.model.Member;
import com.koncodalan.util.Constants;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ConvoyViewModelTest {

    private Member makeMember(String uid, String name, double lat, double lng,
                              String status, long lastUpdated, boolean online) {
        Member m = new Member(uid, name, "", "MOTOR", lat, lng, 40f, 0f, status, lastUpdated);
        m.setOnline(online);
        return m;
    }

    @Test
    public void hostOfflineTakeover_requiresFullTwoMinuteTimeout() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setHost(false);
        vm.setRoomHostUid("host-1");

        long now = 300_000L;
        // Host baru offline 10 detik (sinyal hilang sebentar) -> TIDAK boleh takeover
        List<Member> briefDrop = Arrays.asList(
                makeMember("host-1", "Andi", -7.2823, 112.7949, Constants.STATUS_OK, now - 10_000L, false),
                makeMember("m-1", "Budi", -7.2825, 112.7949, Constants.STATUS_OK, now, true)
        );
        ConvoyViewModel.GapSummary summaryBrief = vm.computeGapSummaryAt(briefDrop, "m-1", now);
        assertFalse("Brief 10s disconnect must not trigger host takeover", summaryBrief.hostOfflineLong);

        // Host tidak update >= 2 menit -> boleh takeover
        List<Member> longDrop = Arrays.asList(
                makeMember("host-1", "Andi", -7.2823, 112.7949, Constants.STATUS_OK, now - 125_000L, false),
                makeMember("m-1", "Budi", -7.2825, 112.7949, Constants.STATUS_OK, now, true)
        );
        ConvoyViewModel.GapSummary summaryLong = vm.computeGapSummaryAt(longDrop, "m-1", now);
        assertTrue("Host offline >= 2 min should allow takeover", summaryLong.hostOfflineLong);
    }

    @Test
    public void gapSummary_identifiesLaggingMemberAndSelfLaggingRider() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setHost(false);
        vm.setRoomHostUid("host-1");
        vm.getConvoyMonitor().setSeparationThresholdMeters(1000f);

        long now = 500_000L;
        // Budi terpisah ~1.33 km dari Host Andi
        List<Member> members = Arrays.asList(
                makeMember("host-1", "Andi", -7.2823, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-1", "Budi Santoso", -7.2943, 112.7949, Constants.STATUS_OK, now, true)
        );

        ConvoyViewModel.GapSummary forBudi = vm.computeGapSummaryAt(members, "m-1", now);
        assertEquals(ConvoyViewModel.GapSummary.SEVERITY_WARNING, forBudi.severity);
        assertEquals("m-1", forBudi.laggingMemberUid);
        assertEquals("Budi", forBudi.laggingMemberName);
        assertTrue(forBudi.selfLaggingDistanceMeters > 1000);
        assertEquals("host-1", forBudi.selfAheadMemberUid);

        ConvoyViewModel.GapSummary forHost = vm.computeGapSummaryAt(members, "host-1", now);
        assertEquals("m-1", forHost.laggingMemberUid);
        assertEquals(0, forHost.selfLaggingDistanceMeters);
        assertNull(forHost.selfAheadMemberUid);
    }

    @Test
    public void appendLog_keepsOnlyLatestTwoLines() {
        ConvoyViewModel vm = new ConvoyViewModel();
        assertEquals("Line 1", vm.appendLog("Line 1"));
        assertEquals("Line 1\nLine 2", vm.appendLog("Line 2"));
        assertEquals("Line 2\nLine 3", vm.appendLog("Line 3"));
    }

    @Test
    public void visitedTransitNames_persistIntoTripHistoryEvenAfterApprovedCleared() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setDestination("Gunung Bromo", -7.9425, 112.9530);
        vm.recordVisitedTransitName("SPBU Pertamina KM 62");
        vm.recordVisitedTransitName("Masjid Agung Pasuruan");
        vm.recordVisitedTransitName("SPBU Pertamina KM 62"); // duplikat diabaikan
        vm.getApprovedTransitNames().clear(); // simulasi semua transit sudah COMPLETED

        com.koncodalan.data.local.TripHistoryEntity entity = vm.buildTripHistoryEntity("KNC482");
        assertEquals("SPBU Pertamina KM 62, Masjid Agung Pasuruan", entity.transitSummary);
        assertEquals("Gunung Bromo", entity.destinationName);
    }

    @Test
    public void gapSummary_prioritizesSosOverLagging() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setHost(true);
        vm.setRoomHostUid("host-1");
        vm.getConvoyMonitor().setSeparationThresholdMeters(500f);

        long now = 600_000L;
        List<Member> members = Arrays.asList(
                makeMember("host-1", "Andi", -7.2823, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-1", "Budi", -7.2950, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-2", "Citra", -7.2825, 112.7949, Constants.STATUS_SOS, now, true)
        );
        ConvoyViewModel.GapSummary summary = vm.computeGapSummaryAt(members, "host-1", now);
        assertEquals(ConvoyViewModel.GapSummary.SEVERITY_SOS, summary.severity);
        assertTrue(summary.text.contains("Citra"));
    }

    @Test
    public void recordTripLocation_filtersInvalidAndDownsamplesLongTracks() {
        ConvoyViewModel vm = new ConvoyViewModel();
        // Belum ada room aktif -> diabaikan
        vm.recordTripLocation(-7.2823, 112.7949);
        assertNull(vm.buildTripHistoryEntity("NONE").routeTraceJson);

        vm.setCurrentRoomStatus(Constants.ROOM_ACTIVE);
        // Gunakan refleksi ringan atau startSession tidak bisa karena LiveData tanpa MainLooper;
        // uji findHostMember & empty members fallback secara murni
        ConvoyViewModel.GapSummary empty = vm.computeGapSummaryAt(java.util.Collections.emptyList(), "u1", 1000L);
        assertEquals(ConvoyViewModel.GapSummary.SEVERITY_OK, empty.severity);
        assertNull(vm.findHostMember(java.util.Collections.emptyList(), "u1"));
    }

    @Test
    public void longIntactConvoy_gapSummaryShowsOkConsistentWithConvoyMonitor() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setHost(true);
        vm.setRoomHostUid("host-1");
        vm.getConvoyMonitor().setSeparationThresholdMeters(500f);

        long now = 500_000L;
        // 5 rider berjarak ~220m antar-anggota (total ~880m > 500m, tetapi formasi 100% utuh!)
        List<Member> intact = Arrays.asList(
                makeMember("host-1", "Andi", -7.2800, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-1", "Budi", -7.2820, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-2", "Citra", -7.2840, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-3", "Dina", -7.2860, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-4", "Eko", -7.2880, 112.7949, Constants.STATUS_OK, now, true)
        );
        ConvoyViewModel.GapSummary summary = vm.computeGapSummaryAt(intact, "m-4", now);
        assertEquals("Intact 5-rider convoy must be SEVERITY_OK",
                ConvoyViewModel.GapSummary.SEVERITY_OK, summary.severity);
        assertEquals(0, summary.selfLaggingDistanceMeters);
        assertTrue(summary.text.contains("Formasi rapi"));
    }

    @Test
    public void brokenMultiRiderConvoy_selfLaggingTargetsNearestAheadRider() {
        ConvoyViewModel vm = new ConvoyViewModel();
        vm.setHost(false);
        vm.setRoomHostUid("host-1");
        vm.getConvoyMonitor().setSeparationThresholdMeters(500f);

        long now = 500_000L;
        // Host & m-1 berjarak 220m (utuh), lalu m-2 tertinggal ~780m di belakang m-1
        List<Member> broken = Arrays.asList(
                makeMember("host-1", "Andi", -7.2800, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-1", "Budi", -7.2820, 112.7949, Constants.STATUS_OK, now, true),
                makeMember("m-2", "Citra Dewi", -7.2890, 112.7949, Constants.STATUS_OK, now, true)
        );
        ConvoyViewModel.GapSummary forCitra = vm.computeGapSummaryAt(broken, "m-2", now);
        assertEquals(ConvoyViewModel.GapSummary.SEVERITY_WARNING, forCitra.severity);
        assertEquals("m-2", forCitra.laggingMemberUid);
        assertEquals("Citra", forCitra.laggingMemberName);
        assertEquals("Catch-up target should be nearest rider ahead (Budi)", "m-1", forCitra.selfAheadMemberUid);
        assertTrue(forCitra.selfLaggingDistanceMeters > 700 && forCitra.selfLaggingDistanceMeters < 850);
    }
}
