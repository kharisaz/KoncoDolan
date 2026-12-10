package com.koncodalan.viewmodel;

import android.location.Location;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;
import org.osmdroid.util.GeoPoint;

/**
 * ViewModel utama: menampung seluruh state reaktif peta, pratinjau tempat/rute, navigasi solo,
 * dan sesi konvoi/simulasi secara terpisah & terstruktur.
 */
public class ConvoyViewModel extends ViewModel {

    public enum BottomUiMode {
        REGULAR,
        PLACE_PREVIEW,
        ROUTE_PREVIEW,
        SOLO_NAV,
        CONVOY
    }

    public static class GapSummary {
        public static final int SEVERITY_OK = 0;
        public static final int SEVERITY_WARNING = 1;
        public static final int SEVERITY_SOS = 2;

        public final int severity;
        public final String text;
        public final boolean hostOfflineLong;
        public final String laggingMemberUid;
        public final String laggingMemberName;
        public final int laggingDistanceMeters;
        public final int selfLaggingDistanceMeters;
        public final String selfAheadMemberUid;
        public final String selfAheadMemberName;

        public GapSummary(int severity, String text, boolean hostOfflineLong) {
            this(severity, text, hostOfflineLong, null, "", 0, 0, null, "");
        }

        public GapSummary(int severity, String text, boolean hostOfflineLong,
                          String laggingMemberUid, String laggingMemberName, int laggingDistanceMeters,
                          int selfLaggingDistanceMeters, String selfAheadMemberUid, String selfAheadMemberName) {
            this.severity = severity;
            this.text = text;
            this.hostOfflineLong = hostOfflineLong;
            this.laggingMemberUid = laggingMemberUid;
            this.laggingMemberName = laggingMemberName != null ? laggingMemberName : "";
            this.laggingDistanceMeters = Math.max(0, laggingDistanceMeters);
            this.selfLaggingDistanceMeters = Math.max(0, selfLaggingDistanceMeters);
            this.selfAheadMemberUid = selfAheadMemberUid;
            this.selfAheadMemberName = selfAheadMemberName != null ? selfAheadMemberName : "";
        }
    }

    private final MutableLiveData<BottomUiMode> uiMode = new MutableLiveData<>(BottomUiMode.REGULAR);
    private final MutableLiveData<Boolean> connectionOnline = new MutableLiveData<>(true);
    private final MutableLiveData<Boolean> searchLoading = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> aiLoading = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> gpsWeak = new MutableLiveData<>(false);
    private final MutableLiveData<String> nextTurnInstruction = new MutableLiveData<>("");
    private final MutableLiveData<String> nextTurnDistance = new MutableLiveData<>("");
    private final MutableLiveData<String> nextTurnAfterInstruction = new MutableLiveData<>("");
    private final MutableLiveData<Boolean> drivingModeActive = new MutableLiveData<>(false);
    private final MutableLiveData<GapSummary> gapSummary = new MutableLiveData<>();

    private final ConvoyMonitor convoyMonitor = new ConvoyMonitor();
    private final List<Member> latestMembers = new ArrayList<>();
    private final List<String> approvedTransitNames = new ArrayList<>();
    private final List<String> visitedTransitNames = new ArrayList<>();
    private final List<GeoPoint> latestApprovedTransits = new ArrayList<>();
    private final List<double[]> tripTrack = new ArrayList<>();
    private final List<GeoPoint> lastDrawnRoutePoints = new ArrayList<>();
    private final List<String> recentLogs = new ArrayList<>();
    private boolean lastObservedSosSent = false;
    private boolean lastObservedSosDelivered = false;
    private final List<Hazard> latestHazards = new ArrayList<>();
    private final List<PlaceResult> previewAlternatives = new ArrayList<>();
    private PlaceResult previewPlace = null;

    private String activeRoomCode = null;
    private boolean simulationMode = false;
    private boolean host = false;
    private String roomHostUid = null;
    private String sweeperUid = null;
    private String currentRoomStatus = Constants.ROOM_WAITING;
    private boolean manualDrivingOverride = false;
    private boolean manualDrivingValue = false;

    private double lastLat = Constants.DEFAULT_LAT;
    private double lastLng = Constants.DEFAULT_LNG;
    // Tujuan TIDAK di-hardcode — kosong sampai pengguna memilih sendiri
    private double destLat = 0.0;
    private double destLng = 0.0;
    private String destName = null;
    private float lastSpeedKmh = 0f;
    private float lastAzimuthDeg = 0f;
    private float lastGpsAccuracyMeters = 0f;
    private double lastRouteDistanceKm = 0.0;
    private double lastRouteDurationMin = 0.0;
    private long tripStartTimeMs = 0L;
    private int sosIncidentCount = 0;
    private int peakMemberCount = 1;
    private TransitPoint latestPendingTransit = null;
    private String lastNotifiedPendingTransitId = null;

    public LiveData<BottomUiMode> getUiMode() { return uiMode; }
    public LiveData<Boolean> getConnectionOnline() { return connectionOnline; }
    public LiveData<Boolean> getSearchLoading() { return searchLoading; }
    public LiveData<Boolean> getAiLoading() { return aiLoading; }
    public LiveData<Boolean> getGpsWeak() { return gpsWeak; }
    public LiveData<String> getNextTurnInstruction() { return nextTurnInstruction; }
    public LiveData<String> getNextTurnDistance() { return nextTurnDistance; }
    public LiveData<String> getNextTurnAfterInstruction() { return nextTurnAfterInstruction; }
    public LiveData<Boolean> getDrivingModeActive() { return drivingModeActive; }
    public LiveData<GapSummary> getGapSummary() { return gapSummary; }

    public void setUiMode(BottomUiMode mode) { uiMode.setValue(mode); }
    public BottomUiMode getCurrentUiMode() {
        BottomUiMode m = uiMode.getValue();
        return m != null ? m : BottomUiMode.REGULAR;
    }

    public void setConnectionOnline(boolean online) { connectionOnline.postValue(online); }
    public void setSearchLoading(boolean loading) { searchLoading.postValue(loading); }
    public void setAiLoading(boolean loading) { aiLoading.postValue(loading); }
    public void setGpsWeak(boolean weak) { gpsWeak.postValue(weak); }
    public void setNextTurnInstruction(String text) { nextTurnInstruction.postValue(text != null ? text : ""); }
    public void setNextTurnDetail(String distText, String afterText) {
        nextTurnDistance.postValue(distText != null ? distText : "");
        nextTurnAfterInstruction.postValue(afterText != null ? afterText : "");
    }

    public void showPlacePreview(List<PlaceResult> places) {
        previewAlternatives.clear();
        if (places != null && !places.isEmpty()) {
            previewAlternatives.addAll(places);
            previewPlace = places.get(0);
            uiMode.setValue(BottomUiMode.PLACE_PREVIEW);
        }
    }

    public void selectPreviewAlternative(int index) {
        if (index >= 0 && index < previewAlternatives.size()) {
            previewPlace = previewAlternatives.get(index);
        }
    }

    public PlaceResult getPreviewPlace() { return previewPlace; }
    public List<PlaceResult> getPreviewAlternatives() { return previewAlternatives; }

    public void clearPlaceAndRoutePreview() {
        previewPlace = null;
        previewAlternatives.clear();
        lastRouteDistanceKm = 0.0;
        lastRouteDurationMin = 0.0;
        lastDrawnRoutePoints.clear();
        nextTurnInstruction.setValue("");
        nextTurnDistance.setValue("");
        nextTurnAfterInstruction.setValue("");
        if (activeRoomCode == null) {
            destName = null;
            destLat = 0.0;
            destLng = 0.0;
            uiMode.setValue(BottomUiMode.REGULAR);
        } else {
            uiMode.setValue(BottomUiMode.CONVOY);
        }
    }

    public void toggleManualDrivingMode() {
        boolean current = Boolean.TRUE.equals(drivingModeActive.getValue());
        manualDrivingOverride = true;
        manualDrivingValue = !current;
        drivingModeActive.setValue(manualDrivingValue);
    }

    public void updateSpeedForDrivingMode(float speedKmh, boolean autoEnabled) {
        this.lastSpeedKmh = speedKmh;
        if (activeRoomCode == null || !Constants.ROOM_ACTIVE.equals(currentRoomStatus)) return;
        if (manualDrivingOverride) {
            drivingModeActive.setValue(manualDrivingValue);
            return;
        }
        if (autoEnabled) {
            boolean shouldDrive = speedKmh >= Constants.DRIVING_MODE_SPEED_KMH;
            Boolean current = drivingModeActive.getValue();
            if (current == null || current != shouldDrive) {
                drivingModeActive.setValue(shouldDrive);
            }
        }
    }

    public void startSession(String roomCode, boolean isHost, boolean isSimulation, float separationMeters) {
        tripTrack.clear();
        this.activeRoomCode = roomCode;
        this.host = isHost;
        this.simulationMode = isSimulation;
        this.currentRoomStatus = isSimulation ? Constants.ROOM_ACTIVE : Constants.ROOM_WAITING;
        this.tripStartTimeMs = System.currentTimeMillis();
        this.approvedTransitNames.clear();
        this.visitedTransitNames.clear();
        this.latestApprovedTransits.clear();
        this.latestMembers.clear();
        this.latestHazards.clear();
        this.recentLogs.clear();
        this.previewPlace = null;
        this.previewAlternatives.clear();
        this.sweeperUid = null;
        this.roomHostUid = isSimulation ? "sim_host_self" : null;
        this.sosIncidentCount = 0;
        this.lastObservedSosSent = false;
        this.lastObservedSosDelivered = false;
        this.peakMemberCount = 1;
        this.latestPendingTransit = null;
        this.lastNotifiedPendingTransitId = null;
        this.manualDrivingOverride = false;
        this.manualDrivingValue = false;
        this.drivingModeActive.setValue(false);
        this.gapSummary.setValue(null);
        this.convoyMonitor.reset();
        this.convoyMonitor.setSeparationThresholdMeters(separationMeters);
        this.connectionOnline.setValue(true);
        this.uiMode.setValue(BottomUiMode.CONVOY);
    }

    public void clearSession() {
        this.activeRoomCode = null;
        this.simulationMode = false;
        this.host = false;
        this.roomHostUid = null;
        this.sweeperUid = null;
        this.currentRoomStatus = Constants.ROOM_WAITING;
        this.latestMembers.clear();
        this.latestHazards.clear();
        this.approvedTransitNames.clear();
        this.visitedTransitNames.clear();
        this.latestApprovedTransits.clear();
        this.recentLogs.clear();
        this.latestPendingTransit = null;
        this.lastNotifiedPendingTransitId = null;
        this.sosIncidentCount = 0;
        this.lastObservedSosSent = false;
        this.lastObservedSosDelivered = false;
        this.peakMemberCount = 1;
        this.manualDrivingOverride = false;
        this.drivingModeActive.setValue(false);
        this.gapSummary.setValue(null);
        this.nextTurnInstruction.setValue("");
        this.nextTurnDistance.setValue("");
        this.nextTurnAfterInstruction.setValue("");
        this.destName = null;
        this.destLat = 0.0;
        this.destLng = 0.0;
        this.lastRouteDistanceKm = 0.0;
        this.lastRouteDurationMin = 0.0;
        this.lastDrawnRoutePoints.clear();
        this.convoyMonitor.reset();
        this.uiMode.setValue(BottomUiMode.REGULAR);
    }

    public GapSummary updateMembers(List<Member> members, String currentUid) {
        latestMembers.clear();
        if (members != null) {
            latestMembers.addAll(members);
            if (members.size() > peakMemberCount) {
                peakMemberCount = members.size();
            }
        }
        GapSummary summary = computeGapSummary(latestMembers, currentUid);
        gapSummary.setValue(summary);
        return summary;
    }

    private GapSummary computeGapSummary(List<Member> members, String currentUid) {
        long now = simulationMode ? System.currentTimeMillis() : FirebaseRoomManager.currentServerTimeMs();
        return computeGapSummaryAt(members, currentUid, now);
    }

    public GapSummary computeGapSummaryAt(List<Member> members, String currentUid, long now) {
        if (members == null || members.isEmpty()) {
            return new GapSummary(GapSummary.SEVERITY_OK, "Menunggu pengendara bergabung…", false);
        }
        Member hostMember = findHostMember(members, currentUid);
        float maxSpanMeters = 0f;
        int laggingCount = 0;
        String laggingName = "";
        String laggingUid = null;
        int laggingDist = 0;
        int selfLaggingDist = 0;
        String selfAheadUid = null;
        String selfAheadName = "";
        String sosName = null;
        int offlineCount = 0;
        float threshold = convoyMonitor.getSeparationThresholdMeters();

        boolean hostOfflineLong = false;
        if (hostMember != null && !host && !simulationMode) {
            boolean hostTimedOut = hostMember.getLastUpdated() > 0
                    && (now - hostMember.getLastUpdated()) >= Constants.HOST_OFFLINE_TAKEOVER_MS;
            if (hostTimedOut) {
                hostOfflineLong = true;
            }
        }

        // Susun formasi aktif terurut dari Host agar deteksi celah UI konsisten dengan ConvoyMonitor
        // (mencegah false alarm pada rombongan panjang yang sebenarnya utuh)
        java.util.List<Member> activeFormation = new ArrayList<>();
        if (hostMember != null) {
            activeFormation.add(hostMember);
        }
        for (Member m : members) {
            if (Constants.STATUS_SOS.equals(m.getStatus())) {
                sosName = m.getName();
            }
            if (ConvoyMonitor.isStaleMember(m, now)) {
                offlineCount++;
                continue;
            }
            if (hostMember != null && !m.getUid().equals(hostMember.getUid())) {
                activeFormation.add(m);
            }
        }
        if (hostMember != null && activeFormation.size() > 1) {
            final Member anchor = hostMember;
            activeFormation.sort((a, b) -> Float.compare(
                    RoomCodeUtil.distanceMeters(anchor.getLat(), anchor.getLng(), a.getLat(), a.getLng()),
                    RoomCodeUtil.distanceMeters(anchor.getLat(), anchor.getLng(), b.getLat(), b.getLng())));

            for (int i = 1; i < activeFormation.size(); i++) {
                Member cur = activeFormation.get(i);
                float distToHost = RoomCodeUtil.distanceMeters(
                        anchor.getLat(), anchor.getLng(), cur.getLat(), cur.getLng());
                maxSpanMeters = Math.max(maxSpanMeters, distToHost);

                float minGapToAhead = Float.MAX_VALUE;
                Member nearestAhead = anchor;
                for (int j = 0; j < i; j++) {
                    Member ahead = activeFormation.get(j);
                    float d = RoomCodeUtil.distanceMeters(
                            ahead.getLat(), ahead.getLng(), cur.getLat(), cur.getLng());
                    if (d < minGapToAhead) {
                        minGapToAhead = d;
                        nearestAhead = ahead;
                    }
                }
                if (minGapToAhead > threshold) {
                    laggingCount++;
                    if (minGapToAhead > laggingDist) {
                        laggingDist = Math.round(minGapToAhead);
                        laggingUid = cur.getUid();
                        laggingName = cur.getName() != null ? cur.getName().split(" ")[0] : "Rider";
                    }
                    if (currentUid != null && currentUid.equals(cur.getUid())) {
                        selfLaggingDist = Math.round(minGapToAhead);
                        selfAheadUid = nearestAhead.getUid();
                        selfAheadName = nearestAhead.getName() != null ? nearestAhead.getName() : "Host";
                    }
                }
            }
        }

        if (sosName != null) {
            return new GapSummary(GapSummary.SEVERITY_SOS,
                    "DARURAT SOS: " + sosName + " butuh bantuan!  •  Lihat ▾", hostOfflineLong,
                    laggingUid, laggingName, laggingDist, selfLaggingDist, selfAheadUid, selfAheadName);
        }
        if (laggingCount > 0) {
            return new GapSummary(GapSummary.SEVERITY_WARNING,
                    "⚠ " + laggingCount + " terpisah (" + laggingName + " "
                            + RoomCodeUtil.formatDistance(laggingDist) + ")  •  Lihat ▾", hostOfflineLong,
                    laggingUid, laggingName, laggingDist, selfLaggingDist, selfAheadUid, selfAheadName);
        }
        String offlineNote = offlineCount > 0 ? (" • " + offlineCount + " offline") : "";
        return new GapSummary(GapSummary.SEVERITY_OK,
                "Formasi rapi • " + members.size() + " rider • "
                        + RoomCodeUtil.formatDistance(maxSpanMeters) + offlineNote + " ▾", hostOfflineLong);
    }

    public Member findHostMember(List<Member> members, String currentUid) {
        if (members == null || members.isEmpty()) return null;
        String anchorUid = roomHostUid != null ? roomHostUid
                : (host && currentUid != null ? currentUid : members.get(0).getUid());
        for (Member m : members) {
            if (anchorUid.equals(m.getUid())) return m;
        }
        return members.get(0);
    }

    public String appendLog(String line) {
        recentLogs.add(line);
        if (recentLogs.size() > 2) {
            recentLogs.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < recentLogs.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(recentLogs.get(i));
        }
        return sb.toString();
    }

    public TripHistoryEntity buildTripHistoryEntity(String endedRoomCode) {
        ConvoyServiceBus.TripTelemetry tel = ConvoyServiceBus.getCurrentTelemetry();
        TripHistoryEntity entity = new TripHistoryEntity();
        if (tripTrack.size() >= 2) entity.routeTraceJson = new com.google.gson.Gson().toJson(tripTrack);
        entity.roomCode = endedRoomCode;
        entity.destinationName = destName != null ? destName : "Perjalanan Konvoi";
        entity.timestamp = System.currentTimeMillis();
        entity.totalDistanceKm = tel.traveledDistanceKm > 0.05 ? tel.traveledDistanceKm : 0.0;
        entity.memberCount = Math.max(peakMemberCount, latestMembers.size());
        long elapsedMin = tripStartTimeMs > 0
                ? Math.max(1L, (System.currentTimeMillis() - tripStartTimeMs) / 60_000L)
                : 1L;
        entity.durationMinutes = elapsedMin;
        List<String> summaryStops = !visitedTransitNames.isEmpty() ? visitedTransitNames : approvedTransitNames;
        entity.transitSummary = String.join(", ", summaryStops);
        entity.avgSpeedKmh = tel.avgSpeedKmh;
        entity.maxSpeedKmh = tel.maxSpeedKmh;
        entity.sosCount = sosIncidentCount;
        return entity;
    }

    public long getElapsedTripMinutes() {
        return tripStartTimeMs > 0 ? (System.currentTimeMillis() - tripStartTimeMs) / 60_000L : 0L;
    }

    public boolean hasDestination() {
        return destName != null && !destName.trim().isEmpty();
    }

    // Getters & Setters
    public ConvoyMonitor getConvoyMonitor() { return convoyMonitor; }
    public List<Member> getLatestMembers() { return latestMembers; }
    public List<String> getApprovedTransitNames() { return approvedTransitNames; }
    public void recordVisitedTransitName(String name) {
        if (name != null && !name.trim().isEmpty() && !visitedTransitNames.contains(name.trim())) {
            visitedTransitNames.add(name.trim());
        }
    }
    public boolean isLastObservedSosSent() { return lastObservedSosSent; }
    public void setLastObservedSosSent(boolean sent) { this.lastObservedSosSent = sent; }
    public boolean isLastObservedSosDelivered() { return lastObservedSosDelivered; }
    public void setLastObservedSosDelivered(boolean delivered) { this.lastObservedSosDelivered = delivered; }
    public List<GeoPoint> getLatestApprovedTransits() { return latestApprovedTransits; }
    public List<GeoPoint> getLastDrawnRoutePoints() { return lastDrawnRoutePoints; }
    public List<Hazard> getLatestHazards() { return latestHazards; }

    public String getActiveRoomCode() { return activeRoomCode; }
    public boolean isSimulationMode() { return simulationMode; }
    public boolean isHost() { return host; }
    public void setHost(boolean host) { this.host = host; }
    public String getRoomHostUid() { return roomHostUid; }
    public void setRoomHostUid(String uid) { this.roomHostUid = uid; }
    public String getSweeperUid() { return sweeperUid; }
    public void setSweeperUid(String uid) { this.sweeperUid = uid; }
    public String getCurrentRoomStatus() { return currentRoomStatus; }
    public void setCurrentRoomStatus(String status) { this.currentRoomStatus = status; }

    public double getLastLat() { return lastLat; }
    public double getLastLng() { return lastLng; }
    public void setLastLocation(double lat, double lng) {
        this.lastLat = lat;
        this.lastLng = lng;
    }

    private static final int MAX_TRIP_TRACK_POINTS = 600;
    private static final float MIN_TRACK_POINT_SPACING_METERS = 15f;

    public void recordTripLocation(double lat, double lng) {
        if (activeRoomCode == null || !Constants.ROOM_ACTIVE.equals(currentRoomStatus)
                || !Double.isFinite(lat) || !Double.isFinite(lng)
                || Math.abs(lat) > 90 || Math.abs(lng) > 180) return;
        if (!tripTrack.isEmpty()) {
            double[] last = tripTrack.get(tripTrack.size() - 1);
            if (last[0] == lat && last[1] == lng) return;
            if (RoomCodeUtil.distanceMeters(last[0], last[1], lat, lng) < MIN_TRACK_POINT_SPACING_METERS) return;
        }
        if (tripTrack.size() >= MAX_TRIP_TRACK_POINTS) {
            // Downsample 2:1 menjaga titik awal & akhir agar jejak panjang tetap ringan di SQLite
            List<double[]> compacted = new ArrayList<>(MAX_TRIP_TRACK_POINTS / 2 + 2);
            for (int i = 0; i < tripTrack.size(); i += 2) {
                compacted.add(tripTrack.get(i));
            }
            tripTrack.clear();
            tripTrack.addAll(compacted);
        }
        tripTrack.add(new double[]{lat, lng});
    }
    public double getDestLat() { return destLat; }
    public double getDestLng() { return destLng; }
    public String getDestName() { return destName; }
    public void setDestination(String name, double lat, double lng) {
        this.destName = name;
        this.destLat = lat;
        this.destLng = lng;
    }

    public float getLastSpeedKmh() { return lastSpeedKmh; }
    public float getLastAzimuthDeg() { return lastAzimuthDeg; }
    public void setLastAzimuthDeg(float azimuth) { this.lastAzimuthDeg = azimuth; }
    public float getLastGpsAccuracyMeters() { return lastGpsAccuracyMeters; }
    public void setLastGpsAccuracyMeters(float acc) { this.lastGpsAccuracyMeters = Math.max(0f, acc); }
    public double getLastRouteDistanceKm() { return lastRouteDistanceKm; }
    public double getLastRouteDurationMin() { return lastRouteDurationMin; }
    public void setLastRouteMetrics(double distKm, double durMin, List<GeoPoint> points) {
        this.lastRouteDistanceKm = distKm;
        this.lastRouteDurationMin = durMin;
        this.lastDrawnRoutePoints.clear();
        if (points != null) this.lastDrawnRoutePoints.addAll(points);
    }

    public long getTripStartTimeMs() { return tripStartTimeMs; }
    public void setTripStartTimeMs(long ms) { this.tripStartTimeMs = ms; }
    public int getSosIncidentCount() { return sosIncidentCount; }
    public void incrementSosIncidentCount() { this.sosIncidentCount++; }
    public TransitPoint getLatestPendingTransit() { return latestPendingTransit; }
    public void setLatestPendingTransit(TransitPoint tp) { this.latestPendingTransit = tp; }
    public String getLastNotifiedPendingTransitId() { return lastNotifiedPendingTransitId; }
    public void setLastNotifiedPendingTransitId(String id) { this.lastNotifiedPendingTransitId = id; }
}
