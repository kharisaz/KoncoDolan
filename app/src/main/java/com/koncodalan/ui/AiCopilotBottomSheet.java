package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;

public class AiCopilotBottomSheet extends BottomSheetDialogFragment {

    public interface AiPromptListener {
        void onPromptSubmitted(String prompt);
    }

    private AiPromptListener listener;

    public void setListener(AiPromptListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_ai_copilot, container, false);
        EditText etPrompt = view.findViewById(R.id.etAiPrompt);

        view.findViewById(R.id.btnCloseAiSheet).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.btnAiPreset1).setOnClickListener(v -> submit("Cari masjid terdekat"));
        view.findViewById(R.id.btnAiPreset2).setOnClickListener(v -> submit("Siapa yang paling belakang sekarang?"));
        view.findViewById(R.id.btnAiPreset3).setOnClickListener(v -> submit("Tips berkendara aman saat hujan deras"));

        Runnable sendInput = () -> {
            String text = etPrompt.getText().toString().trim();
            if (!text.isEmpty()) submit(text);
        };
        view.findViewById(R.id.btnSendAiPrompt).setOnClickListener(v -> sendInput.run());
        etPrompt.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                sendInput.run();
                return true;
            }
            return false;
        });

        return view;
    }

    private void submit(String text) {
        if (listener != null) listener.onPromptSubmitted(text);
        dismiss();
    }
}
