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
        return view;
    }

    private void pick(String type) {
        if (listener != null) listener.onHazardSelected(type);
        dismiss();
    }
}
