package com.koncodalan.map;

import com.koncodalan.model.RouteStep;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;

/**
 * Pelacak navigasi turn-by-turn progresif berbasis GPS:
 * - Menghitung jarak real-time ke manuver berikutnya
 * - Memicu panduan suara TTS di 200 m dan 50 m sebelum belokan (tanpa spam)
 * - Maju otomatis ke langkah berikutnya saat melewati titik manuver (<= 35 m)
 * - Mendeteksi kedatangan di tujuan akhir
 */
public class TurnByTurnTracker {

    public static final float STEP_ADVANCE_RADIUS_METERS = 35f;
    public static final float APPROACH_VOICE_RADIUS_METERS = 210f;
    public static final float IMMINENT_VOICE_RADIUS_METERS = 60f;

    public interface Listener {
        void onBannerUpdated(String bannerText);
        default void onTurnDetailUpdated(String distanceText, String instructionText, String afterStepText) {}
        void onVoicePrompt(String spokenPrompt);
        void onDestinationArrived();
    }

    private final List<RouteStep> steps = new ArrayList<>();
    private int currentIndex = 0;
    private boolean announcedApproach = false;
    private boolean announcedImminent = false;
    private boolean arrived = false;
    private float closestSeenMeters = Float.MAX_VALUE;

    public void setSteps(List<RouteStep> newSteps) {
        steps.clear();
        currentIndex = 0;
        announcedApproach = false;
        announcedImminent = false;
        arrived = false;
        closestSeenMeters = Float.MAX_VALUE;

        if (newSteps != null) {
            steps.addAll(newSteps);
        }
        // Lewati langkah "depart" awal jika ada manuver nyata berikutnya
        if (steps.size() > 1 && "depart".equalsIgnoreCase(steps.get(0).getManeuverType())) {
            currentIndex = 1;
        }
    }

    public void reset() {
        setSteps(null);
    }

    public boolean hasActiveSteps() {
        return !arrived && currentIndex < steps.size();
    }

    public int getCurrentStepIndex() {
        return currentIndex;
    }

    public RouteStep getCurrentStep() {
        return currentIndex < steps.size() ? steps.get(currentIndex) : null;
    }

    public void onLocationUpdate(double lat, double lng, Listener listener) {
        if (listener == null || arrived || steps.isEmpty() || currentIndex >= steps.size()) {
            return;
        }

        RouteStep step = steps.get(currentIndex);
        float distMeters = RoomCodeUtil.distanceMeters(lat, lng, step.getManeuverLat(), step.getManeuverLng());
        boolean isLastStep = (currentIndex == steps.size() - 1)
                || "arrive".equalsIgnoreCase(step.getManeuverType());

        // Jika pengendara sudah sangat dekat dengan langkah berikutnya, langsung lompat agar sinkron
        if (!isLastStep && currentIndex + 1 < steps.size()) {
            RouteStep next = steps.get(currentIndex + 1);
            float distNext = RoomCodeUtil.distanceMeters(lat, lng, next.getManeuverLat(), next.getManeuverLng());
            if (distNext < distMeters && distNext <= APPROACH_VOICE_RADIUS_METERS && closestSeenMeters <= 90f) {
                advanceStep();
                step = steps.get(currentIndex);
                distMeters = distNext;
                isLastStep = (currentIndex == steps.size() - 1)
                        || "arrive".equalsIgnoreCase(step.getManeuverType());
            }
        }

        if (distMeters < closestSeenMeters) {
            closestSeenMeters = distMeters;
        }

        if (distMeters <= STEP_ADVANCE_RADIUS_METERS) {
            if (isLastStep) {
                arrived = true;
                listener.onBannerUpdated("Tiba di tujuan");
                listener.onTurnDetailUpdated("0 m", "Tiba di tujuan", "");
                listener.onVoicePrompt("Kamu telah tiba di tujuan.");
                listener.onDestinationArrived();
                return;
            }
            advanceStep();
            RouteStep upcoming = steps.get(currentIndex);
            float upcomingDist = RoomCodeUtil.distanceMeters(
                    lat, lng, upcoming.getManeuverLat(), upcoming.getManeuverLng());
            listener.onBannerUpdated(formatBanner(upcoming, upcomingDist));
            listener.onTurnDetailUpdated(RoomCodeUtil.formatDistance(upcomingDist),
                    upcoming.getInstruction(), formatAfterStep(currentIndex + 1));
            return;
        }

        listener.onBannerUpdated(formatBanner(step, distMeters));
        listener.onTurnDetailUpdated(RoomCodeUtil.formatDistance(distMeters),
                step.getInstruction(), formatAfterStep(currentIndex + 1));

        if (!announcedImminent && distMeters <= IMMINENT_VOICE_RADIUS_METERS) {
            announcedImminent = true;
            announcedApproach = true;
            listener.onVoicePrompt("Sebentar lagi, " + step.getInstruction() + ".");
        } else if (!announcedApproach && distMeters <= APPROACH_VOICE_RADIUS_METERS) {
            announcedApproach = true;
            String spokenDist = RoomCodeUtil.formatDistance(Math.round(distMeters / 10f) * 10f);
            listener.onVoicePrompt("Dalam " + spokenDist + ", " + step.getInstruction() + ".");
        }
    }

    private void advanceStep() {
        currentIndex++;
        announcedApproach = false;
        announcedImminent = false;
        closestSeenMeters = Float.MAX_VALUE;
    }

    private String formatAfterStep(int nextIdx) {
        if (nextIdx >= steps.size()) return "";
        RouteStep next = steps.get(nextIdx);
        if ("arrive".equalsIgnoreCase(next.getManeuverType())) {
            return "Lalu tiba di tujuan";
        }
        String dist = next.getDistanceMeters() > 30
                ? (" " + RoomCodeUtil.formatDistance((float) next.getDistanceMeters()))
                : "";
        return "Lalu " + next.getInstruction().toLowerCase(java.util.Locale.ROOT) + dist;
    }

    public static String formatBanner(RouteStep step, float distMeters) {
        if (step == null) return "";
        String distStr = distMeters > 15f
                ? (" • " + RoomCodeUtil.formatDistance(distMeters))
                : "";
        return step.getInstruction() + distStr;
    }
}
