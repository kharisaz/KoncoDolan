package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.koncodalan.R;

public class ConvoyMenuBottomSheet extends BottomSheetDialogFragment {

    public interface ConvoyMenuListener {
        void onToggleFocusMode();
        void onOpenRoster();
        void onShareRoom();
        void onResumeMainDestination();
        void onEndOrLeave();
    }

    private String roomCode;
    private int riderCount;
    private boolean isHost;
    private boolean isSimulation;
    private boolean isFocusMode;
    private boolean hasApprovedTransits;
    private ConvoyMenuListener listener;

    public void setConfig(String roomCode, int riderCount, boolean isHost, boolean isSimulation,
                          boolean isFocusMode, boolean hasApprovedTransits, ConvoyMenuListener listener) {
        this.roomCode = roomCode;
        this.riderCount = riderCount;
        this.isHost = isHost;
        this.isSimulation = isSimulation;
        this.isFocusMode = isFocusMode;
        this.hasApprovedTransits = hasApprovedTransits;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_convoy_menu, container, false);
        view.findViewById(R.id.btnCloseConvoyMenu).setOnClickListener(v -> dismiss());

        TextView tvSub = view.findViewById(R.id.tvConvoyMenuSubtitle);
        tvSub.setText("Room " + (roomCode != null ? roomCode : "-") + " • " + Math.max(1, riderCount) + " rider");

        MaterialButton btnFocus = view.findViewById(R.id.btnMenuFocusMode);
        btnFocus.setText(isFocusMode ? "Tampilkan Semua Tombol" : "Mode Fokus Berkendara (Peta Lega)");
        btnFocus.setOnClickListener(v -> run(() -> listener.onToggleFocusMode()));

        MaterialButton btnRoster = view.findViewById(R.id.btnMenuRoster);
        btnRoster.setText("Daftar Rombongan (" + Math.max(1, riderCount) + " rider)");
        btnRoster.setOnClickListener(v -> run(() -> listener.onOpenRoster()));

        MaterialButton btnShare = view.findViewById(R.id.btnMenuShareRoom);
        btnShare.setVisibility(isSimulation ? View.GONE : View.VISIBLE);
        btnShare.setOnClickListener(v -> run(() -> listener.onShareRoom()));

        MaterialButton btnResume = view.findViewById(R.id.btnMenuResumeDest);
        btnResume.setVisibility(isHost && hasApprovedTransits ? View.VISIBLE : View.GONE);
        btnResume.setOnClickListener(v -> run(() -> listener.onResumeMainDestination()));

        MaterialButton btnEnd = view.findViewById(R.id.btnMenuEndOrLeave);
        btnEnd.setText(isSimulation ? "Keluar Lab Simulasi"
                : (isHost ? "Akhiri Konvoi untuk Semua" : "Keluar dari Room"));
        btnEnd.setOnClickListener(v -> run(() -> listener.onEndOrLeave()));

        return view;
    }

    private void run(Runnable action) {
        if (listener != null) action.run();
        dismiss();
    }
}
