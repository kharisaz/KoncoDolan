package com.koncodalan.model;

import androidx.annotation.Keep;

@Keep
public class TransitPoint {
    private String id;
    private String name;
    private String category;        // "SPBU", "MASJID", "REST_AREA", "BENGKEL"
    private double lat;
    private double lng;
    private String requestedByUid;
    private String requestedByName;
    private String status;          // "PENDING", "APPROVED", "REJECTED"
    private long timestamp;

    public TransitPoint() {}

    public TransitPoint(String id, String name, String category, double lat, double lng,
                        String requestedByUid, String requestedByName,
                        String status, long timestamp) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.lat = lat;
        this.lng = lng;
        this.requestedByUid = requestedByUid;
        this.requestedByName = requestedByName;
        this.status = status;
        this.timestamp = timestamp;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public double getLat() { return lat; }
    public void setLat(double lat) { this.lat = lat; }

    public double getLng() { return lng; }
    public void setLng(double lng) { this.lng = lng; }

    public String getRequestedByUid() { return requestedByUid; }
    public void setRequestedByUid(String requestedByUid) { this.requestedByUid = requestedByUid; }

    public String getRequestedByName() { return requestedByName; }
    public void setRequestedByName(String requestedByName) { this.requestedByName = requestedByName; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}