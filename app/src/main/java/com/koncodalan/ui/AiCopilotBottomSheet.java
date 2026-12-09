package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.koncodalan.R;
import com.koncodalan.model.AiResponse;

/**
 * Layar 13 — AI Co-Pilot Bottom Sheet:
 * Menampilkan riwayat dialog terakhir ("KAMU BILANG" + balasan AI + kartu rekomendasi POI
 * dengan tombol 1-tap "Ajukan Titik Singgah"), chip saran cepat, input teks, dan tombol Mic PTT besar.
 */
public class AiCopilotBottomSheet extends BottomSheetDialogFragment {

    public interface AiPromptListener {
        void onPromptSubmitted(String prompt);
        default void onVoiceMicClicked() {}
        default void onProposeSuggestedTransit(AiResponse ai) {}
    }

    private AiPromptListener listener;
    private String lastPrompt;
    private AiResponse lastResponse;
    private String poiMetaText;
    private boolean isHost;
    private boolean transitAlreadySubmitted;

    public void setListener(AiPromptListener listener) {
        this.listener = listener;
    }

    public void setLastExchange(@Nullable String lastPrompt, @Nullable AiResponse lastResponse,
                                @Nullable String poiMetaText, boolean isHost, boolean transitAlreadySubmitted) {
        this.lastPrompt = lastPrompt;
        this.lastResponse = lastResponse;
        this.poiMetaText = poiMetaText;
        this.isHost = isHost;
        this.transitAlreadySubmitted = transitAlreadySubmitted;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_ai_copilot, container, false);
        EditText etPrompt = view.findViewById(R.id.etAiPrompt);

        view.findViewById(R.id.btnCloseAiSheet).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.btnAiPreset1).setOnClickListener(v -> submit("Bagaimana cuaca di tujuan sekarang?"));
        view.findViewById(R.id.btnAiPreset2).setOnClickListener(v -> submit("Siapa yang paling belakang dan berapa jarak sweeper?"));
        view.findViewById(R.id.btnAiPreset3).setOnClickListener(v -> submit("Cari masjid terdekat"));
        View btnPreset4 = view.findViewById(R.id.btnAiPreset4);
        if (btnPreset4 != null) {
            btnPreset4.setOnClickListener(v -> submit("Cari SPBU terdekat yang sejalur"));
        }

        View btnVoiceMic = view.findViewById(R.id.btnAiVoiceMic);
        if (btnVoiceMic != null) {
            btnVoiceMic.setOnClickListener(v -> {
                dismiss();
                if (listener != null) listener.onVoiceMicClicked();
            });
        }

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

        bindLastExchange(view);
        return view;
    }

    private void bindLastExchange(View view) {
        View cardUser = view.findViewById(R.id.cardAiUserPrompt);
        TextView tvUser = view.findViewById(R.id.tvAiUserPrompt);
        if (lastPrompt != null && !lastPrompt.trim().isEmpty()) {
            cardUser.setVisibility(View.VISIBLE);
            tvUser.setText("\"" + lastPrompt.trim() + "\"");
        } else {
            cardUser.setVisibility(View.GONE);
        }

        View cardReply = view.findViewById(R.id.cardAiReply);
        TextView tvReply = view.findViewById(R.id.tvAiReplyText);
        View cardPoi = view.findViewById(R.id.cardAiSuggestedPoi);
        ImageView ivPoiIcon = view.findViewById(R.id.ivAiSuggestedPoiIcon);
        TextView tvPoiName = view.findViewById(R.id.tvAiSuggestedPoiName);
        TextView tvPoiMeta = view.findViewById(R.id.tvAiSuggestedPoiMeta);
        MaterialButton btnPropose = view.findViewById(R.id.btnAiProposeTransit);

        if (lastResponse != null && lastResponse.getReplyText() != null && !lastResponse.getReplyText().isEmpty()) {
            cardReply.setVisibility(View.VISIBLE);
            tvReply.setText(lastResponse.getReplyText());

            boolean hasTransit = "SUGGEST_TRANSIT".equals(lastResponse.getActionType())
                    && lastResponse.getSuggestedName() != null
                    && !lastResponse.getSuggestedName().isEmpty()
                    && lastResponse.getSuggestedLat() != 0.0;
            if (hasTransit) {
                cardPoi.setVisibility(View.VISIBLE);
                btnPropose.setVisibility(View.VISIBLE);
                tvPoiName.setText(lastResponse.getSuggestedName());
                tvPoiMeta.setText((poiMetaText != null && !poiMetaText.isEmpty())
                        ? poiMetaText : "Rekomendasi sejalur rute");
                ivPoiIcon.setImageResource(iconForCategory(lastResponse.getCategory()));
                if (transitAlreadySubmitted) {
                    btnPropose.setEnabled(false);
                    btnPropose.setAlpha(0.6f);
                    btnPropose.setText(isHost ? "Sudah Ditambahkan ✓" : "Sudah Diajukan ✓");
                } else {
                    btnPropose.setEnabled(true);
                    btnPropose.setAlpha(1f);
                    btnPropose.setText(isHost ? "Tambahkan Titik Singgah" : "Ajukan Titik Singgah");
                    btnPropose.setOnClickListener(v -> {
                        if (listener != null) listener.onProposeSuggestedTransit(lastResponse);
                        dismiss();
                    });
                }
            } else {
                cardPoi.setVisibility(View.GONE);
                btnPropose.setVisibility(View.GONE);
            }
        } else {
            cardReply.setVisibility(View.GONE);
        }
    }

    private static int iconForCategory(@Nullable String category) {
        if ("MASJID".equalsIgnoreCase(category)) return R.drawable.ic_mosque;
        if ("REST_AREA".equalsIgnoreCase(category)) return R.drawable.ic_rest;
        if ("BENGKEL".equalsIgnoreCase(category)) return R.drawable.ic_wrench;
        return R.drawable.ic_gas;
    }

    private void submit(String text) {
        if (listener != null) listener.onPromptSubmitted(text);
        dismiss();
    }
}
