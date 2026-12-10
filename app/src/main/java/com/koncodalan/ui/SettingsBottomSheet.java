package com.koncodalan.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.PreferencesManager;
import com.koncodalan.map.OsmMapHelper;
import java.util.Locale;

/**
 * Halaman Pengaturan Aplikasi terpisah dari Profil Akun.
 * Memuat Kontak Darurat, Batas Jarak Terpisah, Tema Peta, Mode Berkendara, Privasi, dan Lab Simulasi.
 */
public class SettingsBottomSheet extends BottomSheetDialogFragment {

    public interface SettingsListener {
        void onSeparationThresholdChanged(float meters);
        void onMapThemeModeChanged(int themeMode);
        void onLaunchSimulationLab();
        default void onCrashCalibrationReset() {}
    }

    private SettingsListener listener;

    public void setListener(SettingsListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_settings, container, false);
        PreferencesManager prefs = new PreferencesManager(requireContext());

        view.findViewById(R.id.btnCloseSettings).setOnClickListener(v -> dismiss());

        // 1. Kontak Darurat SOS
        TextView tvEmergency = view.findViewById(R.id.tvSettingsEmergencyValue);
        refreshEmergencyLabel(prefs, tvEmergency);
        view.findViewById(R.id.cardEmergencyContact).setOnClickListener(v ->
                showEditEmergencyDialog(prefs, tvEmergency));

        // 1b. Kalibrasi Sensor Benturan (dapat direset ke sensitivitas bawaan)
        TextView tvCrashCalib = view.findViewById(R.id.tvCrashCalibrationStatus);
        View btnResetCrash = view.findViewById(R.id.btnResetCrashCalibration);
        refreshCrashCalibrationUi(prefs, tvCrashCalib, btnResetCrash);
        btnResetCrash.setOnClickListener(v -> {
            prefs.resetFalseAlarmCalibration();
            refreshCrashCalibrationUi(prefs, tvCrashCalib, btnResetCrash);
            if (listener != null) listener.onCrashCalibrationReset();
            Toast.makeText(getContext(), "Sensitivitas sensor benturan dikembalikan ke bawaan (3.0G)",
                    Toast.LENGTH_SHORT).show();
        });

        // 2. Batas Jarak Terpisah
        MaterialButtonToggleGroup toggleSep = view.findViewById(R.id.toggleSeparationDistance);
        float sep = prefs.getSeparationThresholdMeters();
        if (sep <= 600f) toggleSep.check(R.id.btnSep500);
        else if (sep >= 1500f) toggleSep.check(R.id.btnSep2000);
        else toggleSep.check(R.id.btnSep1000);

        toggleSep.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            float val = checkedId == R.id.btnSep500 ? 500f
                    : (checkedId == R.id.btnSep2000 ? 2000f : 1000f);
            prefs.setSeparationThresholdMeters(val);
            if (listener != null) listener.onSeparationThresholdChanged(val);
        });

        // 3. Tema Peta
        MaterialButtonToggleGroup toggleTheme = view.findViewById(R.id.toggleMapTheme);
        int mode = prefs.getMapThemeMode();
        if (mode == PreferencesManager.THEME_LIGHT) toggleTheme.check(R.id.btnThemeDay);
        else if (mode == PreferencesManager.THEME_DARK) toggleTheme.check(R.id.btnThemeNight);
        else toggleTheme.check(R.id.btnThemeAuto);

        toggleTheme.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            int next = checkedId == R.id.btnThemeDay ? PreferencesManager.THEME_LIGHT
                    : (checkedId == R.id.btnThemeNight ? PreferencesManager.THEME_DARK
                    : PreferencesManager.THEME_AUTO);
            prefs.setMapThemeMode(next);
            if (listener != null) listener.onMapThemeModeChanged(next);
        });

        // 4. Mode Fokus Berkendara Otomatis & Pre-cache Peta Offline
        MaterialSwitch switchDrive = view.findViewById(R.id.switchAutoDrivingMode);
        switchDrive.setChecked(prefs.isAutoDrivingModeEnabled());
        switchDrive.setOnCheckedChangeListener((btn, checked) -> prefs.setAutoDrivingModeEnabled(checked));

        MaterialSwitch switchOfflineCache = view.findViewById(R.id.switchAutoOfflineMapCache);
        switchOfflineCache.setChecked(prefs.isAutoOfflineMapCacheEnabled());
        switchOfflineCache.setOnCheckedChangeListener((btn, checked) -> prefs.setAutoOfflineMapCacheEnabled(checked));

        // 5. Privasi: Hapus Cache Lokasi & Cache Peta Offline
        view.findViewById(R.id.btnClearLocationCache).setOnClickListener(v -> {
            prefs.clearCachedLocation();
            Toast.makeText(getContext(), "Cache lokasi terakhir telah dihapus", Toast.LENGTH_SHORT).show();
        });

        com.google.android.material.button.MaterialButton btnClearMap = view.findViewById(R.id.btnClearOfflineMapCache);
        final android.content.Context appCtx = requireContext().getApplicationContext();
        final String clearLabel = getString(R.string.settings_clear_map_cache);
        btnClearMap.setText(clearLabel);
        AppDatabase.databaseWriteExecutor.execute(() -> {
            double cacheMb = OsmMapHelper.getOfflineTileCacheSizeMb(appCtx);
            android.app.Activity act = getActivity();
            if (act != null && !act.isFinishing()) {
                act.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    btnClearMap.setText(String.format(Locale.getDefault(), "%s (%.1f MB)", clearLabel, cacheMb));
                });
            }
        });
        btnClearMap.setOnClickListener(v -> {
            btnClearMap.setEnabled(false);
            AppDatabase.databaseWriteExecutor.execute(() -> {
                long freedBytes = OsmMapHelper.clearOfflineTileCache(appCtx);
                double freedMb = freedBytes / (1024.0 * 1024.0);
                android.app.Activity act = getActivity();
                if (act != null && !act.isFinishing()) {
                    act.runOnUiThread(() -> {
                        if (!isAdded()) return;
                        btnClearMap.setEnabled(true);
                        btnClearMap.setText(String.format(Locale.getDefault(), "%s (0.0 MB)", clearLabel));
                        Toast.makeText(getContext(),
                                String.format(Locale.getDefault(), "Cache peta dibersihkan (%.1f MB)", freedMb),
                                Toast.LENGTH_SHORT).show();
                    });
                }
            });
        });

        // 6. Lab Simulasi Offline (terpisah di bagian bawah Pengaturan)
        view.findViewById(R.id.btnLaunchSimulationLab).setOnClickListener(v -> {
            if (listener != null) listener.onLaunchSimulationLab();
            dismiss();
        });

        return view;
    }

    private void refreshCrashCalibrationUi(PreferencesManager prefs, TextView tv, View btnReset) {
        int count = prefs.getFalseAlarmCount();
        float bump = Math.min(0.8f, Math.max(0, count) * 0.2f);
        float threshold = 3.0f + bump;
        if (count <= 0) {
            tv.setText(String.format(java.util.Locale.getDefault(),
                    "Ambang bawaan (%.1fG) — optimal", threshold));
            btnReset.setVisibility(View.GONE);
        } else {
            tv.setText(String.format(java.util.Locale.getDefault(),
                    "Disesuaikan ke %.1fG (%d laporan alarm palsu)", threshold, count));
            btnReset.setVisibility(View.VISIBLE);
        }
    }

    private void refreshEmergencyLabel(PreferencesManager prefs, TextView tv) {
        String phone = prefs.getEmergencyContactPhone();
        String name = prefs.getEmergencyContactName();
        if (phone.isEmpty()) {
            tv.setText("Belum diatur — ketuk untuk menambahkan");
        } else {
            tv.setText((name.isEmpty() ? "Kontak Darurat" : name) + " • " + phone);
        }
    }

    private void showEditEmergencyDialog(PreferencesManager prefs, TextView tvValue) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 8);

        EditText etName = new EditText(requireContext());
        etName.setHint("Nama kontak (mis. Keluarga / Pasangan)");
        etName.setText(prefs.getEmergencyContactName());
        box.addView(etName);

        EditText etPhone = new EditText(requireContext());
        etPhone.setHint("Nomor HP (mis. 0812xxxx)");
        etPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        etPhone.setText(prefs.getEmergencyContactPhone());
        box.addView(etPhone);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Kontak Darurat SOS")
                .setMessage("Nomor ini menerima tautan lokasi Google Maps saat tombol darurat SOS aktif.")
                .setView(box)
                .setPositiveButton("Simpan", (d, w) -> {
                    String phone = etPhone.getText().toString().trim();
                    prefs.setEmergencyContact(etName.getText().toString(), phone);
                    refreshEmergencyLabel(prefs, tvValue);
                    Toast.makeText(getContext(),
                            phone.isEmpty() ? "Kontak darurat dihapus" : "Kontak darurat disimpan",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }
}
