package com.koncodalan.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.koncodalan.model.RouteStep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class TurnByTurnTrackerTest {

    @Test
    public void tracker_skipsDepart_speaksAt200mAnd50m_advancesStepAndDetectsArrival() {
        TurnByTurnTracker tracker = new TurnByTurnTracker();
        RouteStep depart = new RouteStep("depart", "straight", "Jl. Awal",
                "Lurus terus ke Jl. Awal", 300, -7.2500, 112.7500);
        RouteStep turnRight = new RouteStep("turn", "right", "Jl. Darmo",
                "Belok kanan ke Jl. Darmo", 500, -7.2600, 112.7500);
        RouteStep arrive = new RouteStep("arrive", "", "",
                "Tiba di tujuan", 0, -7.2700, 112.7500);

        tracker.setSteps(Arrays.asList(depart, turnRight, arrive));
        assertEquals("Should skip initial depart step", 1, tracker.getCurrentStepIndex());

        List<String> banners = new ArrayList<>();
        List<String> voicePrompts = new ArrayList<>();
        AtomicBoolean arrived = new AtomicBoolean(false);
        TurnByTurnTracker.Listener listener = new TurnByTurnTracker.Listener() {
            @Override public void onBannerUpdated(String bannerText) { banners.add(bannerText); }
            @Override public void onVoicePrompt(String spokenPrompt) { voicePrompts.add(spokenPrompt); }
            @Override public void onDestinationArrived() { arrived.set(true); }
        };

        // ~180 m sebelum belokan (-7.2584 vs -7.2600) -> bicara 1x approach prompt
        tracker.onLocationUpdate(-7.2584, 112.7500, listener);
        tracker.onLocationUpdate(-7.2586, 112.7500, listener); // tidak spam
        assertEquals(1, voicePrompts.size());
        assertTrue(voicePrompts.get(0).contains("Belok kanan ke Jl. Darmo"));

        // ~45 m sebelum belokan -> bicara 1x imminent prompt
        tracker.onLocationUpdate(-7.2596, 112.7500, listener);
        assertEquals(2, voicePrompts.size());
        assertTrue(voicePrompts.get(1).startsWith("Sebentar lagi"));

        // Tepat di titik belok (<= 35 m) -> maju ke langkah arrive
        tracker.onLocationUpdate(-7.2600, 112.7500, listener);
        assertEquals(2, tracker.getCurrentStepIndex());
        assertFalse(arrived.get());

        // Tiba di titik tujuan akhir
        tracker.onLocationUpdate(-7.2700, 112.7500, listener);
        assertTrue(arrived.get());
        assertFalse(tracker.hasActiveSteps());
        assertTrue(banners.get(banners.size() - 1).contains("Tiba"));
    }

    @Test
    public void tracker_multiLegTransitArrive_advancesWithoutEndingNavigation() {
        TurnByTurnTracker tracker = new TurnByTurnTracker();
        RouteStep depart = new RouteStep("depart", "straight", "Jl. Awal",
                "Lurus terus", 300, -7.2500, 112.7500);
        // Leg 1 berakhir di titik singgah SPBU (maneuverType == "arrive", tetapi BUKAN step terakhir)
        RouteStep transitArrive = new RouteStep("arrive", "", "",
                "Tiba di tujuan", 0, -7.2600, 112.7500);
        RouteStep nextTurn = new RouteStep("turn", "left", "Jl. Bromo",
                "Belok kiri ke Jl. Bromo", 800, -7.2700, 112.7500);
        RouteStep finalArrive = new RouteStep("arrive", "", "",
                "Tiba di tujuan", 0, -7.2800, 112.7500);

        tracker.setSteps(Arrays.asList(depart, transitArrive, nextTurn, finalArrive));
        AtomicBoolean arrived = new AtomicBoolean(false);
        TurnByTurnTracker.Listener listener = new TurnByTurnTracker.Listener() {
            @Override public void onBannerUpdated(String bannerText) {}
            @Override public void onVoicePrompt(String spokenPrompt) {}
            @Override public void onDestinationArrived() { arrived.set(true); }
        };

        // Sampai di titik singgah (index 1) -> TIDAK boleh memicu onDestinationArrived, harus lanjut ke index 2
        tracker.onLocationUpdate(-7.2600, 112.7500, listener);
        assertFalse("Intermediate transit arrive must not end navigation", arrived.get());
        assertTrue(tracker.hasActiveSteps());
        assertEquals(2, tracker.getCurrentStepIndex());

        // Lewati belokan berikutnya -> maju ke finalArrive (index 3)
        tracker.onLocationUpdate(-7.2700, 112.7500, listener);
        assertFalse(arrived.get());
        assertEquals(3, tracker.getCurrentStepIndex());

        // Sampai di tujuan akhir sebenarnya -> baru memicu onDestinationArrived
        tracker.onLocationUpdate(-7.2800, 112.7500, listener);
        assertTrue(arrived.get());
        assertFalse(tracker.hasActiveSteps());
    }

    @Test
    public void tracker_handlesEmptyNullAndResetSafely() {
        TurnByTurnTracker tracker = new TurnByTurnTracker();
        assertFalse(tracker.hasActiveSteps());
        tracker.setSteps(null);
        assertFalse(tracker.hasActiveSteps());
        assertEquals("", TurnByTurnTracker.formatBanner(null, 100f));

        RouteStep s = new RouteStep("turn", "left", "Jl. Tunjungan",
                "Belok kiri ke Jl. Tunjungan", 120, -7.2600, 112.7400);
        assertEquals("Belok kiri ke Jl. Tunjungan", TurnByTurnTracker.formatBanner(s, 10f));
        assertTrue(TurnByTurnTracker.formatBanner(s, 120f).contains("120 m"));

        tracker.setSteps(Arrays.asList(s));
        assertTrue(tracker.hasActiveSteps());
        tracker.reset();
        assertFalse(tracker.hasActiveSteps());
    }

    @Test
    public void tracker_skipsMissedManeuverWhenCloseToNextAndProvidesAfterStepPreview() {
        TurnByTurnTracker tracker = new TurnByTurnTracker();
        RouteStep turn1 = new RouteStep("turn", "right", "Jl. Pertama",
                "Belok kanan ke Jl. Pertama", 150, -7.2600, 112.7500);
        RouteStep turn2 = new RouteStep("turn", "left", "Jl. Kedua",
                "Belok kiri ke Jl. Kedua", 200, -7.2615, 112.7500);
        RouteStep arrive = new RouteStep("arrive", "", "",
                "Tiba di tujuan", 0, -7.2650, 112.7500);

        tracker.setSteps(Arrays.asList(turn1, turn2, arrive));
        List<String> afterPreviews = new ArrayList<>();
        TurnByTurnTracker.Listener listener = new TurnByTurnTracker.Listener() {
            @Override public void onBannerUpdated(String bannerText) {}
            @Override
            public void onTurnDetailUpdated(String distanceText, String instructionText, String afterStepText) {
                afterPreviews.add(afterStepText);
            }
            @Override public void onVoicePrompt(String spokenPrompt) {}
            @Override public void onDestinationArrived() {}
        };

        // Mendekati turn1 (~55m -> closestSeen <= 90m)
        tracker.onLocationUpdate(-7.2595, 112.7500, listener);
        assertEquals(0, tracker.getCurrentStepIndex());
        assertTrue(afterPreviews.get(0).contains("belok kiri ke jl. kedua"));

        // GPS lompat melewati turn1 dan sudah lebih dekat ke turn2 (~55m dari turn2)
        tracker.onLocationUpdate(-7.2610, 112.7500, listener);
        assertEquals("Should jump forward to turn2 when closer to next maneuver", 1, tracker.getCurrentStepIndex());
        assertTrue(afterPreviews.get(afterPreviews.size() - 1).contains("tiba di tujuan"));
    }
}
