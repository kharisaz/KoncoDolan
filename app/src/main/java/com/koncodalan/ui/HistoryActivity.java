package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryActivity extends AppCompatActivity {

    private RecyclerView rv;
    private TextView tvEmpty, tvStatTrips, tvStatKm, tvStatMin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        MaterialToolbar toolbar = findViewById(R.id.toolbarHistory);
        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            v.setPadding(v.getPaddingLeft(), sys.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.getMenu().add(Menu.NONE, 1, Menu.NONE, R.string.history_clear_all);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                confirmClearHistory();
                return true;
            }
            return false;
        });

        rv = findViewById(R.id.rvTripHistory);
        tvEmpty = findViewById(R.id.tvEmptyHistory);
        tvStatTrips = findViewById(R.id.tvStatTrips);
        tvStatKm = findViewById(R.id.tvStatKm);
        tvStatMin = findViewById(R.id.tvStatMin);
        rv.setLayoutManager(new LinearLayoutManager(this));

        loadTrips();
    }

    private void loadTrips() {
        AppDatabase.databaseWriteExecutor.execute(() -> {
            List<TripHistoryEntity> trips = AppDatabase.getInstance(this).tripHistoryDao().getAllTrips();
            double totalKm = 0.0;
            long totalMin = 0L;
            if (trips != null) {
                for (TripHistoryEntity t : trips) {
                    totalKm += t.totalDistanceKm;
                    totalMin += t.durationMinutes;
                }
            }
            int tripCount = trips != null ? trips.size() : 0;
            double finalKm = totalKm;
            long finalMin = totalMin;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                tvStatTrips.setText(String.valueOf(tripCount));
                tvStatKm.setText(String.format(Locale.getDefault(), "%.1f km", finalKm));
                tvStatMin.setText(finalMin + " mnt");

                if (trips == null || trips.isEmpty()) {
                    tvEmpty.setVisibility(View.VISIBLE);
                    rv.setAdapter(new HistoryAdapter(new ArrayList<>(), this::openTripDebrief));
                } else {
                    tvEmpty.setVisibility(View.GONE);
                    rv.setAdapter(new HistoryAdapter(trips, this::openTripDebrief));
                }
            });
        });
    }

    private void openTripDebrief(TripHistoryEntity trip) {
        if (isFinishing() || isDestroyed() || getSupportFragmentManager().isStateSaved()) return;
        TripDebriefBottomSheet sheet = new TripDebriefBottomSheet();
        sheet.setTrip(trip);
        sheet.show(getSupportFragmentManager(), "TripDebriefSheet");
    }

    private void confirmClearHistory() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Hapus Semua Riwayat?")
                .setMessage("Seluruh riwayat perjalanan lokal di perangkat ini akan dihapus permanen.")
                .setPositiveButton("Hapus", (d, w) -> AppDatabase.databaseWriteExecutor.execute(() -> {
                    AppDatabase.getInstance(this).tripHistoryDao().deleteAll();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this, "Riwayat perjalanan dihapus", Toast.LENGTH_SHORT).show();
                        loadTrips();
                    });
                }))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private interface OnTripClickListener {
        void onTripClicked(TripHistoryEntity trip);
    }

    private static class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
        private final List<TripHistoryEntity> items;
        private final OnTripClickListener clickListener;
        private final SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id", "ID"));

        HistoryAdapter(List<TripHistoryEntity> items, OnTripClickListener clickListener) {
            this.items = items != null ? items : new ArrayList<>();
            this.clickListener = clickListener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_trip_history, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            TripHistoryEntity item = items.get(position);
            holder.tvDest.setText(item.destinationName);
            holder.tvRoomBadge.setText(item.roomCode);
            String transitText = (item.transitSummary != null && !item.transitSummary.isEmpty())
                    ? "\nSinggah: " + item.transitSummary
                    : "";
            String speedText = item.maxSpeedKmh > 0f
                    ? String.format(Locale.getDefault(), "\nKecepatan maksimum: %d km/j", Math.round(item.maxSpeedKmh))
                    : "";
            String sosText = item.sosCount > 0 ? ("\n" + item.sosCount + " SOS") : "";
            holder.tvMeta.setText(String.format(Locale.getDefault(),
                    "Jarak: %.1f km\nDurasi: %d mnt\nRombongan: %d pengendara%s%s%s",
                    item.totalDistanceKm, item.durationMinutes, item.memberCount,
                    speedText, sosText, transitText));
            holder.tvDate.setText(sdf.format(new Date(item.timestamp)) + "  •  Ketuk untuk Evaluasi AI");
            holder.itemView.setOnClickListener(v -> {
                if (clickListener != null) clickListener.onTripClicked(item);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvDest, tvRoomBadge, tvMeta, tvDate;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvDest = itemView.findViewById(R.id.tvHistoryDestination);
                tvRoomBadge = itemView.findViewById(R.id.tvHistoryRoomBadge);
                tvMeta = itemView.findViewById(R.id.tvHistoryMeta);
                tvDate = itemView.findViewById(R.id.tvHistoryDate);
            }
        }
    }
}
