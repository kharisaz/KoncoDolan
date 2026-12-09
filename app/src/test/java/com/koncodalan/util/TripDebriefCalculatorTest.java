package com.koncodalan.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.koncodalan.data.local.TripHistoryEntity;
import org.junit.Test;

public class TripDebriefCalculatorTest {

    @Test
    public void computeScores_rewardsCleanSteadyTripAndPenalizesSosOverspeed() {
        TripHistoryEntity clean = new TripHistoryEntity();
        clean.avgSpeedKmh = 45f;
        clean.maxSpeedKmh = 60f;
        clean.memberCount = 4;
        clean.durationMinutes = 40;
        clean.sosCount = 0;
        clean.hazardCount = 0;

        TripDebriefCalculator.Scores cleanScores = TripDebriefCalculator.computeScores(clean);
        assertTrue(cleanScores.paceScore >= 90);
        assertTrue(cleanScores.safetyScore >= 95);

        TripHistoryEntity rough = new TripHistoryEntity();
        rough.avgSpeedKmh = 40f;
        rough.maxSpeedKmh = 110f;
        rough.memberCount = 4;
        rough.durationMinutes = 40;
        rough.sosCount = 2;
        rough.hazardCount = 4;

        TripDebriefCalculator.Scores roughScores = TripDebriefCalculator.computeScores(rough);
        assertTrue(roughScores.paceScore < cleanScores.paceScore);
        assertTrue(roughScores.safetyScore < cleanScores.safetyScore);
        assertTrue(roughScores.cohesionScore < cleanScores.cohesionScore);
    }

    @Test
    public void buildOfflineBriefing_tightensGapAtNightAndIncludesChecklist() {
        JsonObject night = TripDebriefCalculator.buildOfflineBriefing(
                "Bromo", "MOTOR", 4, 65.0, 120.0, "Malam");
        assertEquals(300, night.get("recommended_gap_meters").getAsInt());
        assertEquals(3, night.getAsJsonArray("checklist").size());
        assertTrue(night.get("headline").getAsString().contains("Bromo"));

        TripHistoryEntity trip = new TripHistoryEntity();
        trip.destinationName = "Bromo";
        trip.vehicleType = "MOTOR";
        trip.role = "SWEEPER";
        trip.memberCount = 4;
        trip.totalDistanceKm = 65.0;
        trip.durationMinutes = 110;
        trip.avgSpeedKmh = 38f;
        trip.maxSpeedKmh = 58f;
        JsonObject debrief = TripDebriefCalculator.buildOfflineDebrief(
                trip, TripDebriefCalculator.computeScores(trip));
        assertTrue(debrief.get("role_tip").getAsString().contains("Sweeper"));
        assertTrue(debrief.get("share_text").getAsString().contains("Bromo"));
    }
}
