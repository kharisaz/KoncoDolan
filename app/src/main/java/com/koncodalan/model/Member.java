package com.koncodalan.model;

import androidx.annotation.Keep;

@Keep
public class Member {
    private String uid;
    private String name;
    private String photoUrl;
    private String vehicleType; // "MOTOR" atau "MOBIL"
    private double lat;
    private double lng;
    private float speed;        // km/jam
    private float bearing;      // sudut arah kompas (0 - 360 derajat)
    private String status;      // "OK", "STOPPED", "LOW_FUEL", "REST_REQ", "SOS"
    private long lastUpdated;
    private boolean online = true;

    // Wajib ada untuk deserialisasi Firebase
    public Member() {}

    public Member(String uid, String name, String photoUrl, String vehicleType,
                  double lat, double lng, float speed, float bearing,
                  String status, long lastUpdated) {
        this.uid = uid;
        this.name = name;
        this.photoUrl = photoUrl;
        this.vehicleType = vehicleType;
        this.lat = lat;
        this.lng = lng;
        this.speed = speed;
        this.bearing = bearing;
        this.status = status;
        this.lastUpdated = lastUpdated;
        this.online = true;
    }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPhotoUrl() { return photoUrl; }
    public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }

    public String getVehicleType() { return vehicleType; }
    public void setVehicleType(String vehicleType) { this.vehicleType = vehicleType; }

    public double getLat() { return lat; }
    public void setLat(double lat) { this.lat = lat; }

    public double getLng() { return lng; }
    public void setLng(double lng) { this.lng = lng; }

    public float getSpeed() { return speed; }
    public void setSpeed(float speed) { this.speed = speed; }

    public float getBearing() { return bearing; }
    public void setBearing(float bearing) { this.bearing = bearing; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public long getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(long lastUpdated) { this.lastUpdated = lastUpdated; }

    public boolean isOnline() { return online; }
    public void setOnline(boolean online) { this.online = online; }
}
