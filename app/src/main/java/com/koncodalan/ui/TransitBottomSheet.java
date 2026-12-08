package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;
import com.koncodalan.model.TransitPoint;

public class TransitBottomSheet extends BottomSheetDialogFragment {

    public interface TransitActionListener {
        void onCategoryRequested(String category);
        void onHostDecision(TransitPoint point, boolean approved);
    }

    private TransitActionListener listener;
    private boolean isHost = false;
    private TransitPoint pendingPoint;

    public void setConfig(boolean isHost, TransitPoint pendingPoint, TransitActionListener listener) {
        this.isHost = isHost;
        this.pendingPoint = pendingPoint;
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_transit, container, false);

        View btnBack = view.findViewById(R.id.btnBackTransit);
        if (btnBack != null) btnBack.setOnClickListener(v -> dismiss());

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