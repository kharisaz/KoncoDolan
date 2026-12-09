package com.koncodalan.sensor;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;

public class LightSensorHelper implements SensorEventListener {

    public interface LightModeListener {
        void onDarkModeChanged(boolean isDark);
    }

    // Sesuai spesifikasi: < 20 lux konsisten 3 detik -> Dark Mode, > 50 lux -> Light Mode
    private static final float DARK_THRESHOLD_LUX = 20f;
    private static final float LIGHT_THRESHOLD_LUX = 50f;
    private static final long DARK_HOLD_MS = 3000L;

    private final SensorManager sensorManager;
    private final Sensor lightSensor;
    private final LightModeListener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean currentDark = false;
    private boolean waitingForDark = false;
    private float lastLux = -1f;

    private final Runnable switchToDarkRunnable;

    public LightSensorHelper(Context context, LightModeListener listener) {
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.lightSensor = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) : null;
        this.listener = listener;
        this.switchToDarkRunnable = () -> {
            waitingForDark = false;
            if (!currentDark) {
                currentDark = true;
                this.listener.onDarkModeChanged(true);
            }
        };
    }

    public void start() {
        if (sensorManager != null && lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
    }

    public void stop() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        waitingForDark = false;
        handler.removeCallbacks(switchToDarkRunnable);
    }

    public boolean isDark() {
        return currentDark;
    }

    public float getLastLux() {
        return lastLux;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float lux = event.values[0];
        lastLux = lux;
        if (!currentDark) {
            if (lux < DARK_THRESHOLD_LUX && !waitingForDark) {
                waitingForDark = true;
                handler.postDelayed(switchToDarkRunnable, DARK_HOLD_MS);
            } else if (lux >= DARK_THRESHOLD_LUX && waitingForDark) {
                waitingForDark = false;
                handler.removeCallbacks(switchToDarkRunnable);
            }
        } else if (lux > LIGHT_THRESHOLD_LUX) {
            currentDark = false;
            listener.onDarkModeChanged(false);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
