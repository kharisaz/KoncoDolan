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

    @Test
    public void computeScores_nullEntityAndExtremePenaltiesStayWithinBounds() {
        TripDebriefCalculator.Scores def = TripDebriefCalculator.computeScores(null);
        assertEquals(85, def.paceScore);
        assertEquals(85, def.cohesionScore);
        assertEquals(90, def.safetyScore);

        TripHistoryEntity extreme = new TripHistoryEntity();
        extreme.avgSpeedKmh = 30f;
        extreme.maxSpeedKmh = 180f;
        extreme.memberCount = 10;
        extreme.durationMinutes = 120;
        extreme.sosCount = 5;
        extreme.hazardCount = 10;

        TripDebriefCalculator.Scores s = TripDebriefCalculator.computeScores(extreme);
        assertTrue("Pace score must clamp >= 45", s.paceScore >= 45 && s.paceScore <= 98);
        assertTrue("Cohesion score must clamp >= 50", s.cohesionScore >= 50 && s.cohesionScore <= 98);
        assertTrue("Safety score must clamp >= 40", s.safetyScore >= 40 && s.safetyScore <= 99);
    }

    @Test
    public void buildOfflineBriefing_andDebrief_coverCarLargeGroupAndAllRoles() {
        JsonObject carGroup = TripDebriefCalculator.buildOfflineBriefing(
                "Malang", "MOBIL", 6, 30.0, 45.0, "Siang");
        assertEquals(350, carGroup.get("recommended_gap_meters").getAsInt());
        assertTrue(carGroup.get("headline").getAsString().contains("Mobil"));
        assertTrue(carGroup.get("pace_advice").getAsString().contains("Sweeper"));

        TripHistoryEntity hostTrip = new TripHistoryEntity();
        hostTrip.destinationName = "Malang";
        hostTrip.vehicleType = "MOBIL";
        hostTrip.role = "HOST";
        hostTrip.memberCount = 5;
        hostTrip.totalDistanceKm = 30.0;
        hostTrip.durationMinutes = 45;
        hostTrip.avgSpeedKmh = 42f;
        hostTrip.maxSpeedKmh = 55f;
        JsonObject hostDebrief = TripDebriefCalculator.buildOfflineDebrief(
                hostTrip, TripDebriefCalculator.computeScores(hostTrip));
        assertTrue(hostDebrief.get("role_tip").getAsString().contains("Road Captain"));

        hostTrip.role = "MEMBER";
        JsonObject memberDebrief = TripDebriefCalculator.buildOfflineDebrief(
                hostTrip, TripDebriefCalculator.computeScores(hostTrip));
        assertTrue(memberDebrief.get("role_tip").getAsString().contains("PTT"));
    }

    @Test
    public void buildOfflineBriefing_withLiveWeatherAdaptsGapAndChecklistForRain() {
        assertEquals("Cerah", TripDebriefCalculator.translateWmoWeatherCode(0));
        assertEquals("Gerimis", TripDebriefCalculator.translateWmoWeatherCode(53));
        assertEquals("Hujan", TripDebriefCalculator.translateWmoWeatherCode(63));
        assertEquals("Hujan Petir", TripDebriefCalculator.translateWmoWeatherCode(95));

        JsonObject rainy = TripDebriefCalculator.buildOfflineBriefing(
                "Bromo", "MOTOR", 3, 45.0, 80.0, "Siang", "21°C • Hujan");
        assertEquals("21°C • Hujan", rainy.get("weather_summary").getAsString());
        assertEquals(300, rainy.get("recommended_gap_meters").getAsInt());
        assertTrue(rainy.get("pace_advice").getAsString().contains("licin"));
        assertTrue(rainy.getAsJsonArray("checklist").get(2).getAsString().contains("jas hujan"));
    }
}
