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
}
