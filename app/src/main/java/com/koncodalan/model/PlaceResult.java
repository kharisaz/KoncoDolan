package com.koncodalan.model;

import androidx.annotation.Keep;
import java.util.ArrayList;
import java.util.List;

@Keep
public class PlaceResult {
    private final String description;
    private final String name;
    private final String address;
    private final String category;
    private final double lat;
    private final double lng;
    private final float distanceMeters;
    private final String openingHours;
    private final String brand;
    private final String phone;
    private final List<String> facilities;

    public PlaceResult(String name, String address, String category,
                       double lat, double lng, float distanceMeters) {
        this(name, address, category, lat, lng, distanceMeters, "", "", "", null);
    }

    public PlaceResult(String name, String address, String category,
                       double lat, double lng, float distanceMeters,
                       String openingHours, String brand, String phone,
                       List<String> facilities) {
        this(name, address, category, lat, lng, distanceMeters, openingHours, brand, phone, facilities, "");
    }

    public PlaceResult(String name, String address, String category, double lat, double lng,
                       float distanceMeters, String openingHours, String brand, String phone,
                       List<String> facilities, String description) {
        this.description = description;
        this.name = name != null ? name : "Lokasi";
        this.address = address != null ? address : "";
        this.category = category != null ? category : "PLACE";
        this.lat = lat;
        this.lng = lng;
        this.distanceMeters = distanceMeters;
        this.openingHours = openingHours != null ? openingHours : "";
        this.brand = brand != null ? brand : "";
        this.phone = phone != null ? phone : "";
        this.facilities = facilities != null ? new ArrayList<>(facilities) : new ArrayList<>();
    }

    public String getDescription() { return description == null ? "" : description; }
    public String getName() { return name; }
    public String getAddress() { return address; }
    public String getCategory() { return category; }
    public double getLat() { return lat; }
    public double getLng() { return lng; }
    public float getDistanceMeters() { return distanceMeters; }
    public String getOpeningHours() { return openingHours; }
    public String getBrand() { return brand; }
    public String getPhone() { return phone; }
    public List<String> getFacilities() { return facilities; }

    public String getStableKey() {
        return name.toLowerCase(java.util.Locale.US).trim() + "_"
                + Math.round(lat * 10000.0) + "_" + Math.round(lng * 10000.0);
    }
}
