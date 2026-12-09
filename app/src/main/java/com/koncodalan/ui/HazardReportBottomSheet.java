package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;

public class HazardReportBottomSheet extends BottomSheetDialogFragment {

    public interface HazardSelectListener {
        void onHazardSelected(String hazardType);
        default void onQuickMessageSelected(String message) {}
    }

    private HazardSelectListener listener;

    public void setListener(HazardSelectListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_hazard, container, false);
        view.findViewById(R.id.btnCloseHazard).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.cardHazardMacet).setOnClickListener(v -> pick("MACET"));
        view.findViewById(R.id.cardHazardLubang).setOnClickListener(v -> pick("LUBANG"));
        view.findViewById(R.id.cardHazardHujan).setOnClickListener(v -> pick("HUJAN"));
        view.findViewById(R.id.cardHazardBahaya).setOnClickListener(v -> pick("BAHAYA"));

        wireQuick(view, R.id.cardHazQuickWait, "Tunggu aku sebentar, posisi agak tertinggal.");
        wireQuick(view, R.id.cardHazQuickFuel, "BBM saya menipis, mohon cari SPBU terdekat.");
        wireQuick(view, R.id.cardHazQuickRest, "Usul istirahat atau ibadah sebentar di depan.");
        wireQuick(view, R.id.cardHazQuickPullOver, "Saya menepi sebentar karena ada kendala motor.");
        wireQuick(view, R.id.cardHazQuickRaincoat, "Berhenti sebentar untuk pakai jas hujan.");
        wireQuick(view, R.id.cardHazQuickGo, "Kondisi aman, siap lanjut jalan!");
        return view;
    }

    private void wireQuick(View root, int id, String msg) {
        View v = root.findViewById(id);
        if (v != null) {
            v.setOnClickListener(x -> {
                if (listener != null) listener.onQuickMessageSelected(msg);
                dismiss();
            });
        }
    }

    private void pick(String type) {
        if (listener != null) listener.onHazardSelected(type);
        dismiss();
    }
}
