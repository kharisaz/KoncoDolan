package com.koncodalan.model;

import androidx.annotation.Keep;
import com.koncodalan.util.Constants;

@Keep
public class RoomMeta {
    private String roomCode;
    private String hostUid;
    private String sweeperUid;
    private String destinationName;
    private double destLat;
    private double destLng;
    private String status; // "WAITING", "ACTIVE", atau "FINISHED"
    private float separationThresholdMeters = Constants.DEFAULT_SEPARATION_METERS;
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
        this.separationThresholdMeters = Constants.DEFAULT_SEPARATION_METERS;
    }

    public String getRoomCode() { return roomCode; }
    public void setRoomCode(String roomCode) { this.roomCode = roomCode; }

    public String getHostUid() { return hostUid; }
    public void setHostUid(String hostUid) { this.hostUid = hostUid; }

    public String getSweeperUid() { return sweeperUid; }
    public void setSweeperUid(String sweeperUid) { this.sweeperUid = sweeperUid; }

    public String getDestinationName() { return destinationName; }
    public void setDestinationName(String destinationName) { this.destinationName = destinationName; }

    public double getDestLat() { return destLat; }
    public void setDestLat(double destLat) { this.destLat = destLat; }

    public double getDestLng() { return destLng; }
    public void setDestLng(double destLng) { this.destLng = destLng; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public float getSeparationThresholdMeters() {
        return separationThresholdMeters > 0f ? separationThresholdMeters : Constants.DEFAULT_SEPARATION_METERS;
    }
    public void setSeparationThresholdMeters(float separationThresholdMeters) {
        this.separationThresholdMeters = separationThresholdMeters;
    }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
