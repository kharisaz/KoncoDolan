package com.koncodalan.data.remote;

import android.util.Pair;
import androidx.annotation.NonNull;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.model.TransitPoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class FirebaseRoomManager {

    private final DatabaseReference roomsRef;
    private final List<Pair<DatabaseReference, ValueEventListener>> activeListeners = new ArrayList<>();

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
        void onNewBroadcast(String senderName, String message);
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

    public FirebaseRoomManager() {
        this.roomsRef = FirebaseDatabase.getInstance().getReference("rooms");
    }

    public String generateRoomCode() {
        int num = 100 + new Random().nextInt(900);
        return "KNC" + num;
    }

    public void createRoom(RoomMeta meta, Member hostMember, RoomCallback callback) {
        String code = meta.getRoomCode();
        DatabaseReference roomNode = roomsRef.child(code);
        roomNode.child("meta").setValue(meta)
                .addOnSuccessListener(unused -> roomNode.child("members")
                        .child(hostMember.getUid())
                        .setValue(hostMember)
                        .addOnSuccessListener(u -> callback.onSuccess(code))
                        .addOnFailureListener(e -> callback.onError(e.getMessage())))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    public void joinRoom(String roomCode, Member member, RoomCallback callback) {
        DatabaseReference roomNode = roomsRef.child(roomCode);
        roomNode.child("meta").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    callback.onError("Room " + roomCode + " tidak ditemukan.");
                    return;
                }
                String status = snapshot.child("status").getValue(String.class);
                if ("FINISHED".equals(status)) {
                    callback.onError("Konvoi di room " + roomCode + " sudah berakhir.");
                    return;
                }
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

    public void upsertMember(String roomCode, Member member) {
        if (roomCode == null || member == null || member.getUid() == null) return;
        roomsRef.child(roomCode).child("members").child(member.getUid()).setValue(member);
    }

    public void updateMemberLocation(String roomCode, String uid, double lat, double lng,
                                     float speed, float bearing, String status) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("lat", lat);
        updates.put("lng", lng);
        updates.put("speed", speed);
        updates.put("bearing", bearing);
        if (status != null) {
            updates.put("status", status);
        }
        updates.put("lastUpdated", System.currentTimeMillis());

        roomsRef.child(roomCode).child("members").child(uid).updateChildren(updates);
    }

    private void registerListener(DatabaseReference ref, ValueEventListener vel) {
        ref.addValueEventListener(vel);
        activeListeners.add(new Pair<>(ref, vel));
    }

    public void detachAllListeners() {
        for (Pair<DatabaseReference, ValueEventListener> pair : activeListeners) {
            pair.first.removeEventListener(pair.second);
        }
        activeListeners.clear();
    }

    public void fetchRoomMeta(String roomCode, RoomMetaListener listener) {
        roomsRef.child(roomCode).child("meta")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        RoomMeta meta = snapshot.getValue(RoomMeta.class);
                        if (meta != null) {
                            listener.onMetaLoaded(meta);
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {}
                });
    }

    public ValueEventListener listenMembers(String roomCode, MembersListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<Member> list = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    Member m = child.getValue(Member.class);
                    if (m != null) list.add(m);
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

    public void sendBroadcast(String roomCode, String senderName, String message) {
        Map<String, Object> data = new HashMap<>();
        data.put("sender", senderName);
        data.put("message", message);
        data.put("timestamp", System.currentTimeMillis());
        roomsRef.child(roomCode).child("latest_broadcast").setValue(data);
        roomsRef.child(roomCode).child("logs").push().setValue(data);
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

    public ValueEventListener listenBroadcast(String roomCode, BroadcastListener listener) {
        final long attachedAtMs = System.currentTimeMillis() - 2000L;
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String sender = snapshot.child("sender").getValue(String.class);
                String msg = snapshot.child("message").getValue(String.class);
                Long ts = snapshot.child("timestamp").getValue(Long.class);
                // Abaikan pesan broadcast lama yang dikirim sebelum user masuk room
                if (ts != null && ts < attachedAtMs) return;
                if (sender != null && msg != null) {
                    listener.onNewBroadcast(sender, msg);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("latest_broadcast"), vel);
        return vel;
    }

    public void updateRoomStatus(String roomCode, String status) {
        roomsRef.child(roomCode).child("meta").child("status").setValue(status);
    }

    public void setSweeper(String roomCode, String sweeperUid) {
        roomsRef.child(roomCode).child("meta").child("sweeperUid").setValue(sweeperUid);
    }

    public ValueEventListener listenSweeper(String roomCode, SweeperListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                listener.onSweeperChanged(snapshot.getValue(String.class));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("meta").child("sweeperUid"), vel);
        return vel;
    }

    public ValueEventListener listenRoomStatus(String roomCode, RoomStatusListener listener) {
        ValueEventListener vel = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String status = snapshot.getValue(String.class);
                if (status != null) {
                    listener.onStatusChanged(status);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        registerListener(roomsRef.child(roomCode).child("meta").child("status"), vel);
        return vel;
    }

    public void clearTransits(String roomCode) {
        roomsRef.child(roomCode).child("transits").removeValue();
    }

    public void leaveRoom(String roomCode, String uid) {
        roomsRef.child(roomCode).child("members").child(uid).removeValue();
    }
}