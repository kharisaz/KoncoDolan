package com.koncodalan.model;

public class RoomMeta {
    private String roomCode;
    private String hostUid;
    private String destinationName;
    private double destLat;
    private double destLng;
    private String status; // "ACTIVE" atau "FINISHED"
    private long createdAt;

    public RoomMeta() {}

    public RoomMeta(String roomCode, String hostUid, String destinationName,
                    double destLat, double destLng, String status, long createdAt) {
        this.roomCode = roomCode;
        this.hostUid = hostUid;
        this.destinationName = destinationName;
        this.destLat = destLat;
        this.destLng = destLng;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getRoomCode() { return roomCode; }
    public void setRoomCode(String roomCode) { this.roomCode = roomCode; }

    public String getHostUid() { return hostUid; }
    public void setHostUid(String hostUid) { this.hostUid = hostUid; }

    public String getDestinationName() { return destinationName; }
    public void setDestinationName(String destinationName) { this.destinationName = destinationName; }

    public double getDestLat() { return destLat; }
    public void setDestLat(double destLat) { this.destLat = destLat; }

    public double getDestLng() { return destLng; }
    public void setDestLng(double destLng) { this.destLng = destLng; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}