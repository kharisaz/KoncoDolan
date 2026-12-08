package com.koncodalan.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.R;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Member;
import com.koncodalan.model.RoomMeta;

public class LobbyBottomSheet extends BottomSheetDialogFragment {

    public interface RoomJoinedListener {
        void onRoomEntered(String roomCode, boolean isHost);
    }

    private RoomJoinedListener listener;
    private FirebaseRoomManager roomManager;
    private String prefillCode;
    private double currentLat = -7.282356;
    private double currentLng = 112.794925;
    private double destLat = -7.291347;
    private double destLng = 112.739821;
    private String destName = "Taman Bungkul Surabaya";

    public void setListener(RoomJoinedListener listener) {
        this.listener = listener;
    }

    public void setPrefillCode(String code) {
        this.prefillCode = code;
    }

    public void setCurrentLocation(double lat, double lng) {
        this.currentLat = lat;
        this.currentLng = lng;
    }

    public void setDestination(String name, double lat, double lng) {
        this.destName = name;
        this.destLat = lat;
        this.destLng = lng;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_lobby, container, false);
        roomManager = new FirebaseRoomManager();

        RadioGroup rgVehicle = view.findViewById(R.id.rgVehicleType);
        EditText etRoomCode = view.findViewById(R.id.etRoomCode);
        if (!TextUtils.isEmpty(prefillCode)) {
            etRoomCode.setText(prefillCode);
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            dismiss();
            return view;
        }

        view.findViewById(R.id.btnCreateRoom).setOnClickListener(v -> {
            String vehicle = (rgVehicle.getCheckedRadioButtonId() == R.id.rbMobil) ? "MOBIL" : "MOTOR";
            String code = roomManager.generateRoomCode();
            RoomMeta meta = new RoomMeta(code, user.getUid(), destName, destLat, destLng, "WAITING", System.currentTimeMillis());
            Member host = buildMember(user, vehicle);

            roomManager.createRoom(meta, host, new FirebaseRoomManager.RoomCallback() {
                @Override
                public void onSuccess(String roomCode) {
                    if (listener != null) listener.onRoomEntered(roomCode, true);
                    dismiss();
                }

                @Override
                public void onError(String message) {
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        view.findViewById(R.id.btnJoinRoom).setOnClickListener(v -> {
            String code = etRoomCode.getText().toString().trim().toUpperCase();
            if (TextUtils.isEmpty(code)) {
                Toast.makeText(getContext(), "Masukkan kode room dulu", Toast.LENGTH_SHORT).show();
                return;
            }
            String vehicle = (rgVehicle.getCheckedRadioButtonId() == R.id.rbMobil) ? "MOBIL" : "MOTOR";
            Member member = buildMember(user, vehicle);

            roomManager.joinRoom(code, member, new FirebaseRoomManager.RoomCallback() {
                @Override
                public void onSuccess(String roomCode) {
                    if (listener != null) listener.onRoomEntered(roomCode, false);
                    dismiss();
                }

                @Override
                public void onError(String message) {
                    Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
                }
            });
        });

        return view;
    }

    private Member buildMember(FirebaseUser user, String vehicleType) {
        String name = user.getDisplayName() != null ? user.getDisplayName() : "Rider";
        String photo = user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : "";
        return new Member(user.getUid(), name, photo, vehicleType,
                currentLat, currentLng, 0f, 0f, "OK", System.currentTimeMillis());
    }
}