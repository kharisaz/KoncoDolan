package com.koncodalan.data.local;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "trip_history")
public class TripHistoryEntity {

    @PrimaryKey(autoGenerate = true)
    public volatile int id;

    public String roomCode;
    public String destinationName;
    public long timestamp;
    public double totalDistanceKm;
    public int memberCount;
    public long durationMinutes;
    public String transitSummary;
    public float avgSpeedKmh;
    public float maxSpeedKmh;
    public int sosCount;
    public String role;
    public String vehicleType;
    public int hazardCount;
    public String aiDebriefJson;
    public String routeTraceJson;
}
