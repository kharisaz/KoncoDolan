package com.koncodalan.model;

import androidx.annotation.Keep;

@Keep
public class Hazard {
    private String id;
    private String type;       // "MACET", "LUBANG", "HUJAN"
    private double lat;
    private double lng;
    private String reportedBy;
    private String reportedByUid;
    private long timestamp;

    // Wajib ada untuk deserialisasi Firebase Realtime Database
    public Hazard() {}

    public Hazard(String id, String type, double lat, double lng, String reportedBy, long timestamp) {
        this(id, type, lat, lng, reportedBy, null, timestamp);
    }

    public Hazard(String id, String type, double lat, double lng,
                  String reportedBy, String reportedByUid, long timestamp) {
        this.id = id;
        this.type = type;
        this.lat = lat;
        this.lng = lng;
        this.reportedBy = reportedBy;
        this.reportedByUid = reportedByUid;
        this.timestamp = timestamp;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public double getLat() { return lat; }
    public void setLat(double lat) { this.lat = lat; }

    public double getLng() { return lng; }
    public void setLng(double lng) { this.lng = lng; }

    public String getReportedBy() { return reportedBy; }
    public void setReportedBy(String reportedBy) { this.reportedBy = reportedBy; }

    public String getReportedByUid() { return reportedByUid; }
    public void setReportedByUid(String reportedByUid) { this.reportedByUid = reportedByUid; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
