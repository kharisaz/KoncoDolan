package com.koncodalan.demo;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.koncodalan.R;

/**
 * Panel Kontrol Khusus Mode Simulasi Offline.
 * Hanya muncul ketika pengguna masuk ke Mode Simulasi — terpisah total dari konvoi nyata.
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

    public void setConfig(boolean autoDriveRunning, DemoActionListener listener) {
        this.autoDriveRunning = autoDriveRunning;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_demo, container, false);

        view.findViewById(R.id.btnBackDemo).setOnClickListener(v -> dismiss());

        MaterialButton btnAutoDrive = view.findViewById(R.id.btnDemoToggleAutoDrive);
        btnAutoDrive.setText(autoDriveRunning ? "Auto-Drive: Jalan" : "Auto-Drive: Jeda");
        btnAutoDrive.setBackgroundTintList(ContextCompat.getColorStateList(
                requireContext(), autoDriveRunning ? R.color.status_ok : R.color.text_secondary));
        btnAutoDrive.setOnClickListener(v -> runAction(() -> listener.onToggleAutoDrive()));

        view.findViewById(R.id.btnDemoRestartRoute).setOnClickListener(v -> runAction(() -> listener.onRestartRoute()));
        view.findViewById(R.id.btnDemo2Bots).setOnClickListener(v -> runAction(() -> listener.onSetBotCount(2)));
        view.findViewById(R.id.btnDemo3Bots).setOnClickListener(v -> runAction(() -> listener.onSetBotCount(3)));
        view.findViewById(R.id.btnDemo5Bots).setOnClickListener(v -> runAction(() -> listener.onSetBotCount(5)));

        view.findViewById(R.id.btnScenarioLagging).setOnClickListener(v -> runAction(() -> listener.onTriggerLagging()));
        view.findViewById(R.id.btnScenarioTransit).setOnClickListener(v -> runAction(() -> listener.onTriggerTransitRequest()));
        view.findViewById(R.id.btnScenarioStopped).setOnClickListener(v -> runAction(() -> listener.onTriggerStopped()));
        view.findViewById(R.id.btnScenarioSignalLost).setOnClickListener(v -> runAction(() -> listener.onTriggerSignalLost()));
        view.findViewById(R.id.btnScenarioHazard).setOnClickListener(v -> runAction(() -> listener.onTriggerHazard()));
        view.findViewById(R.id.btnScenarioArriveTransit).setOnClickListener(v -> runAction(() -> listener.onSimulateArriveTransit()));
        view.findViewById(R.id.btnScenarioBotSos).setOnClickListener(v -> runAction(() -> listener.onTriggerBotSos()));
        view.findViewById(R.id.btnScenarioCrash).setOnClickListener(v -> runAction(() -> listener.onTriggerSimulatedCrash()));

        view.findViewById(R.id.btnDemoRecover).setOnClickListener(v -> runAction(() -> listener.onRecoverBots()));
        view.findViewById(R.id.btnDemoExit).setOnClickListener(v -> runAction(() -> listener.onExitDemo()));

        return view;
    }

    private void runAction(Runnable action) {
        if (listener != null) action.run();
        dismiss();
    }
}
