package com.koncodalan.ui;

import android.content.Context;
import android.location.Location;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.koncodalan.R;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Daftar Rombongan modern berbasis RecyclerView dengan avatar inisial status,
 * badge peran (Host/Sweeper), jarak eksak, dan tombol aksi 1-ketuk.
 */
public class RiderRosterSheet extends BottomSheetDialogFragment {

    public interface RosterActionListener {
        void onFocusMember(Member member);
        void onCatchUpMember(Member member);
        void onAssignSweeper(Member member);
        default void onTransitDecision(TransitPoint point, boolean approved) {}
        default void onOpenTransitSheet() {}
    }

    private List<Member> members = new ArrayList<>();
    private Member hostMember;
    private String sweeperUid;
    private String myUid;
    private boolean amIHost;
    private float separationThresholdMeters = Constants.DEFAULT_SEPARATION_METERS;
    private TransitPoint pendingTransit;
    private String activeTransitsSummary = "";
    private RosterActionListener listener;

    public void setConfig(List<Member> sortedMembers, Member hostMember, String sweeperUid,
                          String myUid, boolean amIHost, RosterActionListener listener) {
        this.members = sortedMembers != null ? new ArrayList<>(sortedMembers) : new ArrayList<>();
        this.hostMember = hostMember;
        this.sweeperUid = sweeperUid;
        this.myUid = myUid;
        this.amIHost = amIHost;
        this.listener = listener;
    }

    public void setTransitContext(float separationThresholdMeters,
                                  @Nullable TransitPoint pendingTransit,
                                  @Nullable String activeTransitsSummary) {
        this.separationThresholdMeters = Math.max(250f, separationThresholdMeters);
        this.pendingTransit = pendingTransit;
        this.activeTransitsSummary = activeTransitsSummary != null ? activeTransitsSummary : "";
        if (getView() != null) renderTransitContext(getView());
    }

    private void renderTransitContext(View view) {
        TextView tabTransit = view.findViewById(R.id.tabRosterTransit);
        TextView tvActiveTransits = view.findViewById(R.id.tvRosterActiveTransits);
        if (tabTransit != null) {
            tabTransit.setText(pendingTransit != null ? "Singgah (1 baru)" : "Singgah");
        }
        if (tvActiveTransits != null) {
            tvActiveTransits.setText(!activeTransitsSummary.isEmpty()
                    ? ("Titik singgah disetujui:\n• " + activeTransitsSummary.replace(", ", "\n• "))
                    : "Belum ada titik singgah aktif.");
        }
        // Screen 11: Kartu persetujuan singgah langsung di atas roster
        View cardPending = view.findViewById(R.id.cardRosterPendingTransit);
        cardPending.setVisibility(pendingTransit == null ? View.GONE : View.VISIBLE);
        if (pendingTransit != null) {
            ((TextView) view.findViewById(R.id.tvRosterPendingTitle))
                    .setText("Usulan Singgah • " + pendingTransit.getName());
            ((TextView) view.findViewById(R.id.tvRosterPendingSub))
                    .setText("Diajukan " + pendingTransit.getRequestedByName() + " (" + pendingTransit.getCategory() + ")");
            View approvalBtns = view.findViewById(R.id.layoutRosterApprovalButtons);
            if (approvalBtns != null) approvalBtns.setVisibility(amIHost ? View.VISIBLE : View.GONE);
            view.findViewById(R.id.btnRosterApproveTransit).setOnClickListener(v -> {
                if (listener != null) listener.onTransitDecision(pendingTransit, true);
                dismiss();
            });
            view.findViewById(R.id.btnRosterRejectTransit).setOnClickListener(v -> {
                if (listener != null) listener.onTransitDecision(pendingTransit, false);
                dismiss();
            });
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_roster, container, false);
        view.findViewById(R.id.btnCloseRoster).setOnClickListener(v -> dismiss());

        long now = FirebaseRoomManager.currentServerTimeMs();
        int onlineCount = 0;
        for (Member m : members) {
            if (!ConvoyMonitor.isStaleMember(m, now)) onlineCount++;
        }
        TextView tvSubtitle = view.findViewById(R.id.tvRosterSubtitle);
        tvSubtitle.setText(members.size() + " rider terdaftar • " + onlineCount + " aktif");

        TextView tabMembers = view.findViewById(R.id.tabRosterMembers);
        TextView tabTransit = view.findViewById(R.id.tabRosterTransit);
        RecyclerView rv = view.findViewById(R.id.rvRiderRoster);
        View layoutTransitTab = view.findViewById(R.id.layoutRosterTransitTab);
        if (tabMembers != null) tabMembers.setText("Rombongan (" + members.size() + ")");
        View btnOpenTransit = view.findViewById(R.id.btnRosterOpenTransitPicker);
        if (btnOpenTransit != null) {
            btnOpenTransit.setOnClickListener(v -> {
                if (listener != null) listener.onOpenTransitSheet();
                dismiss();
            });
        }

        renderTransitContext(view);

        int activeColor = ContextCompat.getColor(requireContext(), R.color.primary);
        int inactiveColor = ContextCompat.getColor(requireContext(), R.color.text_secondary);
        if (tabMembers != null && tabTransit != null && layoutTransitTab != null) {
            tabMembers.setOnClickListener(v -> {
                tabMembers.setBackgroundResource(R.drawable.bg_seg_active);
                tabMembers.setTextColor(activeColor);
                tabTransit.setBackgroundResource(0);
                tabTransit.setTextColor(inactiveColor);
                rv.setVisibility(View.VISIBLE);
                layoutTransitTab.setVisibility(View.GONE);
            });
            tabTransit.setOnClickListener(v -> {
                tabTransit.setBackgroundResource(R.drawable.bg_seg_active);
                tabTransit.setTextColor(activeColor);
                tabMembers.setBackgroundResource(0);
                tabMembers.setTextColor(inactiveColor);
                rv.setVisibility(View.GONE);
                layoutTransitTab.setVisibility(View.VISIBLE);
            });
        }

        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(new RosterAdapter());
        return view;
    }

    private class RosterAdapter extends RecyclerView.Adapter<RosterAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_rider_row, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int pos) {
            Member m = members.get(pos);
            Context ctx = h.itemView.getContext();
            long now = FirebaseRoomManager.currentServerTimeMs();
            boolean isStale = ConvoyMonitor.isStaleMember(m, now);
            boolean isHost = hostMember != null && hostMember.getUid() != null && hostMember.getUid().equals(m.getUid());
            boolean isSweeper = sweeperUid != null && sweeperUid.equals(m.getUid());
            boolean isMe = myUid != null && myUid.equals(m.getUid());

            String displayName = m.getName() != null ? m.getName() : "Rider";
            h.tvName.setText(isMe ? (displayName + " (Saya)") : displayName);
            h.tvInitials.setText(extractInitials(displayName));

            // Role badge (gunakan backgroundTint agar sudut rounded pill tetap utuh)
            if (isHost) {
                h.tvRole.setVisibility(View.VISIBLE);
                h.tvRole.setText("HOST");
                ViewCompat.setBackgroundTintList(h.tvRole,
                        ContextCompat.getColorStateList(ctx, R.color.primary_container));
                h.tvRole.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container));
            } else if (isSweeper) {
                h.tvRole.setVisibility(View.VISIBLE);
                h.tvRole.setText("SWEEPER");
                ViewCompat.setBackgroundTintList(h.tvRole,
                        ContextCompat.getColorStateList(ctx, R.color.status_sweeper_container));
                h.tvRole.setTextColor(ContextCompat.getColor(ctx, R.color.status_sweeper));
            } else {
                h.tvRole.setVisibility(View.GONE);
            }

            // Jarak dari Host & kecepatan
            float distMeters = 0f;
            if (hostMember != null && !isHost) {
                float[] d = new float[1];
                Location.distanceBetween(hostMember.getLat(), hostMember.getLng(), m.getLat(), m.getLng(), d);
                distMeters = d[0];
            }
            String vehicle = "MOBIL".equalsIgnoreCase(m.getVehicleType()) ? "Mobil" : "Motor";
            String distPart = isHost ? "Pemimpin rute" : ("Jarak " + RoomCodeUtil.formatDistance(distMeters));
            h.tvTelemetry.setText(vehicle + " • " + distPart + " • " + Math.round(m.getSpeed()) + " km/j");

            // Status warna & label
            int avatarColor;
            int badgeBg;
            int badgeText;
            String statusLabel;
            if (isStale) {
                avatarColor = R.color.status_offline;
                badgeBg = R.color.status_offline_container;
                badgeText = R.color.status_offline;
                statusLabel = "Offline";
                long mins = m.getLastUpdated() > 0 ? Math.max(1L, (now - m.getLastUpdated()) / 60_000L) : 1L;
                h.tvTelemetry.setText(vehicle + " • Terakhir " + mins + " mnt lalu");
            } else if (Constants.STATUS_SOS.equals(m.getStatus())) {
                avatarColor = R.color.status_sos;
                badgeBg = R.color.status_sos_container;
                badgeText = R.color.status_sos;
                statusLabel = "DARURAT SOS";
            } else if (!isHost && distMeters > separationThresholdMeters) {
                avatarColor = R.color.status_warning;
                badgeBg = R.color.status_warning_container;
                badgeText = R.color.status_warning;
                statusLabel = "Tertinggal";
            } else if (Constants.STATUS_STOPPED.equals(m.getStatus())) {
                avatarColor = R.color.status_warning;
                badgeBg = R.color.status_warning_container;
                badgeText = R.color.status_warning;
                statusLabel = "Berhenti";
            } else {
                avatarColor = isSweeper ? R.color.status_sweeper : (isHost ? R.color.primary : R.color.status_ok);
                badgeBg = R.color.status_ok_container;
                badgeText = R.color.status_ok;
                statusLabel = "Rapat";
            }
            h.cardAvatar.setCardBackgroundColor(ContextCompat.getColor(ctx, avatarColor));
            h.tvStatus.setText(statusLabel);
            ViewCompat.setBackgroundTintList(h.tvStatus,
                    ContextCompat.getColorStateList(ctx, badgeBg));
            h.tvStatus.setTextColor(ContextCompat.getColor(ctx, badgeText));

            View actions = (View) h.btnFocus.getParent();
            actions.setVisibility(View.GONE);
            h.itemView.setOnClickListener(v -> actions.setVisibility(
                    actions.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

            h.btnFocus.setOnClickListener(v -> {
                if (listener != null) listener.onFocusMember(m);
                dismiss();
            });
            h.btnCatchUp.setVisibility(isMe ? View.GONE : View.VISIBLE);
            h.btnCatchUp.setOnClickListener(v -> {
                if (listener != null) listener.onCatchUpMember(m);
                dismiss();
            });
            h.btnSweeper.setVisibility(amIHost && !isHost ? View.VISIBLE : View.GONE);
            h.btnSweeper.setText(isSweeper ? "Sweeper ✓" : "Sweeper");
            h.btnSweeper.setOnClickListener(v -> {
                if (listener != null) listener.onAssignSweeper(m);
                dismiss();
            });
        }

        @Override
        public int getItemCount() {
            return members.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            MaterialCardView cardAvatar;
            TextView tvInitials, tvName, tvRole, tvTelemetry, tvStatus;
            MaterialButton btnFocus, btnCatchUp, btnSweeper;

            Holder(@NonNull View v) {
                super(v);
                cardAvatar = v.findViewById(R.id.cardRiderAvatar);
                tvInitials = v.findViewById(R.id.tvRiderInitials);
                tvName = v.findViewById(R.id.tvRiderName);
                tvRole = v.findViewById(R.id.tvRiderRoleBadge);
                tvTelemetry = v.findViewById(R.id.tvRiderTelemetry);
                tvStatus = v.findViewById(R.id.tvRiderStatusBadge);
                btnFocus = v.findViewById(R.id.btnRiderFocus);
                btnCatchUp = v.findViewById(R.id.btnRiderCatchUp);
                btnSweeper = v.findViewById(R.id.btnRiderSweeper);
            }
        }
    }

    private String extractInitials(String name) {
        if (name == null || name.trim().isEmpty()) return "R";
        String clean = name.trim();
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.US);
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.US);
    }
}
