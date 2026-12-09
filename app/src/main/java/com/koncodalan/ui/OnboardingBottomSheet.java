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

/**
 * Onboarding 3 langkah saat aplikasi pertama kali dibuka:
 * Menjelaskan konsep konvoi, koordinasi hands-free, dan alasan izin lokasi/sensor.
 */
public class OnboardingBottomSheet extends BottomSheetDialogFragment {

    public interface OnboardingFinishedListener {
        void onOnboardingFinished();
    }

    private OnboardingFinishedListener listener;
    private int currentStep = 0;

    private final int[] titleRes = {
            R.string.onboarding_title_1,
            R.string.onboarding_title_2,
            R.string.onboarding_title_3
    };
    private final int[] descRes = {
            R.string.onboarding_desc_1,
            R.string.onboarding_desc_2,
            R.string.onboarding_desc_3
    };

    public void setListener(OnboardingFinishedListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_onboarding, container, false);
        setCancelable(false);

        TextView tvStep = view.findViewById(R.id.tvOnboardingStep);
        TextView tvTitle = view.findViewById(R.id.tvOnboardingTitle);
        TextView tvDesc = view.findViewById(R.id.tvOnboardingDesc);
        MaterialButton btnNext = view.findViewById(R.id.btnOnboardingNext);
        MaterialButton btnSkip = view.findViewById(R.id.btnOnboardingSkip);

        Runnable render = () -> {
            tvStep.setText((currentStep + 1) + " / " + titleRes.length);
            tvTitle.setText(titleRes[currentStep]);
            tvDesc.setText(descRes[currentStep]);
            btnNext.setText(currentStep == titleRes.length - 1
                    ? R.string.btn_onboarding_start : R.string.action_continue);
        };
        render.run();

        btnNext.setOnClickListener(v -> {
            if (currentStep < titleRes.length - 1) {
                currentStep++;
                render.run();
            } else {
                finishOnboarding();
            }
        });

        btnSkip.setOnClickListener(v -> finishOnboarding());
        return view;
    }

    private void finishOnboarding() {
        if (listener != null) listener.onOnboardingFinished();
        dismissAllowingStateLoss();
    }
}
