package com.koncodalan.model;

import androidx.annotation.Keep;

/**
 * Representasi satu langkah manuver navigasi turn-by-turn dari OSRM.
 */
@Keep
public class RouteStep {
    private final String maneuverType;
    private final String maneuverModifier;
    private final String roadName;
    private final String instruction;
    private final double distanceMeters;
    private final double maneuverLat;
    private final double maneuverLng;

    public RouteStep(String maneuverType, String maneuverModifier, String roadName,
                     String instruction, double distanceMeters,
                     double maneuverLat, double maneuverLng) {
        this.maneuverType = maneuverType != null ? maneuverType : "";
        this.maneuverModifier = maneuverModifier != null ? maneuverModifier : "";
        this.roadName = roadName != null ? roadName : "";
        this.instruction = instruction != null ? instruction : "Lurus terus";
        this.distanceMeters = Math.max(0.0, distanceMeters);
        this.maneuverLat = maneuverLat;
        this.maneuverLng = maneuverLng;
    }

    public String getManeuverType() { return maneuverType; }
    public String getManeuverModifier() { return maneuverModifier; }
    public String getRoadName() { return roadName; }
    public String getInstruction() { return instruction; }
    public double getDistanceMeters() { return distanceMeters; }
    public double getManeuverLat() { return maneuverLat; }
    public double getManeuverLng() { return maneuverLng; }
}
