package com.koncodalan.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.koncodalan.R;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;

/**
 * Daftar lengkap seluruh hasil pencarian lokasi/POI (tanpa teks terpotong),
 * menampilkan nama penuh, jarak, estimasi menit, jam buka, dan fasilitas OSM.
 */
public class PlaceListBottomSheet extends BottomSheetDialogFragment {

    public interface PlaceSelectedListener {
        void onPlaceSelected(PlaceResult place, int index);
    }

    private String title;
    private List<PlaceResult> places = new ArrayList<>();
    private PlaceSelectedListener listener;

    public void setConfig(String title, List<PlaceResult> places, PlaceSelectedListener listener) {
        this.title = title;
        this.places = places != null ? new ArrayList<>(places) : new ArrayList<>();
        this.listener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_place_list, container, false);
        view.findViewById(R.id.btnClosePlaceList).setOnClickListener(v -> dismiss());

        TextView tvTitle = view.findViewById(R.id.tvPlaceListTitle);
        TextView tvSub = view.findViewById(R.id.tvPlaceListSubtitle);
        if (title != null && !title.isEmpty()) tvTitle.setText(title);
        tvSub.setText(places.size() + " lokasi ditemukan • diurutkan dari yang terdekat");

        RecyclerView rv = view.findViewById(R.id.rvPlaceList);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(new PlaceAdapter());
        return view;
    }

    private class PlaceAdapter extends RecyclerView.Adapter<PlaceAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_place_row, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            PlaceResult p = places.get(position);
            h.tvName.setText(p.getName());
            h.tvNearest.setVisibility(position == 0 ? View.VISIBLE : View.GONE);

            int estMin = Math.max(1, Math.round((p.getDistanceMeters() / 1000f) / 30f * 60f));
            StringBuilder meta = new StringBuilder();
            meta.append(RoomCodeUtil.formatDistance(p.getDistanceMeters()))
                    .append(" • ±").append(estMin).append(" mnt");
            if (!p.getOpeningHours().isEmpty()) {
                meta.append(" • ").append(p.getOpeningHours());
            }
            if (!p.getBrand().isEmpty() && !p.getName().toLowerCase().contains(p.getBrand().toLowerCase())) {
                meta.append(" • ").append(p.getBrand());
            }
            h.tvMeta.setText(meta.toString());
            h.tvAddress.setText(p.getAddress());

            if (!p.getFacilities().isEmpty()) {
                h.tvFacilities.setVisibility(View.VISIBLE);
                h.tvFacilities.setText("Fasilitas: " + String.join(" • ", p.getFacilities()));
            } else {
                h.tvFacilities.setVisibility(View.GONE);
            }

            h.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onPlaceSelected(p, position);
                dismiss();
            });
        }

        @Override
        public int getItemCount() {
            return places.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            TextView tvName, tvNearest, tvMeta, tvAddress, tvFacilities;

            Holder(@NonNull View v) {
                super(v);
                tvName = v.findViewById(R.id.tvPlaceRowName);
                tvNearest = v.findViewById(R.id.tvPlaceRowNearestBadge);
                tvMeta = v.findViewById(R.id.tvPlaceRowMeta);
                tvAddress = v.findViewById(R.id.tvPlaceRowAddress);
                tvFacilities = v.findViewById(R.id.tvPlaceRowFacilities);
            }
        }
    }
}
