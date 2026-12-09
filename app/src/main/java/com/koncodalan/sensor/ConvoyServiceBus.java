package com.koncodalan.sensor;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

/**
 * Jembatan status reaktif antara ConvoyForegroundService dan MainActivity.
 * Memastikan hitung mundur SOS, status darurat, serta telemetri jarak/kecepatan tetap tersinkronisasi
 * walaupun layar mati atau Activity di-recreate.
 */
public final class ConvoyServiceBus {

    public static class SosState {
        public final boolean countdownActive;
        public final boolean sosSent;
        public final boolean sosDelivered;
        public final int remainingSeconds;
        public final String source; // CRASH atau MANUAL

        public SosState(boolean countdownActive, boolean sosSent, int remainingSeconds, String source) {
            this(countdownActive, sosSent, false, remainingSeconds, source);
        }

        public SosState(boolean countdownActive, boolean sosSent, boolean sosDelivered,
                        int remainingSeconds, String source) {
            this.countdownActive = countdownActive;
            this.sosSent = sosSent;
            this.sosDelivered = sosDelivered;
            this.remainingSeconds = remainingSeconds;
            this.source = source;
        }
    }

    public static class TripTelemetry {
        public final double traveledDistanceKm;
        public final float maxSpeedKmh;
        public final float avgSpeedKmh;
        public final boolean stationaryPowerSave;

        public TripTelemetry(double traveledDistanceKm, float maxSpeedKmh,
                             float avgSpeedKmh, boolean stationaryPowerSave) {
            this.traveledDistanceKm = traveledDistanceKm;
            this.maxSpeedKmh = maxSpeedKmh;
            this.avgSpeedKmh = avgSpeedKmh;
            this.stationaryPowerSave = stationaryPowerSave;
        }
    }

    public static class ActiveSession {
        public final String roomCode;
        public final boolean isHost;
        public final boolean isSimulation;

        public ActiveSession(String roomCode, boolean isHost, boolean isSimulation) {
            this.roomCode = roomCode;
            this.isHost = isHost;
            this.isSimulation = isSimulation;
        }
    }

    private static volatile ActiveSession activeSession = null;

    private static final MutableLiveData<SosState> sosState =
            new MutableLiveData<>(new SosState(false, false, 0, ""));
    private static final MutableLiveData<TripTelemetry> telemetry =
            new MutableLiveData<>(new TripTelemetry(0.0, 0f, 0f, false));

    private ConvoyServiceBus() {}

    public static LiveData<SosState> getSosState() {
        return sosState;
    }

    public static LiveData<TripTelemetry> getTelemetry() {
        return telemetry;
    }

    public static SosState getCurrentSosState() {
        SosState val = sosState.getValue();
        return val != null ? val : new SosState(false, false, 0, "");
    }

    public static TripTelemetry getCurrentTelemetry() {
        TripTelemetry val = telemetry.getValue();
        return val != null ? val : new TripTelemetry(0.0, 0f, 0f, false);
    }

    public static void postSosState(SosState state) {
        sosState.postValue(state);
    }

    public static void postTelemetry(TripTelemetry data) {
        telemetry.postValue(data);
    }

    public static void setActiveSession(ActiveSession session) {
        activeSession = session;
    }

    public static ActiveSession getActiveSession() {
        return activeSession;
    }

    public static void reset() {
        activeSession = null;
        sosState.postValue(new SosState(false, false, 0, ""));
        telemetry.postValue(new TripTelemetry(0.0, 0f, 0f, false));
    }
}
