package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.MaterialToolbar;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        MaterialToolbar toolbar = findViewById(R.id.toolbarHistory);
        // Pastikan toolbar dan tombol Back tidak tertutup status bar di Android 14/15+
        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            v.setPadding(v.getPaddingLeft(), sys.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });
        toolbar.setNavigationOnClickListener(v -> finish());

        RecyclerView rv = findViewById(R.id.rvTripHistory);
        TextView tvEmpty = findViewById(R.id.tvEmptyHistory);
        TextView tvStatTrips = findViewById(R.id.tvStatTrips);
        TextView tvStatKm = findViewById(R.id.tvStatKm);
        TextView tvStatMin = findViewById(R.id.tvStatMin);
        rv.setLayoutManager(new LinearLayoutManager(this));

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
                tvStatTrips.setText(String.valueOf(tripCount));
                tvStatKm.setText(String.format(Locale.getDefault(), "%.1f km", finalKm));
                tvStatMin.setText(finalMin + " mnt");

                if (trips == null || trips.isEmpty()) {
                    tvEmpty.setVisibility(View.VISIBLE);
                } else {
                    tvEmpty.setVisibility(View.GONE);
                    rv.setAdapter(new HistoryAdapter(trips));
                }
            });
        });
    }

    private static class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
        private final List<TripHistoryEntity> items;
        private final SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id", "ID"));

        HistoryAdapter(List<TripHistoryEntity> items) {
            this.items = items != null ? items : new ArrayList<>();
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
            holder.tvMeta.setText(String.format(Locale.getDefault(),
                    "%.1f km  •  %d mnt  •  %d pengendara%s",
                    item.totalDistanceKm, item.durationMinutes, item.memberCount, transitText));
            holder.tvDate.setText(sdf.format(new Date(item.timestamp)));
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
