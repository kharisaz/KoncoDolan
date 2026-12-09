package com.koncodalan.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;
import com.koncodalan.model.TransitPoint;

public class TransitBottomSheet extends BottomSheetDialogFragment {

    public interface TransitActionListener {
        void onCategoryRequested(String category);
        void onCustomPlaceRequested(String query);
        void onHostDecision(TransitPoint point, boolean approved);
        void onClearTransitsRequested();
    }

    private TransitActionListener listener;
    private boolean isHost = false;
    private TransitPoint pendingPoint;
    private String activeTransitsSummary;

    public void setConfig(boolean isHost, TransitPoint pendingPoint, String activeTransitsSummary,
                          TransitActionListener listener) {
        this.isHost = isHost;
        this.pendingPoint = pendingPoint;
        this.activeTransitsSummary = activeTransitsSummary;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_transit, container, false);

        View btnBack = view.findViewById(R.id.btnBackTransit);
        if (btnBack != null) btnBack.setOnClickListener(v -> dismiss());

        // Tampilkan titik singgah aktif jika sudah ada
        View layoutActive = view.findViewById(R.id.layoutActiveTransits);
        TextView tvActiveInfo = view.findViewById(R.id.tvActiveTransitsInfo);
        View btnClear = view.findViewById(R.id.btnClearTransitsSheet);
        if (!TextUtils.isEmpty(activeTransitsSummary)) {
            layoutActive.setVisibility(View.VISIBLE);
            tvActiveInfo.setText("Singgah aktif: " + activeTransitsSummary);
            if (isHost) {
                btnClear.setVisibility(View.VISIBLE);
                btnClear.setOnClickListener(v -> {
                    if (listener != null) listener.onClearTransitsRequested();
                    dismiss();
                });
            }
        }

        // Panel Persetujuan Khusus Host jika ada Request Pending
        View layoutApproval = view.findViewById(R.id.layoutPendingApproval);
        TextView tvPendingInfo = view.findViewById(R.id.tvPendingInfo);
        if (isHost && pendingPoint != null) {
            layoutApproval.setVisibility(View.VISIBLE);
            tvPendingInfo.setText(pendingPoint.getRequestedByName() + " mengusulkan singgah di "
                    + pendingPoint.getName() + " (" + pendingPoint.getCategory() + ")");

            view.findViewById(R.id.btnApproveTransit).setOnClickListener(v -> {
                if (listener != null) listener.onHostDecision(pendingPoint, true);
                dismiss();
            });
            view.findViewById(R.id.btnRejectTransit).setOnClickListener(v -> {
                if (listener != null) listener.onHostDecision(pendingPoint, false);
                dismiss();
            });
        }

        // Cari manual nama tempat singgah
        EditText etCustom = view.findViewById(R.id.etCustomTransitQuery);
        view.findViewById(R.id.btnSearchCustomTransit).setOnClickListener(v -> {
            String q = etCustom.getText().toString().trim();
            if (q.isEmpty()) {
                Toast.makeText(getContext(), "Ketik nama tempat singgah dulu", Toast.LENGTH_SHORT).show();
                return;
            }
            if (listener != null) listener.onCustomPlaceRequested(q);
            dismiss();
        });

        view.findViewById(R.id.btnReqSpbu).setOnClickListener(v -> selectCategory("SPBU"));
        view.findViewById(R.id.btnReqMasjid).setOnClickListener(v -> selectCategory("MASJID"));
        view.findViewById(R.id.btnReqRestArea).setOnClickListener(v -> selectCategory("REST_AREA"));
        view.findViewById(R.id.btnReqBengkel).setOnClickListener(v -> selectCategory("BENGKEL"));

        return view;
    }

    private void selectCategory(String category) {
        if (listener != null) listener.onCategoryRequested(category);
        dismiss();
    }
}
