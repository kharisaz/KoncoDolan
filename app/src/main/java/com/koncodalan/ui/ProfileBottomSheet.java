package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import java.util.List;
import java.util.Locale;

/**
 * Profil Akun Google murni (terpisah dari Pengaturan & Lab Simulasi).
 */
public class ProfileBottomSheet extends BottomSheetDialogFragment {

    public interface ProfileListener {
        void onSignInRequested();
        void onSignOutRequested();
        void onOpenHistoryRequested();
        void onOpenSensorsRequested();
        void onOpenSettingsRequested();
    }

    private ProfileListener listener;

    public void setListener(ProfileListener listener) {
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_profile, container, false);

        TextView tvInitials = view.findViewById(R.id.tvProfileInitials);
        TextView tvName = view.findViewById(R.id.tvProfileName);
        TextView tvEmail = view.findViewById(R.id.tvProfileEmail);
        TextView tvTrips = view.findViewById(R.id.tvProfileTrips);
        TextView tvKm = view.findViewById(R.id.tvProfileKm);
        MaterialButton btnAuth = view.findViewById(R.id.btnProfileAuthAction);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            String name = (user.getDisplayName() != null && !user.getDisplayName().isEmpty())
                    ? user.getDisplayName() : "Pengendara";
            tvName.setText(name);
            tvEmail.setText(user.getEmail() != null ? user.getEmail() : "Akun Google terhubung");
            tvInitials.setText(extractInitials(name));
            btnAuth.setText("Keluar Akun");
            btnAuth.setBackgroundTintList(ContextCompat.getColorStateList(requireContext(), R.color.status_sos));
            btnAuth.setTextColor(ContextCompat.getColor(requireContext(), R.color.white));
            btnAuth.setOnClickListener(v -> {
                if (listener != null) listener.onSignOutRequested();
                dismiss();
            });
        } else {
            tvName.setText("Pengguna Tamu");
            tvEmail.setText("Masuk dengan Google untuk membuat & bergabung konvoi");
            tvInitials.setText("KD");
            btnAuth.setText("Masuk dengan Google");
            btnAuth.setOnClickListener(v -> {
                if (listener != null) listener.onSignInRequested();
                dismiss();
            });
        }

        // Muat statistik perjalanan lokal dari Room DB (tangkap appContext agar bebas TOCTOU NPE)
        final android.content.Context appCtx = requireContext().getApplicationContext();
        AppDatabase.databaseWriteExecutor.execute(() -> {
            List<TripHistoryEntity> trips = AppDatabase.getInstance(appCtx).tripHistoryDao().getAllTrips();
            int count = trips != null ? trips.size() : 0;
            double totalKm = 0.0;
            if (trips != null) {
                for (TripHistoryEntity t : trips) totalKm += t.totalDistanceKm;
            }
            double finalKm = totalKm;
            android.app.Activity act = getActivity();
            if (act != null && !act.isFinishing()) {
                act.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    tvTrips.setText(String.valueOf(count));
                    tvKm.setText(String.format(Locale.getDefault(), "%.1f km", finalKm));
                });
            }
        });

        view.findViewById(R.id.btnCloseProfile).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.btnProfileHistory).setOnClickListener(v -> {
            if (listener != null) listener.onOpenHistoryRequested();
            dismiss();
        });
        view.findViewById(R.id.btnProfileSensors).setOnClickListener(v -> {
            if (listener != null) listener.onOpenSensorsRequested();
            dismiss();
        });
        view.findViewById(R.id.btnProfileOpenSettings).setOnClickListener(v -> {
            if (listener != null) listener.onOpenSettingsRequested();
            dismiss();
        });

        return view;
    }

    private String extractInitials(String name) {
        if (name == null || name.trim().isEmpty()) return "KD";
        String clean = name.trim();
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.US);
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.US);
    }
}
