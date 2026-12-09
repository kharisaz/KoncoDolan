package com.koncodalan.data.remote;

import android.util.Pair;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
                hostMember.setOnline(true);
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
                member.setOnline(true);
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

    /**
     * Mengaktifkan presence system (.info/connected + onDisconnect):
     * Jika HP mati / sinyal putus mendadak, status online otomatis false (Last Known Location),
     * dan indikator Offline/Online di UI diperbarui real-time.
     */
    public void monitorConnectionAndPresence(String roomCode, String uid, ConnectionListener listener) {
        if (roomCode == null || uid == null) return;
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
                    onlineUpdate.put("lastUpdated", System.currentTimeMillis());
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
        if (roomCode == null || uid == null) return;
        Map<String, Object> updates = new HashMap<>();
        updates.put("lat", lat);
        updates.put("lng", lng);
        updates.put("speed", speed);
        updates.put("bearing", bearing);
        updates.put("online", true);
        if (status != null) {
            updates.put("status", status);
        }
        updates.put("lastUpdated", System.currentTimeMillis());

        roomsRef.child(roomCode).child("members").child(uid).updateChildren(updates);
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
     */
    public void sendBroadcast(String roomCode, String senderName, String message) {
        if (roomCode == null || message == null || message.trim().isEmpty()) return;
        Map<String, Object> data = new HashMap<>();
        data.put("sender", senderName != null ? senderName : "KoncoDalan");
        data.put("message", message.trim());
        data.put("timestamp", System.currentTimeMillis());
        roomsRef.child(roomCode).child("broadcasts").push().setValue(data);
    }

    public ValueEventListener listenBroadcasts(String roomCode, BroadcastListener listener) {
        final long attachedAtMs = System.currentTimeMillis() - 2000L;
        Query query = roomsRef.child(roomCode).child("broadcasts").limitToLast(5);
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot child : snapshot.getChildren()) {
                    String id = child.getKey();
                    if (id == null || seenBroadcastIds.contains(id)) continue;
                    Long ts = child.child("timestamp").getValue(Long.class);
                    if (ts != null && ts < attachedAtMs) {
                        seenBroadcastIds.add(id);
                        continue;
                    }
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

    public void reportHazard(String roomCode, Hazard hazard) {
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
        roomsRef.child(roomCode).child("meta").child("status").setValue(status);
    }

    public void setSweeper(String roomCode, String sweeperUid) {
        roomsRef.child(roomCode).child("meta").child("sweeperUid").setValue(sweeperUid);
    }

    public void updateSeparationThreshold(String roomCode, float meters) {
        roomsRef.child(roomCode).child("meta").child("separationThresholdMeters").setValue(meters);
    }

    /**
     * Ambil alih peran Host jika Host asli terputus > 2 menit.
     */
    public void claimHostRole(String roomCode, String newHostUid) {
        if (roomCode == null || newHostUid == null) return;
        roomsRef.child(roomCode).child("meta").child("hostUid").setValue(newHostUid);
    }

    public void clearTransits(String roomCode) {
        roomsRef.child(roomCode).child("transits").removeValue();
    }

    /**
     * Hapus node sementara (transit, hazard, broadcast) saat Host mengakhiri konvoi demi privasi & kebersihan DB.
     */
    public void cleanupFinishedRoomData(String roomCode) {
        if (roomCode == null) return;
        DatabaseReference roomNode = roomsRef.child(roomCode);
        roomNode.child("transits").removeValue();
        roomNode.child("hazards").removeValue();
        roomNode.child("broadcasts").removeValue();
    }

    public void leaveRoom(String roomCode, String uid) {
        if (roomCode == null || uid == null) return;
        DatabaseReference myRef = roomsRef.child(roomCode).child("members").child(uid);
        myRef.onDisconnect().cancel();
        myRef.removeValue();
    }
}
