package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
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

        RecyclerView rv = findViewById(R.id.rvTripHistory);
        TextView tvEmpty = findViewById(R.id.tvEmptyHistory);
        rv.setLayoutManager(new LinearLayoutManager(this));

        AppDatabase.databaseWriteExecutor.execute(() -> {
            List<TripHistoryEntity> trips = AppDatabase.getInstance(this).tripHistoryDao().getAllTrips();
            runOnUiThread(() -> {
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
        private final SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy HH:mm", new Locale("id", "ID"));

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
            String transitText = (item.transitSummary != null && !item.transitSummary.isEmpty())
                    ? "\nSinggah: " + item.transitSummary
                    : "";
            holder.tvMeta.setText(String.format(Locale.getDefault(),
                    "Room: %s | %.1f km | %d mnt | %d Anggota%s",
                    item.roomCode, item.totalDistanceKm, item.durationMinutes, item.memberCount, transitText));
            holder.tvDate.setText(sdf.format(new Date(item.timestamp)));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvDest, tvMeta, tvDate;
            ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvDest = itemView.findViewById(R.id.tvHistoryDestination);
                tvMeta = itemView.findViewById(R.id.tvHistoryMeta);
                tvDate = itemView.findViewById(R.id.tvHistoryDate);
            }
        }
    }
}