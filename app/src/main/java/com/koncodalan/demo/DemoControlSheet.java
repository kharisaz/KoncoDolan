package com.koncodalan.demo;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.koncodalan.R;

/**
 * Panel Kontrol Khusus Mode Simulasi Offline.
 * Mengusung tata letak visual alami (Material 3), pengelompokan bernapas lega,
 * dan umpan balik interaktif tanpa auto-close mendadak.
 */
public class DemoControlSheet extends BottomSheetDialogFragment {

    public interface DemoActionListener {
        void onToggleAutoDrive();
        void onRestartRoute();
        void onSetBotCount(int count);
        void onTriggerLagging();
        void onTriggerTransitRequest();
        void onTriggerStopped();
        void onTriggerSignalLost();
        void onTriggerBotSos();
        void onTriggerHazard();
        void onSimulateArriveTransit();
        void onTriggerSimulatedCrash();
        void onRecoverBots();
        void onExitDemo();
    }

    private DemoActionListener listener;
    private boolean autoDriveRunning = true;
    private int activeBotCount = 2;
    private boolean hasApprovedTransit = false;
    private MaterialButton btnAutoDrive;
    private MaterialButton btn2Bots, btn3Bots, btn5Bots;
    private MaterialButton btnArriveTransit;
    private android.widget.TextView tvStatusSummary;

    public void setConfig(boolean autoDriveRunning, int activeBotCount,
                          boolean hasApprovedTransit, DemoActionListener listener) {
        this.autoDriveRunning = autoDriveRunning;
        this.activeBotCount = activeBotCount;
        this.hasApprovedTransit = hasApprovedTransit;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_demo, container, false);

        View btnBack = view.findViewById(R.id.btnBackDemo);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> dismiss());
        }

        tvStatusSummary = view.findViewById(R.id.tvDemoStatusSummary);
        btnAutoDrive = view.findViewById(R.id.btnDemoToggleAutoDrive);
        updateAutoDriveVisual();
        if (btnAutoDrive != null) {
            btnAutoDrive.setOnClickListener(v -> {
                autoDriveRunning = !autoDriveRunning;
                updateAutoDriveVisual();
                if (listener != null) listener.onToggleAutoDrive();
            });
        }

        wireButton(view, R.id.btnDemoRestartRoute, () -> {
            autoDriveRunning = true;
            updateAutoDriveVisual();
            if (listener != null) listener.onRestartRoute();
            showNotice("Skenario: Rute diulang dari awal");
        }, false);

        btn2Bots = view.findViewById(R.id.btnDemo2Bots);
        btn3Bots = view.findViewById(R.id.btnDemo3Bots);
        btn5Bots = view.findViewById(R.id.btnDemo5Bots);
        updateBotCountVisual();

        wireButton(view, R.id.btnDemo2Bots, () -> {
            activeBotCount = 2;
            updateBotCountVisual();
            if (listener != null) listener.onSetBotCount(2);
            showNotice("Rombongan disetel ke 2 Rider");
        }, false);

        wireButton(view, R.id.btnDemo3Bots, () -> {
            activeBotCount = 3;
            updateBotCountVisual();
            if (listener != null) listener.onSetBotCount(3);
            showNotice("Rombongan disetel ke 3 Rider");
        }, false);

        wireButton(view, R.id.btnDemo5Bots, () -> {
            activeBotCount = 5;
            updateBotCountVisual();
            if (listener != null) listener.onSetBotCount(5);
            showNotice("Rombongan disetel ke 5 Rider");
        }, false);

        wireButton(view, R.id.btnScenarioLagging, () -> {
            if (listener != null) listener.onTriggerLagging();
            showNotice("Budi tertinggal — lihat banner aksi di cockpit");
        }, true);

        wireButton(view, R.id.btnScenarioTransit, () -> {
            if (listener != null) listener.onTriggerTransitRequest();
            showNotice("Budi minta singgah SPBU — ketuk tombol Singgah untuk setujui");
        }, true);

        wireButton(view, R.id.btnScenarioStopped, () -> {
            if (listener != null) listener.onTriggerStopped();
            showNotice("Budi berhenti di pinggir jalan");
        }, true);

        wireButton(view, R.id.btnScenarioSignalLost, () -> {
            if (listener != null) listener.onTriggerSignalLost();
            showNotice("Sinyal Budi terputus (Last Known Location)");
        }, true);

        wireButton(view, R.id.btnScenarioHazard, () -> {
            if (listener != null) listener.onTriggerHazard();
            showNotice("Penanda hambatan jalan dipasang di depan rute");
        }, true);

        btnArriveTransit = view.findViewById(R.id.btnScenarioArriveTransit);
        if (btnArriveTransit != null) {
            btnArriveTransit.setAlpha(hasApprovedTransit ? 1.0f : 0.55f);
            if (!hasApprovedTransit) {
                btnArriveTransit.setText("Tiba di Singgah*");
            }
        }
        wireButton(view, R.id.btnScenarioArriveTransit, () -> {
            if (listener != null) listener.onSimulateArriveTransit();
        }, hasApprovedTransit);

        wireButton(view, R.id.btnScenarioBotSos, () -> {
            if (listener != null) listener.onTriggerBotSos();
            showNotice("Budi memicu sinyal darurat SOS!");
        }, true);

        wireButton(view, R.id.btnScenarioCrash, () -> {
            if (listener != null) listener.onTriggerSimulatedCrash();
            showNotice("Simulasi benturan terdeteksi");
        }, true);

        wireButton(view, R.id.btnDemoRecover, () -> {
            autoDriveRunning = true;
            updateAutoDriveVisual();
            if (listener != null) listener.onRecoverBots();
            showNotice("Rombongan dipulihkan rapi & Auto-Drive aktif");
        }, true);

        wireButton(view, R.id.btnDemoExit, () -> {
            if (listener != null) listener.onExitDemo();
        }, true);

        return view;
    }

    private void wireButton(View root, int resId, Runnable action, boolean dismissOnAction) {
        View btn = root.findViewById(resId);
        if (btn != null) {
            btn.setOnClickListener(v -> {
                v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).withEndAction(() ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(80).start()).start();
                action.run();
                if (dismissOnAction) dismiss();
            });
        }
    }

    private void updateAutoDriveVisual() {
        if (btnAutoDrive == null || !isAdded()) return;
        btnAutoDrive.setText(autoDriveRunning ? "Auto-Drive: Aktif" : "Auto-Drive: Dijeda");
        int colorRes = autoDriveRunning ? R.color.status_ok : R.color.text_secondary;
        btnAutoDrive.setBackgroundTintList(ContextCompat.getColorStateList(requireContext(), colorRes));
        if (tvStatusSummary != null) {
            tvStatusSummary.setText(autoDriveRunning
                    ? "Peranmu: Host (Auto-Drive) • Target skenario: Budi"
                    : "Peranmu: Host (GPS Asli) • Target skenario: Budi");
        }
    }

    private void updateBotCountVisual() {
        if (!isAdded()) return;
        styleBotChip(btn2Bots, activeBotCount == 2);
        styleBotChip(btn3Bots, activeBotCount == 3);
        styleBotChip(btn5Bots, activeBotCount == 5);
    }

    private void styleBotChip(@Nullable MaterialButton btn, boolean selected) {
        if (btn == null || !isAdded()) return;
        btn.setBackgroundTintList(ContextCompat.getColorStateList(requireContext(),
                selected ? R.color.primary_container : R.color.surface_card));
        btn.setStrokeColor(ContextCompat.getColorStateList(requireContext(),
                selected ? R.color.primary : R.color.stroke_subtle));
        btn.setTextColor(ContextCompat.getColor(requireContext(),
                selected ? R.color.on_primary_container : R.color.text_primary));
    }

    private void showNotice(String text) {
        if (getContext() != null) {
            Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
        }
    }
}
