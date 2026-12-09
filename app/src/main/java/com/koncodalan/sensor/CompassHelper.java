package com.koncodalan.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

public class CompassHelper implements SensorEventListener {

    public interface CompassListener {
        void onAzimuthChanged(float azimuthDegrees);
    }

    // Low-pass smoothing & throttle agar panah halus dan tidak boros baterai
    private static final float ALPHA = 0.18f;
    private static final float MIN_DEGREE_DELTA = 3.0f;
    private static final long MIN_EMIT_INTERVAL_MS = 120L;

    private final WindowManager windowManager;
    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private final Sensor magnetometer;
    private final CompassListener listener;

    private final float[] gravity = new float[3];
    private final float[] geomagnetic = new float[3];
    private final float[] rotationMatrix = new float[9];
    private final float[] remappedMatrix = new float[9];
    private final float[] inclinationMatrix = new float[9];
    private final float[] orientation = new float[3];
    private boolean hasGravity = false;
    private boolean hasMagnet = false;
    private float lastEmittedAzimuth = -1f;
    private long lastEmitTimeMs = 0L;

    public CompassHelper(Context context, CompassListener listener) {
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        this.magnetometer = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) : null;
        this.listener = listener;
    }

    public void start() {
        // Jangan daftarkan accelerometer jika magnetometer tidak tersedia (hemat baterai)
        if (sensorManager == null || accelerometer == null || magnetometer == null) return;
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
        sensorManager.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_UI);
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

            if (SensorManager.getRotationMatrix(rotationMatrix, inclinationMatrix, gravity, geomagnetic)) {
                float[] activeMatrix = remapForDisplayRotation(rotationMatrix);
                SensorManager.getOrientation(activeMatrix, orientation);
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

    private float[] remapForDisplayRotation(float[] inR) {
        int rotation = Surface.ROTATION_0;
        if (windowManager != null) {
            @SuppressWarnings("deprecation")
            Display display = windowManager.getDefaultDisplay();
            if (display != null) {
                rotation = display.getRotation();
            }
        }
        switch (rotation) {
            case Surface.ROTATION_90:
                SensorManager.remapCoordinateSystem(inR, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, remappedMatrix);
                return remappedMatrix;
            case Surface.ROTATION_180:
                SensorManager.remapCoordinateSystem(inR, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, remappedMatrix);
                return remappedMatrix;
            case Surface.ROTATION_270:
                SensorManager.remapCoordinateSystem(inR, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, remappedMatrix);
                return remappedMatrix;
            default:
                return inR;
        }
    }

    private float angularDiff(float a, float b) {
        float diff = Math.abs(a - b) % 360f;
        return diff > 180f ? 360f - diff : diff;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
