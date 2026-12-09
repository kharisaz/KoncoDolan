package com.koncodalan.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import com.koncodalan.util.Constants;

/**
 * Detektor benturan multi-sinyal:
 * Menggabungkan Accelerometer (G-Force), Gyroscope (rotasi tajam), dan konteks kecepatan GPS terbaru
 * untuk menekan false positive (HP jatuh di meja, jalan berlubang saat diam).
 */
public class CrashDetector implements SensorEventListener {

    public interface CrashListener {
        void onCrashDetected(float gForce, float rotationSpeed);
    }

    public static final float DEFAULT_G_FORCE_THRESHOLD = 3.0f;
    public static final float DEFAULT_G_FORCE_NO_GYRO_THRESHOLD = 3.6f;
    public static final float GYRO_CONFIRM_THRESHOLD = 2.5f;
    public static final long IMPACT_WINDOW_MS = 1500L;
    public static final long COOLDOWN_MS = 15_000L;
    public static final long RECENT_SPEED_WINDOW_MS = 15_000L;

    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private final Sensor gyroscope;
    private final CrashListener listener;

    private float gForceThreshold = DEFAULT_G_FORCE_THRESHOLD;
    private float gForceNoGyroThreshold = DEFAULT_G_FORCE_NO_GYRO_THRESHOLD;
    private float minPriorSpeedKmh = Constants.CRASH_MIN_PRIOR_SPEED_KMH;
    private boolean speedGateEnabled = true;

    private long impactDetectedTime = 0L;
    private float peakGForce = 0f;
    private long rotationDetectedTime = 0L;
    private float peakGyroMag = 0f;
    private long lastTriggerTime = 0L;

    private long lastVehicularSpeedTimeMs = 0L;

    public CrashDetector(Context context, CrashListener listener) {
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager != null
                ? sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        this.gyroscope = sensorManager != null
                ? sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
        this.listener = listener;
    }

    /**
     * Konstruktor murni untuk unit test tanpa Android Context.
     */
    CrashDetector(CrashListener listener) {
        this.sensorManager = null;
        this.accelerometer = null;
        this.gyroscope = null;
        this.listener = listener;
    }

    public void setSpeedGateEnabled(boolean enabled) {
        this.speedGateEnabled = enabled;
    }

    public void setMinPriorSpeedKmh(float speedKmh) {
        this.minPriorSpeedKmh = Math.max(0f, speedKmh);
    }

    public void applyFalseAlarmCalibration(int falseAlarmCount) {
        // Naikkan ambang secara halus (maks +0.8G) jika user sering melaporkan false alarm;
        // falseAlarmCount = 0 mereset kembali ke ambang bawaan.
        float bump = Math.min(0.8f, Math.max(0, falseAlarmCount) * 0.2f);
        this.gForceThreshold = DEFAULT_G_FORCE_THRESHOLD + bump;
        this.gForceNoGyroThreshold = DEFAULT_G_FORCE_NO_GYRO_THRESHOLD + bump;
    }

    public float getGForceThreshold() {
        return gForceThreshold;
    }

    public void updateCurrentSpeed(float speedKmh) {
        updateCurrentSpeedAt(speedKmh, System.currentTimeMillis());
    }

    public void updateCurrentSpeedAt(float speedKmh, long nowMs) {
        if (speedKmh >= minPriorSpeedKmh) {
            lastVehicularSpeedTimeMs = nowMs;
        }
    }

    public boolean hasRecentVehicularSpeed(long nowMs) {
        if (!speedGateEnabled) return true;
        if (lastVehicularSpeedTimeMs <= 0L) return false;
        long elapsed = nowMs - lastVehicularSpeedTimeMs;
        return elapsed >= 0L && elapsed <= RECENT_SPEED_WINDOW_MS;
    }

    public void start() {
        if (sensorManager == null) return;
        if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
        }
        if (gyroscope != null) {
            sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    public void stop() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        impactDetectedTime = 0L;
        rotationDetectedTime = 0L;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        long now = System.currentTimeMillis();
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            evaluateAccelerometer(event.values[0], event.values[1], event.values[2], now, gyroscope != null);
        } else if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            evaluateGyroscope(event.values[0], event.values[1], event.values[2], now);
        }
    }

    public void evaluateAccelerometer(float ax, float ay, float az, long now, boolean hasGyro) {
        float x = ax / SensorManager.GRAVITY_EARTH;
        float y = ay / SensorManager.GRAVITY_EARTH;
        float z = az / SensorManager.GRAVITY_EARTH;
        float gForce = (float) Math.sqrt(x * x + y * y + z * z);

        if (gForce > gForceThreshold && hasRecentVehicularSpeed(now)) {
            impactDetectedTime = now;
            peakGForce = gForce;
            boolean cooldownElapsed = lastTriggerTime == 0L || (now - lastTriggerTime > COOLDOWN_MS);
            boolean withinRotationWindow = rotationDetectedTime > 0L
                    && (now - rotationDetectedTime) <= IMPACT_WINDOW_MS;
            if (!hasGyro && gForce > gForceNoGyroThreshold && cooldownElapsed) {
                triggerCrash(now, peakGForce, 0f);
            } else if (hasGyro && withinRotationWindow && cooldownElapsed) {
                // Kasus motor miring/tergelincir (gyro) tepat sebelum menghantam aspal (accel)
                triggerCrash(now, peakGForce, peakGyroMag);
            }
        }
    }

    public void evaluateGyroscope(float rx, float ry, float rz, long now) {
        float gyroMag = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (gyroMag <= GYRO_CONFIRM_THRESHOLD || !hasRecentVehicularSpeed(now)) {
            return;
        }
        rotationDetectedTime = now;
        peakGyroMag = gyroMag;
        boolean withinImpactWindow = impactDetectedTime > 0L
                && (now - impactDetectedTime) <= IMPACT_WINDOW_MS;
        boolean cooldownElapsed = lastTriggerTime == 0L || (now - lastTriggerTime > COOLDOWN_MS);
        if (withinImpactWindow && cooldownElapsed) {
            triggerCrash(now, peakGForce, gyroMag);
        }
    }

    private void triggerCrash(long now, float gForce, float gyroMag) {
        lastTriggerTime = now;
        impactDetectedTime = 0L;
        rotationDetectedTime = 0L;
        if (listener != null) {
            listener.onCrashDetected(gForce, gyroMag);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
