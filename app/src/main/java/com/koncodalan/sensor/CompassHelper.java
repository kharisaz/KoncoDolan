package com.koncodalan.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

public class CompassHelper implements SensorEventListener {

    public interface CompassListener {
        void onAzimuthChanged(float azimuthDegrees);
    }

    // Low-pass smoothing & throttle agar panah halus dan tidak boros baterai
    private static final float ALPHA = 0.18f;
    private static final float MIN_DEGREE_DELTA = 3.0f;
    private static final long MIN_EMIT_INTERVAL_MS = 120L;

    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private final Sensor magnetometer;
    private final CompassListener listener;

    private final float[] gravity = new float[3];
    private final float[] geomagnetic = new float[3];
    private boolean hasGravity = false;
    private boolean hasMagnet = false;
    private float lastEmittedAzimuth = -1f;
    private long lastEmitTimeMs = 0L;

    public CompassHelper(Context context, CompassListener listener) {
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        this.magnetometer = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) : null;
        this.listener = listener;
    }

    public void start() {
        if (sensorManager == null) return;
        if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
        }
        if (magnetometer != null) {
            sensorManager.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_UI);
        }
    }

    public void stop() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            if (!hasGravity) {
                System.arraycopy(event.values, 0, gravity, 0, 3);
                hasGravity = true;
            } else {
                for (int i = 0; i < 3; i++) {
                    gravity[i] += ALPHA * (event.values[i] - gravity[i]);
                }
            }
        } else if (event.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
            if (!hasMagnet) {
                System.arraycopy(event.values, 0, geomagnetic, 0, 3);
                hasMagnet = true;
            } else {
                for (int i = 0; i < 3; i++) {
                    geomagnetic[i] += ALPHA * (event.values[i] - geomagnetic[i]);
                }
            }
        }

        if (hasGravity && hasMagnet) {
            long now = System.currentTimeMillis();
            if (now - lastEmitTimeMs < MIN_EMIT_INTERVAL_MS) return;

            float[] R = new float[9];
            float[] I = new float[9];
            if (SensorManager.getRotationMatrix(R, I, gravity, geomagnetic)) {
                float[] orientation = new float[3];
                SensorManager.getOrientation(R, orientation);
                float azimuth = (float) Math.toDegrees(orientation[0]);
                azimuth = (azimuth + 360f) % 360f;

                if (lastEmittedAzimuth < 0f || angularDiff(azimuth, lastEmittedAzimuth) >= MIN_DEGREE_DELTA) {
                    lastEmittedAzimuth = azimuth;
                    lastEmitTimeMs = now;
                    listener.onAzimuthChanged(azimuth);
                }
            }
        }
    }

    private float angularDiff(float a, float b) {
        float diff = Math.abs(a - b) % 360f;
        return diff > 180f ? 360f - diff : diff;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
