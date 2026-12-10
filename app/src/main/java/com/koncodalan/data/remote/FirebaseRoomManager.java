package com.koncodalan.data.remote;

import android.util.Pair;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.Query;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.Transaction;
import com.google.firebase.database.ValueEventListener;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FirebaseRoomManager {

    private static final int MAX_CREATE_RETRIES = 5;

    private final FirebaseDatabase database;
    private final DatabaseReference roomsRef;
    private final List<Pair<Query, ValueEventListener>> activeListeners = new ArrayList<>();
    private final Set<String> seenBroadcastIds = new HashSet<>();
    private final Set<String> seenVoiceClipIds = new HashSet<>();

    public interface RoomCallback {
        void onSuccess(String roomCode);
        void onError(String message);
    }

    public interface MembersListener {
        void onMembersUpdated(List<Member> members);
    }

    public interface TransitListener {
        void onTransitUpdated(List<TransitPoint> transitPoints);
    }

    public interface BroadcastListener {
        void onNewBroadcast(String id, String senderName, String message);
    }

    public interface VoiceClipListener {
        void onNewVoiceClip(String id, String senderName, String audioBase64);
    }

    public interface RoomStatusListener {
        void onStatusChanged(String status);
    }

    public interface HazardListener {
        void onHazardsUpdated(List<Hazard> hazards);
    }

    public interface RoomMetaListener {
        void onMetaLoaded(RoomMeta meta);
    }

    public interface SweeperListener {
        void onSweeperChanged(String sweeperUid);
    }

    public interface ConnectionListener {
        void onConnectionChanged(boolean connected);
    }

    public FirebaseRoomManager() {
        this.database = FirebaseDatabase.getInstance();
        this.roomsRef = database.getReference("rooms");
    }

    public String generateRoomCode() {
        return RoomCodeUtil.generateCode();
    }

    /**
     * Membuat room secara atomik (anti-collision): tidak akan menimpa room yang sudah ada.
     */
    public void createRoom(RoomMeta meta, Member hostMember, RoomCallback callback) {
        attemptCreateRoom(meta, hostMember, 0, callback);
    }

    private void attemptCreateRoom(RoomMeta meta, Member hostMember, int attempt, RoomCallback callback) {
        if (attempt >= MAX_CREATE_RETRIES) {
            callback.onError("Gagal membuat kode room unik. Coba lagi.");
            return;
        }
        final String code = (attempt == 0 && RoomCodeUtil.isValid(meta.getRoomCode()))
                ? RoomCodeUtil.normalize(meta.getRoomCode())
                : RoomCodeUtil.generateCode();
        meta.setRoomCode(code);

        DatabaseReference roomNode = roomsRef.child(code);
        roomNode.child("meta").runTransaction(new Transaction.Handler() {
            @NonNull
            @Override
            public Transaction.Result doTransaction(@NonNull MutableData currentData) {
                if (currentData.getValue() != null) {
                    return Transaction.abort();
                }
                currentData.setValue(meta);
                return Transaction.success(currentData);
            }

            @Override
            public void onComplete(@Nullable DatabaseError error, boolean committed, @Nullable DataSnapshot snapshot) {
                if (error != null) {
                    callback.onError("Gagal membuat room: " + error.getMessage());
                    return;
                }
                if (!committed) {
                    // Bentrok kode -> coba kode acak baru
                    attemptCreateRoom(meta, hostMember, attempt + 1, callback);
                    return;
                }
                sanitizeMemberForWrite(hostMember);
                hostMember.setOnline(true);
                hostMember.setLastUpdated(currentServerTimeMs());
                roomNode.child("members")
                        .child(hostMember.getUid())
                        .setValue(hostMember)
                        .addOnSuccessListener(u -> callback.onSuccess(code))
                        .addOnFailureListener(e -> callback.onError(e.getMessage()));
            }
        });
    }

    public void joinRoom(String rawRoomCode, Member member, RoomCallback callback) {
        String roomCode = RoomCodeUtil.normalize(rawRoomCode);
        if (!RoomCodeUtil.isValid(roomCode)) {
            callback.onError("Format kode room tidak valid (harus 6 karakter huruf/angka).");
            return;
        }
        DatabaseReference roomNode = roomsRef.child(roomCode);
        roomNode.child("meta").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    callback.onError("Room " + roomCode + " tidak ditemukan.");
                    return;
                }
                String status = snapshot.child("status").getValue(String.class);
                if (Constants.ROOM_FINISHED.equals(status)) {
                    callback.onError("Konvoi di room " + roomCode + " sudah berakhir.");
                    return;
                }
                sanitizeMemberForWrite(member);
                member.setOnline(true);
                member.setLastUpdated(currentServerTimeMs());
                roomNode.child("members").child(member.getUid()).setValue(member)
                        .addOnSuccessListener(u -> callback.onSuccess(roomCode))
                        .addOnFailureListener(e -> callback.onError(e.getMessage()));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onError(error.getMessage());
            }
        });
    }

    private static volatile long serverTimeOffsetMs = 0L;

    public static long currentServerTimeMs() {
        return System.currentTimeMillis() + serverTimeOffsetMs;
    }

    /**
     * Mengaktifkan presence system (.info/connected + onDisconnect + .info/serverTimeOffset):
     * Jika HP mati / sinyal putus mendadak, status online otomatis false (Last Known Location),
     * dan offset jam server disinkronkan agar perbedaan jam antar HP tidak menyebabkan false offline.
     */
    public void monitorConnectionAndPresence(String roomCode, String uid, ConnectionListener listener) {
        if (roomCode == null || uid == null) return;
        DatabaseReference offsetRef = database.getReference(".info/serverTimeOffset");
        registerListener(offsetRef, new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Long offset = snapshot.getValue(Long.class);
                if (offset != null) serverTimeOffsetMs = offset;
            }
            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });

        DatabaseReference connectedRef = database.getReference(".info/connected");
        DatabaseReference myMemberRef = roomsRef.child(roomCode).child("members").child(uid);

        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean connected = snapshot.getValue(Boolean.class);
                boolean isConnected = Boolean.TRUE.equals(connected);
                if (isConnected) {
                    Map<String, Object> disconnectUpdate = new HashMap<>();
                    disconnectUpdate.put("online", false);
                    disconnectUpdate.put("lastUpdated", ServerValue.TIMESTAMP);
                    myMemberRef.onDisconnect().updateChildren(disconnectUpdate);

                    Map<String, Object> onlineUpdate = new HashMap<>();
                    onlineUpdate.put("online", true);
                    onlineUpdate.put("lastUpdated", ServerValue.TIMESTAMP);
                    myMemberRef.updateChildren(onlineUpdate);
                }
                if (listener != null) {
                    listener.onConnectionChanged(isConnected);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(connectedRef, vel);
    }

    public void updateMemberLocation(String roomCode, String uid, double lat, double lng,
                                     float speed, float bearing, @Nullable String status) {
        updateMemberLocationWithCallback(roomCode, uid, lat, lng, speed, bearing, status, null);
    }

    public void updateMemberLocationWithCallback(String roomCode, String uid, double lat, double lng,
                                                 float speed, float bearing, @Nullable String status,
                                                 @Nullable Runnable onServerAcknowledged) {
        if (roomCode == null || uid == null) return;
        if (!isValidCoord(lat, lng)) return;
        float safeSpeed = Float.isNaN(speed) || Float.isInfinite(speed)
                ? 0f : Math.max(0f, Math.min(400f, speed));
        float safeBearing = Float.isNaN(bearing) || Float.isInfinite(bearing) ? 0f : bearing;
        Map<String, Object> updates = new HashMap<>();
        updates.put("lat", lat);
        updates.put("lng", lng);
        updates.put("speed", safeSpeed);
        updates.put("bearing", safeBearing);
        updates.put("online", true);
        if (status != null) {
            updates.put("status", status);
        }
        updates.put("lastUpdated", ServerValue.TIMESTAMP);

        roomsRef.child(roomCode).child("members").child(uid).updateChildren(updates)
                .addOnSuccessListener(u -> {
                    if (onServerAcknowledged != null) onServerAcknowledged.run();
                });
    }

    private void registerListener(Query query, ValueEventListener vel) {
        query.addValueEventListener(vel);
        activeListeners.add(new Pair<>(query, vel));
    }

    public void detachAllListeners() {
        for (Pair<Query, ValueEventListener> pair : activeListeners) {
            pair.first.removeEventListener(pair.second);
        }
        activeListeners.clear();
        seenBroadcastIds.clear();
        seenVoiceClipIds.clear();
    }

    public void listenRoomMeta(String roomCode, RoomMetaListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                RoomMeta meta = snapshot.getValue(RoomMeta.class);
                if (meta != null) {
                    listener.onMetaLoaded(meta);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("meta"), vel);
    }

    public ValueEventListener listenMembers(String roomCode, MembersListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<Member> list = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    Member m = child.getValue(Member.class);
                    if (m != null && m.getUid() != null) list.add(m);
                }
                listener.onMembersUpdated(list);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("members"), vel);
        return vel;
    }

    public void requestTransit(String roomCode, TransitPoint transit) {
        if (roomCode == null || transit == null) return;
        String authUid = getAuthenticatedUid();
        if (authUid == null) return;
        double lat = transit.getLat();
        double lng = transit.getLng();
        if (Double.isNaN(lat) || Double.isNaN(lng) || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            return;
        }
        transit.setName(sanitizeBoundedText(transit.getName(), "Titik Singgah", 120));
        transit.setCategory(sanitizeBoundedText(transit.getCategory(), "CUSTOM", 40));
        transit.setRequestedByUid(authUid);
        transit.setRequestedByName(sanitizeBoundedText(transit.getRequestedByName(), "Pengendara", 80));
        if (!"PENDING".equals(transit.getStatus()) && !"APPROVED".equals(transit.getStatus())) {
            transit.setStatus("PENDING");
        }
        DatabaseReference ref = roomsRef.child(roomCode).child("transits").push();
        transit.setId(ref.getKey());
        ref.setValue(transit);
    }

    public void updateTransitStatus(String roomCode, String transitId, String status) {
        if (roomCode == null || transitId == null) return;
        roomsRef.child(roomCode).child("transits").child(transitId).child("status").setValue(status);
    }

    public ValueEventListener listenTransits(String roomCode, TransitListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<TransitPoint> list = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    TransitPoint tp = child.getValue(TransitPoint.class);
                    if (tp != null) list.add(tp);
                }
                listener.onTransitUpdated(list);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("transits"), vel);
        return vel;
    }

    /**
     * Antrean broadcast append-only (push) agar pesan bersamaan dari Host/AI/SOS tidak saling menimpa.
     * Menyertakan senderUid terverifikasi FirebaseAuth dan timestamp server.
     */
    public void sendBroadcast(String roomCode, String senderName, String message) {
        if (roomCode == null || message == null || message.trim().isEmpty()) return;
        String senderUid = getAuthenticatedUid();
        if (senderUid == null) return;
        String safeSender = sanitizeBoundedText(senderName, "KoncoDalan", 80);
        String safeMessage = sanitizeBoundedText(message, "", 500);
        if (safeMessage.isEmpty()) return;
        Map<String, Object> data = new HashMap<>();
        data.put("sender", safeSender);
        data.put("senderUid", senderUid);
        data.put("message", safeMessage);
        data.put("timestamp", ServerValue.TIMESTAMP);
        roomsRef.child(roomCode).child("broadcasts").push().setValue(data);
    }

    public ValueEventListener listenBroadcasts(String roomCode, BroadcastListener listener) {
        final boolean[] initialLoaded = {false};
        Query query = roomsRef.child(roomCode).child("broadcasts").limitToLast(5);
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!initialLoaded[0]) {
                    initialLoaded[0] = true;
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String id = child.getKey();
                        if (id != null) seenBroadcastIds.add(id);
                    }
                    return;
                }
                for (DataSnapshot child : snapshot.getChildren()) {
                    String id = child.getKey();
                    if (id == null || seenBroadcastIds.contains(id)) continue;
                    String sender = child.child("sender").getValue(String.class);
                    String msg = child.child("message").getValue(String.class);
                    if (sender != null && msg != null) {
                        seenBroadcastIds.add(id);
                        listener.onNewBroadcast(id, sender, msg);
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(query, vel);
        return vel;
    }

    /**
     * Kirim klip suara Walkie-Talkie singkat (AMR_NB base64 <= 32 KB) ke rombongan.
     */
    public void sendVoiceClip(String roomCode, String senderName, String audioBase64, long durationMs) {
        if (roomCode == null || audioBase64 == null || audioBase64.isEmpty() || audioBase64.length() > 32_000) {
            return;
        }
        String senderUid = getAuthenticatedUid();
        if (senderUid == null) return;
        Map<String, Object> data = new HashMap<>();
        data.put("sender", sanitizeBoundedText(senderName, "Pengendara", 80));
        data.put("senderUid", senderUid);
        data.put("audioBase64", audioBase64);
        data.put("durationMs", Math.max(0L, Math.min(8000L, durationMs)));
        data.put("timestamp", ServerValue.TIMESTAMP);
        roomsRef.child(roomCode).child("voice_clips").push().setValue(data);
    }

    public ValueEventListener listenVoiceClips(String roomCode, @Nullable String myUid, VoiceClipListener listener) {
        final boolean[] initialLoaded = {false};
        Query query = roomsRef.child(roomCode).child("voice_clips").limitToLast(3);
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!initialLoaded[0]) {
                    initialLoaded[0] = true;
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String id = child.getKey();
                        if (id != null) seenVoiceClipIds.add(id);
                    }
                    return;
                }
                for (DataSnapshot child : snapshot.getChildren()) {
                    String id = child.getKey();
                    if (id == null || seenVoiceClipIds.contains(id)) continue;
                    String senderUid = child.child("senderUid").getValue(String.class);
                    if (myUid != null && myUid.equals(senderUid)) {
                        seenVoiceClipIds.add(id);
                        continue; // jangan putar ulang suara sendiri (anti-echo)
                    }
                    String sender = child.child("sender").getValue(String.class);
                    String audio = child.child("audioBase64").getValue(String.class);
                    if (sender != null && audio != null && !audio.isEmpty()) {
                        seenVoiceClipIds.add(id);
                        listener.onNewVoiceClip(id, sender, audio);
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(query, vel);
        return vel;
    }

    public void reportHazard(String roomCode, Hazard hazard) {
        if (roomCode == null || hazard == null) return;
        if (!isValidCoord(hazard.getLat(), hazard.getLng())) return;
        String reporterUid = getAuthenticatedUid();
        if (reporterUid == null) return;
        hazard.setReportedByUid(reporterUid);
        hazard.setReportedBy(sanitizeBoundedText(hazard.getReportedBy(), "Pengendara", 80));
        String t = hazard.getType();
        if (!"MACET".equals(t) && !"LUBANG".equals(t) && !"HUJAN".equals(t) && !"BAHAYA".equals(t)) {
            hazard.setType("BAHAYA");
        }
        DatabaseReference ref = roomsRef.child(roomCode).child("hazards").push();
        hazard.setId(ref.getKey());
        ref.setValue(hazard);
    }

    public ValueEventListener listenHazards(String roomCode, HazardListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<Hazard> list = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    Hazard h = child.getValue(Hazard.class);
                    if (h != null) list.add(h);
                }
                listener.onHazardsUpdated(list);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("hazards"), vel);
        return vel;
    }

    public void updateRoomStatus(String roomCode, String status) {
        if (roomCode == null || status == null) return;
        roomsRef.child(roomCode).child("meta").child("status").setValue(status);
    }

    public void setSweeper(String roomCode, String sweeperUid) {
        if (roomCode == null) return;
        roomsRef.child(roomCode).child("meta").child("sweeperUid").setValue(sweeperUid);
    }

    public void updateSeparationThreshold(String roomCode, float meters) {
        if (roomCode == null || Float.isNaN(meters) || Float.isInfinite(meters)) return;
        roomsRef.child(roomCode).child("meta").child("separationThresholdMeters").setValue(Math.max(250f, meters));
    }

    /**
     * Ambil alih peran Host secara atomik (runTransaction) jika Host asli terputus >= 2 menit.
     */
    public void claimHostRole(String roomCode, String newHostUid) {
        claimHostRole(roomCode, newHostUid, null);
    }

    public void claimHostRole(String roomCode, String newHostUid, @Nullable RoomCallback callback) {
        if (roomCode == null || newHostUid == null) return;
        roomsRef.child(roomCode).child("meta").runTransaction(new Transaction.Handler() {
            @NonNull
            @Override
            public Transaction.Result doTransaction(@NonNull MutableData currentData) {
                Object val = currentData.getValue();
                if (val == null) return Transaction.abort();
                String status = currentData.child("status").getValue(String.class);
                if (Constants.ROOM_FINISHED.equals(status)) return Transaction.abort();
                currentData.child("hostUid").setValue(newHostUid);
                return Transaction.success(currentData);
            }

            @Override
            public void onComplete(@Nullable DatabaseError error, boolean committed, @Nullable DataSnapshot snapshot) {
                if (callback == null) return;
                if (error != null) {
                    callback.onError("Gagal ambil alih Host: " + error.getMessage());
                } else if (!committed) {
                    callback.onError("Host tidak dapat diambil alih saat ini.");
                } else {
                    callback.onSuccess(roomCode);
                }
            }
        });
    }

    public void clearTransits(String roomCode) {
        if (roomCode == null) return;
        roomsRef.child(roomCode).child("transits").removeValue();
    }

    /**
     * Akhiri room secara berurutan: set status FINISHED (dan hapus koordinat tujuan) terlebih dahulu,
     * lalu bersihkan transits, hazards, broadcasts, dan seluruh node members (termasuk yang offline)
     * demi privasi lokasi.
     */
    public void finishAndCleanupRoom(String roomCode) {
        if (roomCode == null) return;
        DatabaseReference roomNode = roomsRef.child(roomCode);
        Map<String, Object> metaFinish = new HashMap<>();
        metaFinish.put("status", Constants.ROOM_FINISHED);
        metaFinish.put("finishedAt", ServerValue.TIMESTAMP);
        metaFinish.put("destinationName", "");
        metaFinish.put("destLat", 0.0);
        metaFinish.put("destLng", 0.0);
        roomNode.child("meta").updateChildren(metaFinish)
                .addOnSuccessListener(u -> cleanupFinishedRoomData(roomCode));
    }

    /**
     * Hapus node sementara (transit, hazard, broadcast, members) saat Host mengakhiri konvoi
     * demi privasi lokasi (termasuk anggota yang offline) & kebersihan DB.
     */
    public void cleanupFinishedRoomData(String roomCode) {
        if (roomCode == null) return;
        DatabaseReference roomNode = roomsRef.child(roomCode);
        roomNode.child("transits").removeValue();
        roomNode.child("hazards").removeValue();
        roomNode.child("broadcasts").removeValue();
        roomNode.child("voice_clips").removeValue();
        roomNode.child("members").removeValue();
    }

    @Nullable
    private String getAuthenticatedUid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    private static boolean isValidCoord(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0 && lng >= -180.0 && lng <= 180.0;
    }

    private void sanitizeMemberForWrite(Member member) {
        if (member == null) return;
        member.setName(sanitizeBoundedText(member.getName(), "Pengendara", 80));
        if (!isValidCoord(member.getLat(), member.getLng())) {
            member.setLat(Constants.DEFAULT_LAT);
            member.setLng(Constants.DEFAULT_LNG);
        }
        float spd = member.getSpeed();
        member.setSpeed(Float.isFinite(spd) ? Math.max(0f, Math.min(400f, spd)) : 0f);
        if (!Float.isFinite(member.getBearing())) {
            member.setBearing(0f);
        }
        if (!"MOTOR".equals(member.getVehicleType()) && !"MOBIL".equals(member.getVehicleType())) {
            member.setVehicleType("MOTOR");
        }
        if (member.getStatus() == null || member.getStatus().trim().isEmpty()) {
            member.setStatus(Constants.STATUS_OK);
        }
    }

    private static String sanitizeBoundedText(@Nullable String raw, String fallback, int maxLen) {
        if (raw == null) return fallback;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return fallback;
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    public void leaveRoom(String roomCode, String uid) {
        if (roomCode == null || uid == null) return;
        DatabaseReference myRef = roomsRef.child(roomCode).child("members").child(uid);
        myRef.onDisconnect().cancel();
        myRef.removeValue();
    }
}
