package com.koncodalan.sensor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class CrashDetectorTest {

    @Test
    public void stationaryPhoneDrop_isIgnoredBySpeedGate() {
        AtomicInteger crashes = new AtomicInteger();
        CrashDetector detector = new CrashDetector((g, rot) -> crashes.incrementAndGet());

        // Kecepatan 0 km/j (HP jatuh di meja)
        detector.updateCurrentSpeedAt(0f, 10_000L);
        detector.evaluateAccelerometer(40f, 0f, 0f, 10_200L, true); // > 4G
        detector.evaluateGyroscope(5f, 5f, 5f, 10_400L);

        assertEquals("Phone drop while stationary must not trigger crash", 0, crashes.get());
    }

    @Test
    public void highSpeedImpactPlusGyro_triggersCrashOnceWithinCooldown() {
        AtomicInteger crashes = new AtomicInteger();
        CrashDetector detector = new CrashDetector((g, rot) -> crashes.incrementAndGet());

        // Melaju 45 km/j lalu terjadi benturan 4G + rotasi tajam
        detector.updateCurrentSpeedAt(45f, 20_000L);
        detector.evaluateAccelerometer(35f, 15f, 0f, 21_000L, true);
        detector.evaluateGyroscope(3.0f, 2.0f, 1.0f, 21_300L);
        assertEquals(1, crashes.get());

        // Benturan susulan dalam cooldown 15 detik tidak spam
        detector.evaluateAccelerometer(40f, 0f, 0f, 25_000L, true);
        detector.evaluateGyroscope(4.0f, 0f, 0f, 25_200L);
        assertEquals(1, crashes.get());

        // Setelah melewati cooldown & masih ada konteks kecepatan -> boleh trigger lagi
        detector.updateCurrentSpeedAt(30f, 40_000L);
        detector.evaluateAccelerometer(40f, 0f, 0f, 41_000L, true);
        detector.evaluateGyroscope(4.0f, 0f, 0f, 41_200L);
        assertEquals(2, crashes.get());
    }

    @Test
    public void noGyroFallback_triggersOnlyOnHigherThresholdWithSpeed() {
        AtomicInteger crashes = new AtomicInteger();
        CrashDetector detector = new CrashDetector((g, rot) -> crashes.incrementAndGet());

        detector.updateCurrentSpeedAt(35f, 10_000L);
        // 3.2G (< 3.6G no-gyro threshold) -> tidak trigger
        detector.evaluateAccelerometer(31.4f, 0f, 0f, 10_500L, false);
        assertEquals(0, crashes.get());

        // 4.0G (> 3.6G no-gyro threshold) -> trigger
        detector.evaluateAccelerometer(40.0f, 0f, 0f, 11_000L, false);
        assertEquals(1, crashes.get());
    }

    @Test
    public void falseAlarmCalibration_raisesThresholdUpToCap() {
        CrashDetector detector = new CrashDetector((g, rot) -> {});
        detector.applyFalseAlarmCalibration(2);
        assertEquals(3.4f, detector.getGForceThreshold(), 0.01f);

        detector.applyFalseAlarmCalibration(10);
        assertTrue(detector.getGForceThreshold() <= 3.81f);
    }
}
