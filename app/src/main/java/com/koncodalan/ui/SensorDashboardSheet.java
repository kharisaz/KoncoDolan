package com.koncodalan.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.sensor.ConvoyServiceBus;
import java.util.Locale;

/**
 * Dashboard visual 4 sensor perangkat (GPS, Kompas, Cahaya, Deteksi Benturan) dengan refresh live.
 */
public class SensorDashboardSheet extends BottomSheetDialogFragment {

    public interface SensorDataProvider {
        double getLat();
        double getLng();
        float getSpeedKmh();
        float getAzimuthDeg();
        float getLastLux();
        boolean isGpsWeak();
        boolean isConvoyActive();
    }

    private SensorDataProvider provider;
    private PreferencesManager prefsManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView tvSpeed, tvCoords, tvGpsStatus, tvAzimuth, tvCardinal,
            tvLux, tvLightCond, tvThemeBadge, tvCrashState, tvTripDist;

    public void setProvider(SensorDataProvider provider) {
        this.provider = provider;
    }

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAdded()) return;
            bindSensorValues();
            handler.postDelayed(this, 800L);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_sensors, container, false);
        prefsManager = new PreferencesManager(requireContext());
        view.findViewById(R.id.btnCloseSensors).setOnClickListener(v -> dismiss());

        tvSpeed = view.findViewById(R.id.tvSensorSpeed);
        tvCoords = view.findViewById(R.id.tvSensorCoords);
        tvGpsStatus = view.findViewById(R.id.tvSensorGpsStatus);
        tvAzimuth = view.findViewById(R.id.tvSensorAzimuth);
        tvCardinal = view.findViewById(R.id.tvSensorCardinal);
        tvLux = view.findViewById(R.id.tvSensorLux);
        tvLightCond = view.findViewById(R.id.tvSensorLightCondition);
        tvThemeBadge = view.findViewById(R.id.tvSensorThemeBadge);
        tvCrashState = view.findViewById(R.id.tvSensorCrashState);
        tvTripDist = view.findViewById(R.id.tvSensorTripDistance);

        bindSensorValues();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        handler.post(refreshRunnable);
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
    }

    private void bindSensorValues() {
        if (provider == null || getContext() == null) return;

        tvSpeed.setText(Math.round(provider.getSpeedKmh()) + " km/j");
        tvCoords.setText(String.format(Locale.US, "%.5f, %.5f", provider.getLat(), provider.getLng()));

        boolean gpsWeak = provider.isGpsWeak();
        tvGpsStatus.setText(gpsWeak ? "Sinyal Lemah" : "Sinyal Akurat");
        ViewCompat.setBackgroundTintList(tvGpsStatus, ContextCompat.getColorStateList(requireContext(),
                gpsWeak ? R.color.status_warning_container : R.color.status_ok_container));
        tvGpsStatus.setTextColor(ContextCompat.getColor(requireContext(),
                gpsWeak ? R.color.status_warning : R.color.status_ok));

        int deg = ((Math.round(provider.getAzimuthDeg()) % 360) + 360) % 360;
        tvAzimuth.setText(deg + "°");
        tvCardinal.setText("Arah " + toCardinalIndonesian(deg));

        float lux = provider.getLastLux();
        if (lux < 0f) {
            tvLux.setText("—");
            tvLightCond.setText("Menunggu pembacaan");
        } else {
            tvLux.setText(Math.round(lux) + " lux");
            String cond = lux < 20f ? "Gelap / Malam" : (lux < 100f ? "Redup / Teduh" : "Terang / Siang");
            tvLightCond.setText(cond);
        }

        int themeMode = prefsManager != null ? prefsManager.getMapThemeMode() : PreferencesManager.THEME_AUTO;
        tvThemeBadge.setText(themeMode == PreferencesManager.THEME_AUTO ? "Tema Auto"
                : (themeMode == PreferencesManager.THEME_DARK ? "Kunci Malam" : "Kunci Siang"));

        boolean active = provider.isConvoyActive();
        tvCrashState.setText(active ? "Siaga Aktif" : "Standby");
        tvCrashState.setTextColor(ContextCompat.getColor(requireContext(),
                active ? R.color.status_ok : R.color.text_secondary));

        ConvoyServiceBus.TripTelemetry tel = ConvoyServiceBus.getCurrentTelemetry();
        tvTripDist.setText(String.format(Locale.getDefault(), "Tempuh %.2f km", tel.traveledDistanceKm));
    }

    private String toCardinalIndonesian(int deg) {
        int normalized = ((deg % 360) + 360) % 360;
        if (normalized >= 338 || normalized < 23) return "Utara";
        if (normalized < 68) return "Timur Laut";
        if (normalized < 113) return "Timur";
        if (normalized < 158) return "Tenggara";
        if (normalized < 203) return "Selatan";
        if (normalized < 248) return "Barat Daya";
        if (normalized < 293) return "Barat";
        return "Barat Laut";
    }
}
