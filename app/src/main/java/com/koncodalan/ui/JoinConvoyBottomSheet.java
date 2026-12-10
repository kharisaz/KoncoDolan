package com.koncodalan.ui;

import android.content.ClipboardManager;
import android.content.Context;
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
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.R;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Member;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;

/**
 * Sheet khusus GABUNG KONVOI (tampilan dan alur berbeda total dari Buat Konvoi).
 */
public class JoinConvoyBottomSheet extends BottomSheetDialogFragment {

    public interface JoinConvoyListener {
        void onRoomJoined(String roomCode);
    }

    private JoinConvoyListener listener;
    private String prefillCode;
    private double currentLat = Constants.DEFAULT_LAT;
    private double currentLng = Constants.DEFAULT_LNG;

    public void setConfig(double currentLat, double currentLng, @Nullable String prefillCode,
                          JoinConvoyListener listener) {
        this.currentLat = currentLat;
        this.currentLng = currentLng;
        this.prefillCode = RoomCodeUtil.normalize(prefillCode);
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_join_convoy, container, false);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            dismiss();
            return view;
        }

        FirebaseRoomManager roomManager = new FirebaseRoomManager();
        view.findViewById(R.id.btnCloseJoinConvoy).setOnClickListener(v -> dismiss());

        EditText etCode = view.findViewById(R.id.etJoinRoomCode);
        final android.view.ViewGroup codeBoxes = view.findViewById(R.id.layoutJoinCodeBoxes);
        bindCodeBoxes(etCode, codeBoxes);
        MaterialButton btnPaste = view.findViewById(R.id.btnPasteCode);
        MaterialButtonToggleGroup toggleVehicle = view.findViewById(R.id.toggleJoinVehicle);
        MaterialButton btnJoin = view.findViewById(R.id.btnSubmitJoinRoom);

        if (!TextUtils.isEmpty(prefillCode)) {
            etCode.setText(prefillCode);
        }

        btnPaste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(requireContext());
                String extracted = RoomCodeUtil.extractInviteCode(clip != null ? clip.toString() : "");
                if (RoomCodeUtil.isValid(extracted)) {
                    etCode.setText(extracted);
                    return;
                }
            }
            Toast.makeText(getContext(), "Clipboard tidak berisi kode room 6 karakter", Toast.LENGTH_SHORT).show();
        });

        btnJoin.setOnClickListener(v -> {
            String code = RoomCodeUtil.normalize(etCode.getText().toString());
            if (!RoomCodeUtil.isValid(code)) {
                Toast.makeText(getContext(), "Masukkan kode room 6 karakter yang valid", Toast.LENGTH_SHORT).show();
                return;
            }
            btnJoin.setEnabled(false);
            btnJoin.setText("Menghubungkan…");

            String vehicle = toggleVehicle.getCheckedButtonId() == R.id.btnJoinMobil ? "MOBIL" : "MOTOR";
            String name = user.getDisplayName() != null ? user.getDisplayName() : "Rider";
            String photo = user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : "";
            Member member = new Member(user.getUid(), name, photo, vehicle,
                    currentLat, currentLng, 0f, 0f, Constants.STATUS_OK, System.currentTimeMillis());

            roomManager.joinRoom(code, member, new FirebaseRoomManager.RoomCallback() {
                @Override
                public void onSuccess(String roomCode) {
                    if (!isAdded()) return;
                    if (listener != null) listener.onRoomJoined(roomCode);
                    dismissAllowingStateLoss();
                }

                @Override
                public void onError(String message) {
                    if (!isAdded() || getContext() == null) return;
                    btnJoin.setEnabled(true);
                    btnJoin.setText("Gabung Rombongan Sekarang");
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        return view;
    }
    public static void bindCodeBoxes(EditText etCode, ViewGroup codeBoxes) {
        final Runnable renderCodeBoxes = () -> {
            String typed = RoomCodeUtil.normalize(etCode.getText().toString());
            int active = Math.min(typed.length(), 5);
            for (int i = 0; i < codeBoxes.getChildCount(); i++) {
                TextView box = (TextView) codeBoxes.getChildAt(i);
                box.setText(i < typed.length() ? String.valueOf(typed.charAt(i)) : "");
                box.setBackgroundResource(etCode.hasFocus() && i == active
                        ? R.drawable.bg_code_box_active : R.drawable.bg_code_box);
            }
        };
        etCode.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) { renderCodeBoxes.run(); }
        });
        etCode.setOnFocusChangeListener((v, hasFocus) -> renderCodeBoxes.run());
        etCode.setFilters(new android.text.InputFilter[] {
                new android.text.InputFilter.AllCaps(),
                new android.text.InputFilter.LengthFilter(6)
        });
        renderCodeBoxes.run();
    }
}
