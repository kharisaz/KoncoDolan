package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;

public class QuickMessageBottomSheet extends BottomSheetDialogFragment {

    public interface QuickMessageListener {
        void onQuickMessageSelected(String message);
    }

    private QuickMessageListener listener;

    public void setListener(QuickMessageListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_quick_message, container, false);
        view.findViewById(R.id.btnCloseQuickMsg).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.cardQuickWait).setOnClickListener(v ->
                send("Tunggu sebentar, saya agak tertinggal di belakang!"));
        view.findViewById(R.id.cardQuickFuel).setOnClickListener(v ->
                send("Bensin mulai tipis, mohon cari SPBU terdekat."));
        view.findViewById(R.id.cardQuickRest).setOnClickListener(v ->
                send("Usul istirahat sebentar di titik singgah terdekat."));
        view.findViewById(R.id.cardQuickGo).setOnClickListener(v ->
                send("Posisi aman, rombongan siap lanjut jalan!"));
        view.findViewById(R.id.cardQuickPullOver).setOnClickListener(v ->
                send("Saya menepi dulu, ada kendala kendaraan."));
        view.findViewById(R.id.cardQuickRaincoat).setOnClickListener(v ->
                send("Berhenti sebentar, mau pakai jas hujan."));
        return view;
    }

    private void send(String msg) {
        if (listener != null) listener.onQuickMessageSelected(msg);
        dismiss();
    }
}
