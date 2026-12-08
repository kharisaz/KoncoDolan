package com.koncodalan.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

public class CrashDetector implements SensorEventListener {

    public interface CrashListener {
        void onCrashDetected(float gForce, float rotationSpeed);
    }

    // Deteksi 2 tahap: benturan keras (> 2.8G) diikuti rotasi/oleng (> 2.5 rad/s) dalam 1,5 detik
    private static final float G_FORCE_THRESHOLD = 2.8f;
    private static final float G_FORCE_NO_GYRO_THRESHOLD = 3.5f;
    private static final float GYRO_CONFIRM_THRESHOLD = 2.5f;
    private static final long IMPACT_WINDOW_MS = 1500L;
    private static final long COOLDOWN_MS = 10000L;

    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private final Sensor gyroscope;
    private final CrashListener listener;

    private long impactDetectedTime = 0L;
    private float peakGForce = 0f;
    private long lastTriggerTime = 0L;

    public CrashDetector(Context context, CrashListener listener) {
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        this.gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        this.listener = listener;
    }

    public void start() {
        if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
        }
        if (gyroscope != null) {
            sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    public void stop() {
        sensorManager.unregisterListener(this);
        impactDetectedTime = 0L;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        long now = System.currentTimeMillis();

        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float x = event.values[0] / SensorManager.GRAVITY_EARTH;
            float y = event.values[1] / SensorManager.GRAVITY_EARTH;
            float z = event.values[2] / SensorManager.GRAVITY_EARTH;
            float gForce = (float) Math.sqrt(x * x + y * y + z * z);

            if (gForce > G_FORCE_THRESHOLD) {
                impactDetectedTime = now;
                peakGForce = gForce;
                // Fallback jika perangkat tidak memiliki sensor gyroscope
                if (gyroscope == null && gForce > G_FORCE_NO_GYRO_THRESHOLD
                        && (now - lastTriggerTime > COOLDOWN_MS)) {
                    triggerCrash(now, peakGForce, 0f);
                }
            }
        } else if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            float rx = event.values[0];
            float ry = event.values[1];
            float rz = event.values[2];
            float gyroMag = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);

            boolean withinImpactWindow = impactDetectedTime > 0 && (now - impactDetectedTime) <= IMPACT_WINDOW_MS;
            if (withinImpactWindow && gyroMag > GYRO_CONFIRM_THRESHOLD
                    && (now - lastTriggerTime > COOLDOWN_MS)) {
                triggerCrash(now, peakGForce, gyroMag);
            }
        }
    }

    private void triggerCrash(long now, float gForce, float gyroMag) {
        lastTriggerTime = now;
        impactDetectedTime = 0L;
        listener.onCrashDetected(gForce, gyroMag);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
