package com.koncodalan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.koncodalan.map.RouteManager;
import com.koncodalan.model.PlaceResult;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.osmdroid.util.GeoPoint;

public class RouteManagerTest {

    @Test
    public void splitRouteAtStop_splitsIntoPrimaryAndSecondaryLegs() {
        List<GeoPoint> route = Arrays.asList(
                new GeoPoint(-7.2500, 112.7500),
                new GeoPoint(-7.2600, 112.7500),
                new GeoPoint(-7.2700, 112.7500), // stop near here
                new GeoPoint(-7.2800, 112.7500),
                new GeoPoint(-7.2900, 112.7500)
        );
        GeoPoint stop = new GeoPoint(-7.2702, 112.7501);

        List<List<GeoPoint>> legs = RouteManager.splitRouteAtStop(route, stop);
        assertEquals(2, legs.size());
        assertEquals(3, legs.get(0).size()); // 0..2 (inclusive)
        assertEquals(3, legs.get(1).size()); // 2..4 (inclusive, continuous at stop)
        assertEquals(legs.get(0).get(2), legs.get(1).get(0));
    }

    @Test
    public void filterPlacesAlongRoute_keepsOnlyCorridorPlacesAhead() {
        List<GeoPoint> aheadRoute = Arrays.asList(
                new GeoPoint(-7.2500, 112.7500),
                new GeoPoint(-7.2600, 112.7500),
                new GeoPoint(-7.2700, 112.7500)
        );
        PlaceResult onRoute = new PlaceResult("Masjid Al-Ikhlas", "Jl. Raya", "MASJID",
                -7.2600, 112.7510, 1100f); // ~110m from route, ~1.1km ahead
        PlaceResult farOffRoute = new PlaceResult("Masjid Jauh", "Jl. Lain", "MASJID",
                -7.2600, 112.7750, 2900f); // ~2.7km off route

        List<PlaceResult> filtered = RouteManager.filterPlacesAlongRoute(
                Arrays.asList(farOffRoute, onRoute), aheadRoute, 500f);

        assertEquals(1, filtered.size());
        assertEquals("Masjid Al-Ikhlas", filtered.get(0).getName());
        assertTrue(filtered.get(0).getAddress().contains("Sejalur"));
    }

    @Test
    public void splitRouteAtStop_nullStopReturnsFullPrimaryAndEmptySecondary() {
        List<GeoPoint> route = Collections.singletonList(new GeoPoint(-7.25, 112.75));
        List<List<GeoPoint>> legs = RouteManager.splitRouteAtStop(route, null);
        assertEquals(1, legs.get(0).size());
        assertTrue(legs.get(1).isEmpty());
    }

    @Test
    public void extractRouteSteps_parsesOsrmStepsWithManeuverCoordinates() {
        String sampleJson = "{"
                + "\"legs\":[{"
                + "  \"steps\":["
                + "    {\"name\":\"Jl. Pemuda\",\"distance\":250,\"maneuver\":{\"type\":\"depart\",\"modifier\":\"straight\",\"location\":[112.7500,-7.2600]}},"
                + "    {\"name\":\"Jl. Darmo\",\"distance\":600,\"maneuver\":{\"type\":\"turn\",\"modifier\":\"right\",\"location\":[112.7520,-7.2650]}},"
                + "    {\"name\":\"\",\"distance\":0,\"maneuver\":{\"type\":\"arrive\",\"location\":[112.7550,-7.2700]}}"
                + "  ]"
                + "}]}";
        com.google.gson.JsonObject routeObj = com.google.gson.JsonParser.parseString(sampleJson).getAsJsonObject();
        List<com.koncodalan.model.RouteStep> steps = RouteManager.extractRouteSteps(routeObj);

        assertEquals(3, steps.size());
        assertEquals("depart", steps.get(0).getManeuverType());
        assertEquals("Belok kanan ke Jl. Darmo", steps.get(1).getInstruction());
        assertEquals(-7.2650, steps.get(1).getManeuverLat(), 0.0001);
        assertEquals(112.7520, steps.get(1).getManeuverLng(), 0.0001);
        assertEquals("Tiba di tujuan", steps.get(2).getInstruction());
    }

    @Test
    public void isPointOffRoute_handlesLongRoutesWithoutFalsePositives() {
        // Simulasi rute panjang ~44 km dengan 1.000 titik (stride lama = 12, jarak antar sampel ~530m)
        java.util.List<GeoPoint> longRoute = new java.util.ArrayList<>();
        for (int i = 0; i <= 1000; i++) {
            double lat = -7.2500 - (i * 0.0004);
            longRoute.add(new GeoPoint(lat, 112.7500));
        }
        // Tepat di tengah antara dua vertex pada rute panjang -> HARUS dianggap ON-route (false)
        assertFalse(RouteManager.isPointOffRoute(-7.4502, 112.7500, longRoute, 120f));
        // 300 m ke timur dari garis rute -> HARUS dianggap OFF-route (true)
        assertTrue(RouteManager.isPointOffRoute(-7.4502, 112.7530, longRoute, 120f));
    }

    @Test
    public void filterPlacesAlongRoute_findsPoiOnSparseStraightHighwaySegment() {
        // Jalan tol lurus ~4.4 km hanya dengan 2 vertex OSRM (jarak antar titik 4.4 km)
        List<GeoPoint> sparseHighway = Arrays.asList(
                new GeoPoint(-7.2500, 112.7500),
                new GeoPoint(-7.2900, 112.7500)
        );
        // SPBU tepat di pinggir tol di tengah segmen (~2.2 km ke depan, deviasi ~55 m)
        PlaceResult midSpbu = new PlaceResult("SPBU Rest Area KM 22", "Tol Surabaya-Gempol", "SPBU",
                -7.2700, 112.7505, 2200f);
        // SPBU terlalu dekat titik awal (< 80 m ke depan) -> harus diabaikan
        PlaceResult behindStart = new PlaceResult("SPBU Belakang", "Jl. Lama", "SPBU",
                -7.2502, 112.7500, 22f);

        List<PlaceResult> filtered = RouteManager.filterPlacesAlongRoute(
                Arrays.asList(behindStart, midSpbu), sparseHighway, 600f);

        assertEquals(1, filtered.size());
        assertEquals("SPBU Rest Area KM 22", filtered.get(0).getName());
        assertTrue(filtered.get(0).getDistanceMeters() > 2000f && filtered.get(0).getDistanceMeters() < 2400f);
    }

    @Test
    public void extractRouteSteps_handlesMultiLegTransitAndNullFields() {
        String multiLegJson = "{"
                + "\"legs\":["
                + "  {\"steps\":["
                + "    {\"name\":\"Jl. Ahmad Yani\",\"distance\":400,\"maneuver\":{\"type\":\"depart\",\"modifier\":\"straight\",\"location\":[112.7300,-7.3000]}},"
                + "    {\"name\":null,\"distance\":120,\"maneuver\":{\"type\":\"roundabout\",\"modifier\":\"right\",\"location\":[112.7300,-7.3040]}},"
                + "    {\"name\":\"\",\"distance\":0,\"maneuver\":{\"type\":\"arrive\",\"location\":[112.7300,-7.3060]}}"
                + "  ]},"
                + "  {\"steps\":["
                + "    {\"name\":\"Jl. Raya Waru\",\"distance\":800,\"maneuver\":{\"type\":\"turn\",\"modifier\":\"uturn\",\"location\":[112.7300,-7.3060]}},"
                + "    {\"name\":\"Jl. Juanda\",\"distance\":500,\"maneuver\":{\"type\":\"turn\",\"modifier\":\"sharp left\",\"location\":[112.7350,-7.3100]}},"
                + "    {\"name\":\"\",\"distance\":0,\"maneuver\":{\"type\":\"arrive\",\"location\":[112.7400,-7.3150]}}"
                + "  ]}"
                + "]}";
        com.google.gson.JsonObject routeObj = com.google.gson.JsonParser.parseString(multiLegJson).getAsJsonObject();
        List<com.koncodalan.model.RouteStep> steps = RouteManager.extractRouteSteps(routeObj);

        assertEquals(6, steps.size());
        assertEquals("Masuk bundaran", steps.get(1).getInstruction());
        assertEquals("Putar balik ke Jl. Raya Waru", steps.get(3).getInstruction());
        assertEquals("Belok kiri tajam ke Jl. Juanda", steps.get(4).getInstruction());
        assertEquals("Tiba di tujuan", steps.get(5).getInstruction());
    }

    @Test
    public void deduplicateAndSpread_collapsesCloseDuplicatesAndKeepsNearestFirst() {
        PlaceResult p1 = new PlaceResult("SPBU A", "Jl. 1", "SPBU", -7.2800, 112.7900, 100f);
        PlaceResult p1Dup = new PlaceResult("SPBU A (Duplicate)", "Jl. 1", "SPBU", -7.2801, 112.7900, 112f); // ~11m from p1
        PlaceResult p2 = new PlaceResult("SPBU B", "Jl. 2", "SPBU", -7.2810, 112.7900, 220f); // ~110m from p1
        PlaceResult p3 = new PlaceResult("SPBU C", "Jl. 3", "SPBU", -7.2830, 112.7900, 440f);

        List<PlaceResult> result = RouteManager.deduplicateAndSpread(Arrays.asList(p1, p1Dup, p2, p3), 2);
        assertEquals(2, result.size());
        assertEquals("SPBU A", result.get(0).getName());
        assertEquals("SPBU B", result.get(1).getName());
    }
}
