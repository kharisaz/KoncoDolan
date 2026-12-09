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
    public void falseAlarmCalibration_raisesThresholdUpToCapAndCanReset() {
        CrashDetector detector = new CrashDetector((g, rot) -> {});
        detector.applyFalseAlarmCalibration(2);
        assertEquals(3.4f, detector.getGForceThreshold(), 0.01f);

        detector.applyFalseAlarmCalibration(10);
        assertTrue(detector.getGForceThreshold() <= 3.81f);

        detector.applyFalseAlarmCalibration(0);
        assertEquals(CrashDetector.DEFAULT_G_FORCE_THRESHOLD, detector.getGForceThreshold(), 0.01f);
    }

    @Test
    public void deceleratingVehicularSpeed_keepsSpeedGateFreshUntilImpact() {
        AtomicInteger crashes = new AtomicInteger();
        CrashDetector detector = new CrashDetector((g, rot) -> crashes.incrementAndGet());

        // Melaju 45 km/j lalu melambat ke 25 km/j dan 20 km/j sebelum benturan di t=22s
        detector.updateCurrentSpeedAt(45f, 10_000L);
        detector.updateCurrentSpeedAt(25f, 16_000L);
        detector.updateCurrentSpeedAt(20f, 20_000L);
        detector.updateCurrentSpeedAt(0f, 22_000L); // berhenti mendadak saat benturan

        detector.evaluateAccelerometer(35f, 15f, 0f, 22_200L, true);
        detector.evaluateGyroscope(3.0f, 1.5f, 0.5f, 22_500L);

        assertEquals("Decelerating rider still within speed window must trigger crash", 1, crashes.get());
    }

    @Test
    public void gyroBeforeImpact_triggersCrashForMotorcycleSlide() {
        AtomicInteger crashes = new AtomicInteger();
        CrashDetector detector = new CrashDetector((g, rot) -> crashes.incrementAndGet());

        detector.updateCurrentSpeedAt(38f, 10_000L);
        // Motor miring/tergelincir (gyro) 300ms sebelum menghantam aspal (accel)
        detector.evaluateGyroscope(3.2f, 1.2f, 0.4f, 11_000L);
        detector.evaluateAccelerometer(36f, 10f, 0f, 11_300L, true);

        assertEquals("Rotation followed by high-G impact must trigger crash", 1, crashes.get());
    }
}
