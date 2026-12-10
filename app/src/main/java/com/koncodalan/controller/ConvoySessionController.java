package com.koncodalan.controller;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.view.View;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.koncodalan.R;
import com.koncodalan.data.local.AppDatabase;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.demo.DemoControlSheet;
import com.koncodalan.demo.OfflineDemoEngine;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyForegroundService;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.ui.ConvoyMenuBottomSheet;
import com.koncodalan.ui.CreateConvoyBottomSheet;
import com.koncodalan.ui.HazardReportBottomSheet;
import com.koncodalan.ui.JoinConvoyBottomSheet;
import com.koncodalan.ui.QuickMessageBottomSheet;
import com.koncodalan.ui.RiderRosterSheet;
import com.koncodalan.ui.TransitBottomSheet;
import com.koncodalan.ui.TransitPickerBottomSheet;
import com.koncodalan.ui.TripDebriefBottomSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import com.koncodalan.viewmodel.ConvoyViewModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.osmdroid.util.GeoPoint;

/**
 * Mengelola sesi konvoi nyata (Firebase RTDB) dan Lab Simulasi Offline:
 * - Create/Join/Restore room, presence, listener meta/member/transit/hazard/broadcast/voice-clip
 * - Monitor formasi, aksi 1-ketuk anggota tertinggal (Tunggu SPBU Depan / Rute Susul), host takeover
 * - Pengakhiran perjalanan, penyimpanan Room DB, dan Kartu Rekap / Trip Debrief
 */
public class ConvoySessionController {

    public interface VoiceClipConsumer {
        void onIncomingVoiceClip(String senderName, String audioBase64);
    }

    public interface ReconnectedCallback {
        void onConnectionRestored();
    }

    private final MainUiHost host;
    private final VoiceClipConsumer voiceClipConsumer;
    private final ReconnectedCallback reconnectedCallback;

    private final List<TransitPoint> activeApprovedTransitPoints = new ArrayList<>();
    private final Set<String> locallyArrivedTransitIds = new HashSet<>();
    private long lastSelfLaggingTtsMs = 0L;
    private boolean wasDisconnected = false;
    private AlertDialog activeConfirmDialog;

    public ConvoySessionController(MainUiHost host,
                                   VoiceClipConsumer voiceClipConsumer,
                                   ReconnectedCallback reconnectedCallback) {
        this.host = host;
        this.voiceClipConsumer = voiceClipConsumer;
        this.reconnectedCallback = reconnectedCallback;
    }

    public void wireViews() {
        ActivityMainBinding binding = host.getBinding();

        if (binding.etTabJoinCode != null && binding.layoutTabCodeBoxes != null) {
            JoinConvoyBottomSheet.bindCodeBoxes(binding.etTabJoinCode, binding.layoutTabCodeBoxes);
        }
        binding.btnJoinShortcut.setOnClickListener(v -> {
            String typed = (binding.etTabJoinCode != null && binding.etTabJoinCode.getText() != null)
                    ? binding.etTabJoinCode.getText().toString().trim() : null;
            String prefill = (typed != null && !typed.isEmpty()) ? typed : null;
            host.requireAuthThen(() -> openJoinConvoySheet(prefill));
        });
        binding.btnConvoyMode.setOnClickListener(v -> host.requireAuthThen(() -> openCreateConvoySheet(null)));

        binding.btnOpenDemoPanel.setOnClickListener(v -> showDemoControlSheet());
        binding.cardLogChat.setOnClickListener(v -> host.getTtsManager().replayLast());

        binding.btnCopyRoomCode.setOnClickListener(v -> copyRoomCodeToClipboard());
        binding.btnLobbyBriefing.setOnClickListener(v -> host.openConvoyBriefingSheet());
        binding.btnShareRoom.setOnClickListener(v -> shareRoomInvitation());
        binding.btnLeaveLobby.setOnClickListener(v -> confirmLeaveOrEndConvoy());
        binding.btnHostStartConvoy.setOnClickListener(v -> {
            String room = host.getViewModel().getActiveRoomCode();
            if (room == null || !host.getViewModel().isHost()) return;
            host.getRoomManager().updateRoomStatus(room, Constants.ROOM_ACTIVE);
            host.getRoomManager().sendBroadcast(room, "Host", "Konvoi dimulai! Tetap jaga jarak aman.");
            if (host.getPrefsManager().isAutoOfflineMapCacheEnabled()
                    && !host.getViewModel().getLastDrawnRoutePoints().isEmpty()) {
                host.getMapHelper().precacheRouteCorridor(host.getViewModel().getLastDrawnRoutePoints(), null);
            }
        });

        binding.cardGapMeter.setOnClickListener(v -> openRiderRosterSheet());
        binding.btnRequestTransit.setOnClickListener(v -> openTransitBottomSheet());
        binding.btnReportHazard.setOnClickListener(v -> showHazardDialog());
        binding.btnQuickMessage.setOnClickListener(v -> showQuickMessageDialog());
        binding.btnConvoyMenu.setOnClickListener(v -> showConvoyMoreMenu());
        binding.btnExpandFocusTools.setOnClickListener(v -> host.getViewModel().toggleManualDrivingMode());

        View.OnClickListener sosClick = v -> {
            if (host.getViewModel().getActiveRoomCode() == null) return;
            if (ConvoyServiceBus.getCurrentSosState().sosSent) host.revokeMySos();
            else host.triggerSosViaService(Constants.SOS_SOURCE_MANUAL);
        };
        binding.btnManualSos.setOnClickListener(sosClick);
        if (binding.btnFocusSos != null) {
            binding.btnFocusSos.setOnClickListener(sosClick);
        }
        if (binding.btnFocusExit != null) {
            binding.btnFocusExit.setOnClickListener(v -> host.getViewModel().toggleManualDrivingMode());
        }
    }

    public void openCreateConvoySheet(@Nullable PlaceResult preselected) {
        ConvoyViewModel vm = host.getViewModel();
        CreateConvoyBottomSheet sheet = new CreateConvoyBottomSheet();
        sheet.setConfig(vm.getLastLat(), vm.getLastLng(), preselected,
                (roomCode, destName, destLat, destLng, sepMeters) -> {
                    vm.setDestination(destName, destLat, destLng);
                    enterRealConvoyMode(roomCode, true, sepMeters);
                });
        sheet.show(host.getActivity().getSupportFragmentManager(), "CreateConvoySheet");
    }

    public void openJoinConvoySheet(@Nullable String prefillCode) {
        ConvoyViewModel vm = host.getViewModel();
        JoinConvoyBottomSheet sheet = new JoinConvoyBottomSheet();
        sheet.setConfig(vm.getLastLat(), vm.getLastLng(), prefillCode,
                roomCode -> enterRealConvoyMode(roomCode, false,
                        host.getPrefsManager().getSeparationThresholdMeters()));
        sheet.show(host.getActivity().getSupportFragmentManager(), "JoinConvoySheet");
    }

    public void restoreActiveConvoySessionIfRunning() {
        ConvoyViewModel vm = host.getViewModel();
        String existingRoom = vm.getActiveRoomCode();
        if (existingRoom != null) {
            // Re-attach listener Firebase atau sandbox demo pasca rekreasi Activity (tema/font/locale)
            if (vm.isSimulationMode()) {
                if (!host.getDemoEngine().isRunning()) {
                    enterSimulationMode();
                }
            } else {
                attachRealConvoyListeners(existingRoom);
                host.getMapHelper().setShowMyLocationMarker(false);
                if (vm.hasDestination()) {
                    host.drawCurrentRoute(vm.getLatestApprovedTransits());
                }
            }
            return;
        }
        ConvoyServiceBus.ActiveSession active = ConvoyServiceBus.getActiveSession();
        if (active != null && active.roomCode != null && !active.isSimulation) {
            enterRealConvoyMode(active.roomCode, active.isHost,
                    host.getPrefsManager().getSeparationThresholdMeters());
            host.showQuickNotice("Sesi konvoi " + active.roomCode + " dipulihkan");
        }
    }

    public void enterRealConvoyMode(String roomCode, boolean isHost, float sepMeters) {
        ConvoyViewModel vm = host.getViewModel();
        host.getMapHelper().clearPreviewPin();
        host.getMapHelper().clearPoiSearchMarkers();
        activeApprovedTransitPoints.clear();
        locallyArrivedTransitIds.clear();
        lastSelfLaggingTtsMs = 0L;
        wasDisconnected = false;

        vm.startSession(roomCode, isHost, false, sepMeters);
        host.getMapHelper().setSweeperUid(null);
        host.getMapHelper().setShowMyLocationMarker(false);
        host.applySosButtonVisual(false);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            host.startConvoyService(roomCode, user.getUid(), host.getCurrentDisplayName(), false);
        }

        attachRealConvoyListeners(roomCode);

        if (vm.hasDestination()) {
            host.drawCurrentRoute(null);
        }
    }

    private void attachRealConvoyListeners(String roomCode) {
        ConvoyViewModel vm = host.getViewModel();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        FirebaseRoomManager rm = host.getRoomManager();
        rm.detachAllListeners();
        if (user != null) {
            rm.monitorConnectionAndPresence(roomCode, user.getUid(), connected -> {
                vm.setConnectionOnline(connected);
                if (!connected) {
                    wasDisconnected = true;
                } else if (wasDisconnected) {
                    wasDisconnected = false;
                    if (reconnectedCallback != null) {
                        reconnectedCallback.onConnectionRestored();
                    }
                }
            });
        }

        rm.listenRoomMeta(roomCode, meta -> handleRoomMetaUpdated(roomCode, meta));
        rm.listenMembers(roomCode, this::handleMembersUpdated);
        rm.listenTransits(roomCode, this::handleTransitsUpdated);
        rm.listenHazards(roomCode, hazards -> {
            vm.getLatestHazards().clear();
            vm.getLatestHazards().addAll(hazards);
            host.getMapHelper().updateHazardMarkers(hazards);
        });
        rm.listenBroadcasts(roomCode, (id, sender, msg) -> handleIncomingBroadcast(sender, msg));
        rm.listenVoiceClips(roomCode, user != null ? user.getUid() : null, (id, senderName, audioBase64) -> {
            if (host.isUiDestroyed()) return;
            handleIncomingBroadcast(senderName, "🎙 Pesan suara Walkie-Talkie");
            if (voiceClipConsumer != null) {
                voiceClipConsumer.onIncomingVoiceClip(senderName, audioBase64);
            }
        });
    }

    public void enterSimulationMode() {
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getActiveRoomCode() != null && !vm.isSimulationMode()) {
            host.showQuickNotice("Keluar dari konvoi aktif dulu sebelum masuk Lab Simulasi.");
            return;
        }
        host.getMapHelper().clearPreviewPin();
        host.getMapHelper().clearPoiSearchMarkers();
        activeApprovedTransitPoints.clear();
        locallyArrivedTransitIds.clear();
        lastSelfLaggingTtsMs = 0L;

        if (!vm.hasDestination()) {
            vm.setDestination("Titik Kumpul Simulasi",
                    vm.getLastLat() + 0.012, vm.getLastLng() + 0.010);
        }
        vm.startSession(OfflineDemoEngine.DEMO_ROOM_CODE, true, true,
                host.getPrefsManager().getSeparationThresholdMeters());
        host.getMapHelper().setSweeperUid(null);
        host.getMapHelper().setShowMyLocationMarker(false);
        host.applySosButtonVisual(false);

        host.startConvoyService(OfflineDemoEngine.DEMO_ROOM_CODE, OfflineDemoEngine.DEMO_HOST_UID,
                host.getCurrentDisplayName(), true);

        host.getDemoEngine().startSandbox(
                host.getCurrentDisplayName(),
                vm.getLastLat(),
                vm.getLastLng(),
                vm.getLastDrawnRoutePoints(),
                2,
                new OfflineDemoEngine.DemoStateListener() {
                    @Override public void onMembersChanged(List<Member> members) {
                        host.getActivity().runOnUiThread(() -> handleMembersUpdated(members));
                    }
                    @Override public void onTransitsChanged(List<TransitPoint> transits) {
                        host.getActivity().runOnUiThread(() -> handleTransitsUpdated(transits));
                    }
                    @Override public void onHazardsChanged(List<Hazard> hazards) {
                        host.getActivity().runOnUiThread(() -> {
                            vm.getLatestHazards().clear();
                            vm.getLatestHazards().addAll(hazards);
                            host.getMapHelper().updateHazardMarkers(hazards);
                        });
                    }
                    @Override public void onBroadcast(String sender, String message) {
                        host.getActivity().runOnUiThread(() -> handleIncomingBroadcast(sender, message));
                    }
                    @Override public void onSweeperChanged(String sweeperUid) {
                        host.getActivity().runOnUiThread(() -> applySweeperChange(sweeperUid));
                    }
                    @Override public void onSimulatedCrash() {
                        host.getActivity().runOnUiThread(() -> host.triggerSosViaService(Constants.SOS_SOURCE_CRASH));
                    }
                    @Override public void onHostSimulatedPosition(double lat, double lng, float speedKmh, float bearing) {
                        host.getActivity().runOnUiThread(() -> {
                            if (host.isUiDestroyed() || !vm.isSimulationMode()) return;
                            host.onSimulationHostMoved(lat, lng, speedKmh, bearing);
                        });
                    }
                }
        );
        host.getMapHelper().centerToWithZoom(vm.getLastLat(), vm.getLastLng(), 16.2);
        host.drawCurrentRoute(null);
        host.showQuickNotice("Lab Simulasi aktif • Auto-Drive berjalan. Ketuk Panel di atas untuk skenario.", 2600L);
    }

    public void showDemoControlSheet() {
        if (!host.getViewModel().isSimulationMode()) {
            enterSimulationMode();
            return;
        }
        OfflineDemoEngine demoEngine = host.getDemoEngine();
        DemoControlSheet sheet = new DemoControlSheet();
        sheet.setConfig(demoEngine.isAutoDriveEnabled(), demoEngine.getActiveBotCount(),
                demoEngine.hasApprovedTransit(),
                new DemoControlSheet.DemoActionListener() {
            @Override public void onToggleAutoDrive() { demoEngine.toggleAutoDrive(); }
            @Override public void onRestartRoute() { demoEngine.restartRoute(); }
            @Override public void onSetBotCount(int count) { demoEngine.setBotCount(count); }
            @Override public void onTriggerLagging() { demoEngine.triggerLaggingBot(); }
            @Override public void onTriggerTransitRequest() { demoEngine.triggerBotTransitRequest(); }
            @Override public void onTriggerStopped() { demoEngine.triggerBotStopped(); }
            @Override public void onTriggerSignalLost() { demoEngine.triggerBotSignalLost(); }
            @Override public void onTriggerBotSos() { demoEngine.triggerBotSos(); }
            @Override public void onTriggerHazard() { demoEngine.triggerBotHazard(); }
            @Override public void onSimulateArriveTransit() {
                if (!demoEngine.simulateArriveAtActiveTransit()) {
                    host.showQuickNotice("Belum ada titik singgah aktif. Pilih Singgah atau setujui Request Singgah dulu.", 2600L);
                }
            }
            @Override public void onTriggerSimulatedCrash() { demoEngine.triggerSimulatedCrash(); }
            @Override public void onRecoverBots() {
                if (ConvoyServiceBus.getCurrentSosState().sosSent) host.revokeMySos();
                demoEngine.recoverAllBots();
            }
            @Override public void onExitDemo() { exitConvoyOrDemo(false); }
        });
        sheet.show(host.getActivity().getSupportFragmentManager(), "DemoControlSheet");
    }

    public void updateLaggingActionBanner(@Nullable ConvoyViewModel.GapSummary summary) {
        ActivityMainBinding binding = host.getBinding();
        if (binding.cardLaggingAction == null) return;
        ConvoyViewModel vm = host.getViewModel();
        if (summary == null || vm.getActiveRoomCode() == null
                || !Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus())) {
            binding.cardLaggingAction.setVisibility(View.GONE);
            return;
        }

        String myUid = host.getCurrentUid();
        boolean isHostOrSweeper = vm.isHost()
                || (myUid != null && myUid.equals(vm.getSweeperUid()));

        // Kasus 1: Saya sendiri yang tertinggal dari rombongan -> tampilkan tombol Rute Susul + suara panduan
        if (summary.selfLaggingDistanceMeters > 0 && summary.selfAheadMemberUid != null) {
            Member ahead = findMemberByUid(summary.selfAheadMemberUid);
            if (ahead != null) {
                binding.cardLaggingAction.setVisibility(View.VISIBLE);
                String distStr = RoomCodeUtil.formatDistance(summary.selfLaggingDistanceMeters);
                if (binding.tvLaggingActionTitle != null) {
                    binding.tvLaggingActionTitle.setText("Kamu tertinggal " + distStr + " dari " + ahead.getName());
                }
                if (binding.btnLaggingWaitSpbu != null) {
                    binding.btnLaggingWaitSpbu.setVisibility(View.GONE);
                }
                if (binding.btnLaggingCatchUp != null) {
                    binding.btnLaggingCatchUp.setVisibility(View.VISIBLE);
                    binding.btnLaggingCatchUp.setText("Susul Rombongan");
                    binding.btnLaggingCatchUp.setOnClickListener(v -> host.startCatchUpRouteTo(ahead));
                }
                long now = System.currentTimeMillis();
                if (now - lastSelfLaggingTtsMs >= Constants.ALERT_COOLDOWN_MS) {
                    lastSelfLaggingTtsMs = now;
                    host.getTtsManager().speak("Perhatian, kamu tertinggal " + distStr
                            + " di belakang rombongan. Ketuk Rute Susul jika perlu panduan.");
                }
                return;
            }
        }

        // Kasus 2: Host/Sweeper melihat ada anggota lain yang tertinggal -> 1-ketuk Tunggu di SPBU Depan / Rute Susul
        if (isHostOrSweeper && summary.laggingMemberUid != null && summary.laggingDistanceMeters > 0) {
            Member lagging = findMemberByUid(summary.laggingMemberUid);
            if (lagging != null) {
                binding.cardLaggingAction.setVisibility(View.VISIBLE);
                String distStr = RoomCodeUtil.formatDistance(summary.laggingDistanceMeters);
                if (binding.tvLaggingActionTitle != null) {
                    binding.tvLaggingActionTitle.setText(summary.laggingMemberName + " terpisah " + distStr);
                }
                if (binding.btnLaggingWaitSpbu != null) {
                    binding.btnLaggingWaitSpbu.setVisibility(View.VISIBLE);
                    binding.btnLaggingWaitSpbu.setOnClickListener(v -> proposeRegroupSpbuAlongRoute());
                }
                if (binding.btnLaggingCatchUp != null) {
                    binding.btnLaggingCatchUp.setVisibility(View.VISIBLE);
                    binding.btnLaggingCatchUp.setText("Hampiri");
                    binding.btnLaggingCatchUp.setOnClickListener(v -> host.startCatchUpRouteTo(lagging));
                }
                return;
            }
        }

        binding.cardLaggingAction.setVisibility(View.GONE);
    }

    private void proposeRegroupSpbuAlongRoute() {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null) return;
        vm.setSearchLoading(true);
        host.getRouteManager().findPoisAlongRoute(
                "SPBU", vm.getLastLat(), vm.getLastLng(), vm.getLastDrawnRoutePoints(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        vm.setSearchLoading(false);
                        if (host.isUiDestroyed() || places == null || places.isEmpty()) return;
                        PlaceResult stop = places.get(0);
                        submitTransitPoint(room, stop.getName(), "SPBU", stop.getLat(), stop.getLng(),
                                "Titik kumpul SPBU depan diusulkan: " + stop.getName());
                    }

                    @Override
                    public void onError(String message) {
                        vm.setSearchLoading(false);
                        if (host.isUiDestroyed()) return;
                        requestNearestTransitByCategory("SPBU");
                    }
                });
    }

    @Nullable
    private Member findMemberByUid(String uid) {
        if (uid == null) return null;
        for (Member m : host.getViewModel().getLatestMembers()) {
            if (uid.equals(m.getUid())) return m;
        }
        return null;
    }

    // ==================== HANDLERS FIREBASE / DEMO ====================

    private void handleRoomMetaUpdated(String roomCode, RoomMeta meta) {
        ConvoyViewModel vm = host.getViewModel();
        if (host.isUiDestroyed() || !roomCode.equals(vm.getActiveRoomCode())) return;
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();

        vm.setRoomHostUid(meta.getHostUid());
        if (currentUser != null && meta.getHostUid() != null) {
            if (currentUser.getUid().equals(meta.getHostUid()) && !vm.isHost()) {
                vm.setHost(true);
                host.showQuickNotice("Kamu sekarang menjadi Host rombongan ini.", 2600L);
            } else if (!currentUser.getUid().equals(meta.getHostUid()) && vm.isHost()) {
                vm.setHost(false);
                host.showQuickNotice("Peran Host telah diambil alih anggota lain.", 2600L);
            }
        }

        vm.getConvoyMonitor().setSeparationThresholdMeters(meta.getSeparationThresholdMeters());
        applySweeperChange(meta.getSweeperUid());

        if (meta.getDestinationName() != null && !meta.getDestinationName().isEmpty()
                && (!meta.getDestinationName().equals(vm.getDestName())
                || meta.getDestLat() != vm.getDestLat())) {
            vm.setDestination(meta.getDestinationName(), meta.getDestLat(), meta.getDestLng());
            host.drawCurrentRouteDebounced(vm.getLatestApprovedTransits());
        }

        String status = meta.getStatus();
        if (status != null) {
            boolean justStarted = !Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus())
                    && Constants.ROOM_ACTIVE.equals(status);
            vm.setCurrentRoomStatus(status);
            if (Constants.ROOM_ACTIVE.equals(status) && justStarted) {
                vm.setTripStartTimeMs(System.currentTimeMillis());
            } else if (Constants.ROOM_FINISHED.equals(status) && vm.getActiveRoomCode() != null) {
                exitConvoyOrDemo(true);
                return;
            }
        }
        host.renderConvoyStage();
    }

    private void applySweeperChange(String uid) {
        ConvoyViewModel vm = host.getViewModel();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        boolean newlyAssignedToMe = uid != null && !uid.equals(vm.getSweeperUid())
                && user != null && uid.equals(user.getUid());
        vm.setSweeperUid(uid);
        host.getMapHelper().setSweeperUid(uid);
        host.getMapHelper().updateMemberMarkers(vm.getLatestMembers());
        if (newlyAssignedToMe) {
            host.showQuickNotice("Kamu ditunjuk sebagai SWEEPER penjaga belakang!", 2600L);
            host.getTtsManager().speak("Kamu ditunjuk Host sebagai Sweeper penjaga belakang rombongan.");
        }
    }

    private void handleMembersUpdated(List<Member> members) {
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getActiveRoomCode() == null) return;
        String myUid = host.getCurrentUid();
        vm.updateMembers(members, myUid);
        host.getMapHelper().updateMemberMarkers(members);
        if (!Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus())) {
            host.renderConvoyStage();
        }

        if (vm.isHost() && myUid != null && Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus())) {
            vm.getConvoyMonitor().evaluate(myUid, members, new ConvoyMonitor.MonitorListener() {
                @Override
                public void onMemberSeparated(Member member, float distanceMeters, boolean shouldSuggestTransit) {
                    int safeSpeed = distanceMeters > 1500 ? 30 : 40;
                    String distLabel = RoomCodeUtil.formatDistance(distanceMeters);
                    String msg = member.getName() + " terpisah " + distLabel
                            + ". Disarankan turunkan kecepatan ke " + safeSpeed + " km/jam agar formasi menyatu.";
                    if (vm.isSimulationMode()) {
                        host.getDemoEngine().sendBroadcast("Monitor Konvoi", msg);
                    } else {
                        host.getRoomManager().sendBroadcast(vm.getActiveRoomCode(), "Monitor Konvoi", msg);
                    }
                }

                @Override
                public void onMemberStoppedTooLong(Member member) {
                    host.getTtsManager().speak("Perhatian Host, " + member.getName() + " berhenti lebih dari 2 menit.");
                }

                @Override
                public void onMemberSignalLost(Member member) {
                    host.getTtsManager().speak("Sinyal " + member.getName() + " terputus. Posisi terakhir ditandai abu-abu.");
                }
            });
        }
    }

    private void handleTransitsUpdated(List<TransitPoint> transits) {
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getActiveRoomCode() == null) return;
        TransitPoint pending = null;
        vm.getApprovedTransitNames().clear();
        activeApprovedTransitPoints.clear();
        List<GeoPoint> approvedStops = new ArrayList<>();
        for (TransitPoint tp : transits) {
            if ("PENDING".equals(tp.getStatus())) pending = tp;
            if ("COMPLETED".equals(tp.getStatus()) && tp.getName() != null) {
                vm.recordVisitedTransitName(tp.getName());
            }
            if ("APPROVED".equals(tp.getStatus())) {
                if (tp.getName() != null) {
                    vm.recordVisitedTransitName(tp.getName());
                }
                if (tp.getId() != null && locallyArrivedTransitIds.contains(tp.getId())) {
                    continue;
                }
                activeApprovedTransitPoints.add(tp);
                approvedStops.add(new GeoPoint(tp.getLat(), tp.getLng()));
                if (tp.getName() != null && !vm.getApprovedTransitNames().contains(tp.getName())) {
                    vm.getApprovedTransitNames().add(tp.getName());
                }
            }
        }
        host.getMapHelper().updateTransitMarkers(activeApprovedTransitPoints);
        vm.setLatestPendingTransit(pending);
        if (host.getBinding().viewTransitPendingDot != null) {
            host.getBinding().viewTransitPendingDot.setVisibility(
                    vm.isHost() && pending != null ? View.VISIBLE : View.GONE);
        }
        androidx.fragment.app.Fragment roster = host.getActivity().getSupportFragmentManager()
                .findFragmentByTag("RiderRosterSheet");
        if (roster instanceof RiderRosterSheet) {
            ((RiderRosterSheet) roster).setTransitContext(vm.getConvoyMonitor().getSeparationThresholdMeters(),
                    pending, String.join(", ", vm.getApprovedTransitNames()));
        }
        if (vm.isHost() && pending != null && pending.getId() != null
                && !pending.getId().equals(vm.getLastNotifiedPendingTransitId())) {
            vm.setLastNotifiedPendingTransitId(pending.getId());
            String notif = "Permintaan singgah di " + pending.getName()
                    + " dari " + pending.getRequestedByName() + ". Buka tombol Singgah untuk menyetujui.";
            host.showQuickNotice(notif, 2600L);
            host.getTtsManager().speak(notif);
        }
        vm.getLatestApprovedTransits().clear();
        vm.getLatestApprovedTransits().addAll(approvedStops);
        host.drawCurrentRouteDebounced(approvedStops);
    }

    public void checkTransitStopArrival(double lat, double lng) {
        if (activeApprovedTransitPoints.isEmpty()) return;
        TransitPoint firstStop = activeApprovedTransitPoints.get(0);
        float dist = RoomCodeUtil.distanceMeters(lat, lng, firstStop.getLat(), firstStop.getLng());
        if (dist > 60f) return;

        if (firstStop.getId() != null) {
            locallyArrivedTransitIds.add(firstStop.getId());
        }
        activeApprovedTransitPoints.remove(0);

        List<GeoPoint> remainingStops = new ArrayList<>();
        for (TransitPoint tp : activeApprovedTransitPoints) {
            remainingStops.add(new GeoPoint(tp.getLat(), tp.getLng()));
        }
        ConvoyViewModel vm = host.getViewModel();
        vm.getLatestApprovedTransits().clear();
        vm.getLatestApprovedTransits().addAll(remainingStops);
        host.getMapHelper().updateTransitMarkers(activeApprovedTransitPoints);

        String room = vm.getActiveRoomCode();
        if (room != null && firstStop.getId() != null && (vm.isHost() || vm.isSimulationMode())) {
            if (vm.isSimulationMode()) {
                host.getDemoEngine().updateTransitStatus(firstStop.getId(), "COMPLETED");
            } else {
                host.getRoomManager().updateTransitStatus(room, firstStop.getId(), "COMPLETED");
            }
        }

        String stopName = firstStop.getName() != null ? firstStop.getName() : "titik singgah";
        String msg = "Tiba di " + stopName + ". Lanjut menuju tujuan utama.";
        host.showQuickNotice(msg, 2600L);
        host.getTtsManager().speak(msg);
        host.drawCurrentRoute(remainingStops);
    }

    private void handleIncomingBroadcast(String sender, String msg) {
        host.getViewModel().appendLog(sender + ": " + msg);
        if (msg != null && msg.startsWith("🎙")) {
            return; // audio diputar langsung oleh VoiceClipPlayer
        }
        if (sender != null && sender.contains("DARURAT")) {
            host.getTtsManager().speakUrgent(sender + ". " + msg);
        } else {
            host.getTtsManager().speak(sender + " mengatakan, " + msg);
        }
    }

    // ==================== TRANSIT, ROSTER, HAZARD, MENU ====================

    public void requestNearestTransitByCategory(String category) {
        ConvoyViewModel vm = host.getViewModel();
        final String targetRoom = vm.getActiveRoomCode();
        if (targetRoom == null) return;
        vm.setSearchLoading(true);
        final boolean hasRoute = !vm.getLastDrawnRoutePoints().isEmpty();
        final TransitPickerBottomSheet[] activeSheet = new TransitPickerBottomSheet[1];
        final boolean[] sheetShownOnce = {false};

        host.getRouteManager().findNearestPois(category, vm.getLastLat(), vm.getLastLng(),
                new RouteManager.PlaceListCallback() {
                    @Override
                    public void onPlacesFound(List<PlaceResult> places) {
                        vm.setSearchLoading(false);
                        if (host.isUiDestroyed() || !targetRoom.equals(vm.getActiveRoomCode())) return;
                        if (sheetShownOnce[0]) {
                            if (activeSheet[0] != null && activeSheet[0].isAdded()) {
                                activeSheet[0].updateNearestPlacesIfNotAlongRoute(places,
                                        "Diurutkan dari lokasi paling dekat dengan posisimu");
                            }
                            return;
                        }
                        androidx.fragment.app.FragmentManager fm = host.getActivity().getSupportFragmentManager();
                        if (fm.isStateSaved()) return;
                        sheetShownOnce[0] = true;
                        TransitPickerBottomSheet sheet = new TransitPickerBottomSheet();
                        activeSheet[0] = sheet;
                        sheet.setConfig(
                                "Pilih " + RouteManager.categoryDisplayLabel(category) + " Singgah",
                                places,
                                hasRoute,
                                chosen -> {
                                    String reply = RouteManager.categoryDisplayLabel(category) + " dipilih: "
                                            + chosen.getName() + ", jarak sekitar "
                                            + RoomCodeUtil.formatDistance(chosen.getDistanceMeters()) + ".";
                                    submitTransitPoint(targetRoom, chosen.getName(), category,
                                            chosen.getLat(), chosen.getLng(), reply);
                                },
                                alongRoute -> {
                                    if (alongRoute) {
                                        final boolean[] fellBack = {false};
                                        host.getRouteManager().findPoisAlongRoute(
                                                category, vm.getLastLat(), vm.getLastLng(),
                                                vm.getLastDrawnRoutePoints(),
                                                new RouteManager.PlaceListCallback() {
                                                    @Override
                                                    public void onFallbackToNearest() {
                                                        fellBack[0] = true;
                                                    }

                                                    @Override
                                                    public void onPlacesFound(List<PlaceResult> alongPlaces) {
                                                        if (sheet.isAdded()) {
                                                            boolean trueAlong = !fellBack[0];
                                                            sheet.updatePlaces(alongPlaces,
                                                                    trueAlong
                                                                            ? "Opsi singgah sejalur di depan rute aktif (tanpa putar balik)"
                                                                            : "Tidak ada di jalur sempit — menampilkan terdekat",
                                                                    trueAlong);
                                                        }
                                                    }

                                                    @Override
                                                    public void onError(String message) {
                                                        if (sheet.isAdded()) {
                                                            sheet.setLoading(false);
                                                            host.showQuickNotice(message);
                                                        }
                                                    }
                                                });
                                    } else {
                                        host.getRouteManager().findNearestPois(
                                                category, vm.getLastLat(), vm.getLastLng(),
                                                new RouteManager.PlaceListCallback() {
                                                    @Override
                                                    public void onPlacesFound(List<PlaceResult> nearestPlaces) {
                                                        if (sheet.isAdded()) {
                                                            sheet.updatePlaces(nearestPlaces,
                                                                    "Diurutkan dari lokasi paling dekat dengan posisimu",
                                                                    false);
                                                        }
                                                    }

                                                    @Override
                                                    public void onError(String message) {
                                                        if (sheet.isAdded()) {
                                                            sheet.setLoading(false);
                                                            host.showQuickNotice(message);
                                                        }
                                                    }
                                                });
                                    }
                                });
                        sheet.show(fm, "TransitPickerSheet");
                    }

                    @Override
                    public void onError(String message) {
                        vm.setSearchLoading(false);
                        if (host.isUiDestroyed()) return;
                        host.showQuickNotice(message);
                    }
                });
    }

    private void submitTransitPoint(String targetRoom, String placeName, String category,
                                    double lat, double lng, @Nullable String customReply) {
        ConvoyViewModel vm = host.getViewModel();
        if (host.isUiDestroyed() || targetRoom == null || !targetRoom.equals(vm.getActiveRoomCode())) return;
        String uid = host.getCurrentUid() != null ? host.getCurrentUid() : "anon";
        String uname = host.getCurrentDisplayName();
        String initialStatus = vm.isHost() ? "APPROVED" : "PENDING";

        TransitPoint tp = new TransitPoint(null, placeName, category,
                lat, lng, uid, uname, initialStatus, System.currentTimeMillis());
        if (vm.isSimulationMode()) host.getDemoEngine().addTransit(tp);
        else host.getRoomManager().requestTransit(targetRoom, tp);
        host.getMapHelper().centerTo(lat, lng);

        if (vm.isHost()) {
            String msg = "Rombongan akan singgah di " + placeName + ". Rute diperbarui.";
            if (vm.isSimulationMode()) host.getDemoEngine().sendBroadcast("Host", msg);
            else host.getRoomManager().sendBroadcast(targetRoom, "Host", msg);
            host.showQuickNotice("Singgah ditambahkan: " + placeName, 2600L);
        } else {
            String info = customReply != null ? customReply : ("Usulan singgah di " + placeName + " dikirim ke Host.");
            host.getTtsManager().speak(info);
            host.showQuickNotice("Usulan singgah dikirim ke Host: " + placeName, 2600L);
        }
    }

    public void openRiderRosterSheet() {
        ConvoyViewModel vm = host.getViewModel();
        List<Member> members = vm.getLatestMembers();
        if (members.isEmpty()) return;
        String myUid = host.getCurrentUid();
        Member hostMember = vm.findHostMember(members, myUid);
        List<Member> sorted = sortMembersByDistanceFrom(members, hostMember);

        RiderRosterSheet sheet = new RiderRosterSheet();
        sheet.setTransitContext(
                vm.getConvoyMonitor().getSeparationThresholdMeters(),
                vm.getLatestPendingTransit(),
                String.join(", ", vm.getApprovedTransitNames())
        );
        sheet.setConfig(sorted, hostMember, vm.getSweeperUid(), myUid, vm.isHost(),
                new RiderRosterSheet.RosterActionListener() {
                    @Override
                    public void onFocusMember(Member member) {
                        host.getMapHelper().centerToWithZoom(member.getLat(), member.getLng(), 17.0);
                    }

                    @Override
                    public void onCatchUpMember(Member member) {
                        host.startCatchUpRouteTo(member);
                    }

                    @Override
                    public void onAssignSweeper(Member member) {
                        if (!vm.isHost() || vm.getActiveRoomCode() == null) return;
                        if (vm.isSimulationMode()) {
                            host.getDemoEngine().assignSweeper(member.getUid());
                            host.getDemoEngine().sendBroadcast("Host",
                                    member.getName() + " ditunjuk sebagai Sweeper penjaga belakang.");
                        } else {
                            host.getRoomManager().setSweeper(vm.getActiveRoomCode(), member.getUid());
                            host.getRoomManager().sendBroadcast(vm.getActiveRoomCode(), "Host",
                                    member.getName() + " ditunjuk sebagai Sweeper penjaga belakang.");
                        }
                    }

                    @Override
                    public void onTransitDecision(TransitPoint point, boolean approved) {
                        handleHostTransitDecision(point, approved);
                    }

                    @Override
                    public void onOpenTransitSheet() {
                        openTransitBottomSheet();
                    }
                });
        sheet.show(host.getActivity().getSupportFragmentManager(), "RiderRosterSheet");
    }

    private void openTransitBottomSheet() {
        ConvoyViewModel vm = host.getViewModel();
        final String targetRoom = vm.getActiveRoomCode();
        if (targetRoom == null) return;
        final boolean hasRoute = !vm.getLastDrawnRoutePoints().isEmpty();
        TransitBottomSheet sheet = new TransitBottomSheet();
        String activeSummary = String.join(", ", vm.getApprovedTransitNames());
        sheet.setConfig(vm.isHost(), hasRoute, vm.getLatestPendingTransit(), activeSummary,
                new TransitBottomSheet.TransitActionListener() {
                    private int latestSearch;

                    @Override
                    public void onFetchCandidates(String category, boolean alongRoute) {
                        int search = ++latestSearch;
                        final boolean[] fellBack = {false};
                        RouteManager.PlaceListCallback cb = new RouteManager.PlaceListCallback() {
                            @Override
                            public void onFallbackToNearest() {
                                fellBack[0] = true;
                            }

                            @Override
                            public void onPlacesFound(List<PlaceResult> places) {
                                if (search == latestSearch && sheet.isAdded()) {
                                    sheet.updateCategoryCandidates(places, alongRoute && !fellBack[0]);
                                }
                            }

                            @Override
                            public void onError(String message) {
                                if (search == latestSearch && sheet.isAdded()) sheet.showCandidateError(message);
                            }
                        };
                        if (alongRoute && !vm.getLastDrawnRoutePoints().isEmpty()) {
                            host.getRouteManager().findPoisAlongRoute(
                                    category, vm.getLastLat(), vm.getLastLng(),
                                    vm.getLastDrawnRoutePoints(), cb);
                        } else {
                            host.getRouteManager().findNearestPois(
                                    category, vm.getLastLat(), vm.getLastLng(), cb);
                        }
                    }

                    @Override
                    public void onPlaceSelected(PlaceResult place, String category) {
                        String reply = RouteManager.categoryDisplayLabel(category) + " dipilih: "
                                + place.getName() + ", jarak sekitar "
                                + RoomCodeUtil.formatDistance(place.getDistanceMeters()) + ".";
                        submitTransitPoint(targetRoom, place.getName(), category,
                                place.getLat(), place.getLng(), reply);
                    }

                    @Override
                    public void onCustomPlaceRequested(String query) {
                        int search = ++latestSearch;
                        host.getRouteManager().searchPlaces(query, vm.getLastLat(), vm.getLastLng(),
                                new RouteManager.PlaceListCallback() {
                                    @Override
                                    public void onPlacesFound(List<PlaceResult> places) {
                                        if (search == latestSearch && sheet.isAdded()) sheet.updateCustomCandidates(places);
                                    }

                                    @Override
                                    public void onError(String message) {
                                        if (search == latestSearch && sheet.isAdded()) sheet.showCandidateError(message);
                                    }
                                });
                    }

                    @Override
                    public void onHostDecision(TransitPoint point, boolean approved) {
                        handleHostTransitDecision(point, approved);
                    }

                    @Override
                    public void onClearTransitsRequested() {
                        String room = vm.getActiveRoomCode();
                        if (room == null || !vm.isHost()) return;
                        if (vm.isSimulationMode()) {
                            host.getDemoEngine().clearTransits();
                            host.getDemoEngine().sendBroadcast("Host", "Titik singgah dihapus. Lanjut ke tujuan utama.");
                        } else {
                            host.getRoomManager().clearTransits(room);
                            host.getRoomManager().sendBroadcast(room, "Host", "Titik singgah dihapus. Lanjut ke tujuan utama.");
                        }
                    }
                });
        sheet.show(host.getActivity().getSupportFragmentManager(), "TransitSheet");
    }

    private void showQuickMessageDialog() {
        QuickMessageBottomSheet sheet = new QuickMessageBottomSheet();
        sheet.setListener(this::sendQuickPresetMessage);
        sheet.show(host.getActivity().getSupportFragmentManager(), "QuickMessageSheet");
    }

    private void sendQuickPresetMessage(String text) {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null) return;
        String uname = host.getCurrentDisplayName();
        if (vm.isSimulationMode()) host.getDemoEngine().sendBroadcast(uname, text);
        else host.getRoomManager().sendBroadcast(room, uname, text);
    }

    private void showHazardDialog() {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null) return;
        final double reportLat = vm.getLastLat();
        final double reportLng = vm.getLastLng();
        final long reportTime = System.currentTimeMillis();

        HazardReportBottomSheet sheet = new HazardReportBottomSheet();
        sheet.setListener(new HazardReportBottomSheet.HazardSelectListener() {
            @Override
            public void onHazardSelected(String hazardType) {
                String uname = host.getCurrentDisplayName();
                Hazard hazard = new Hazard(null, hazardType, reportLat, reportLng,
                        uname, host.getCurrentUid(), reportTime);
                String msg = "Hati-hati rombongan belakang, ditandai " + hazardType + " di lokasi saya!";
                if (vm.isSimulationMode()) {
                    host.getDemoEngine().addHazard(hazard);
                    host.getDemoEngine().sendBroadcast(uname, msg);
                } else {
                    host.getRoomManager().reportHazard(room, hazard);
                    host.getRoomManager().sendBroadcast(room, uname, msg);
                }
                host.getMapHelper().centerTo(reportLat, reportLng);
                host.showQuickNotice("Penanda " + hazardType + " dipasang di peta!");
            }

            @Override
            public void onQuickMessageSelected(String message) {
                sendQuickPresetMessage(message);
                host.showQuickNotice("Pesan cepat dikirim ke rombongan!");
            }
        });
        sheet.show(host.getActivity().getSupportFragmentManager(), "HazardReportSheet");
    }

    private void handleHostTransitDecision(TransitPoint point, boolean approved) {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null || !vm.isHost() || point == null) return;
        String status = approved ? "APPROVED" : "REJECTED";
        String msg = approved
                ? "Rombongan disetujui singgah di " + point.getName() + ". Rute diperbarui."
                : "Usulan singgah di " + point.getName() + " ditolak.";
        if (vm.isSimulationMode()) {
            host.getDemoEngine().updateTransitStatus(point.getId(), status);
            host.getDemoEngine().sendBroadcast("Host", msg);
        } else {
            host.getRoomManager().updateTransitStatus(room, point.getId(), status);
            host.getRoomManager().sendBroadcast(room, "Host", msg);
        }
        if (approved) host.getMapHelper().centerTo(point.getLat(), point.getLng());
    }

    private void showConvoyMoreMenu() {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null) return;
        boolean isFocus = Boolean.TRUE.equals(vm.getDrivingModeActive().getValue());
        ConvoyMenuBottomSheet sheet = new ConvoyMenuBottomSheet();
        sheet.setConfig(room, vm.getLatestMembers().size(), vm.isHost(),
                vm.isSimulationMode(), isFocus, !vm.getLatestApprovedTransits().isEmpty(),
                new ConvoyMenuBottomSheet.ConvoyMenuListener() {
                    @Override public void onToggleFocusMode() { vm.toggleManualDrivingMode(); }
                    @Override public void onOpenRoster() { openRiderRosterSheet(); }
                    @Override public void onShareRoom() { shareRoomInvitation(); }
                    @Override public void onResumeMainDestination() {
                        if (vm.isSimulationMode()) {
                            host.getDemoEngine().clearTransits();
                            host.getDemoEngine().sendBroadcast("Host", "Istirahat selesai. Lanjut ke tujuan utama.");
                        } else {
                            host.getRoomManager().clearTransits(room);
                            host.getRoomManager().sendBroadcast(room, "Host", "Istirahat selesai. Lanjut ke tujuan utama.");
                        }
                    }
                    @Override public void onEndOrLeave() { confirmLeaveOrEndConvoy(); }
                });
        sheet.show(host.getActivity().getSupportFragmentManager(), "ConvoyMenuSheet");
    }

    private void copyRoomCodeToClipboard() {
        String code = host.getViewModel().getActiveRoomCode();
        if (code == null) return;
        ClipboardManager cm = (ClipboardManager) host.getActivity().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Kode KoncoDalan", code));
            host.showQuickNotice("Kode room " + code + " disalin!");
        }
    }

    private void shareRoomInvitation() {
        ConvoyViewModel vm = host.getViewModel();
        String code = vm.getActiveRoomCode();
        if (code == null || vm.isSimulationMode()) return;
        String dest = vm.hasDestination() ? vm.getDestName() : "tujuan bersama";
        String shareText = "Gabung konvoi KoncoDalan ke " + dest
                + "!\nKode Room: " + code
                + "\nKlik tautan: " + Constants.APP_LINK_BASE_URL + code
                + "\nAtau: " + Constants.DEEP_LINK_SCHEME + "://" + Constants.DEEP_LINK_HOST + "?code=" + code;
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareText);
        host.getActivity().startActivity(Intent.createChooser(sendIntent, "Bagikan Undangan Konvoi"));
    }

    // ==================== TAKEOVER & EXIT ====================

    public void confirmTakeoverHost() {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        String uid = host.getCurrentUid();
        if (room == null || uid == null || vm.isSimulationMode()) return;
        dismissActiveConfirmDialog();
        activeConfirmDialog = new MaterialAlertDialogBuilder(host.getActivity())
                .setTitle("Ambil Alih Peran Host?")
                .setMessage("Host asli terputus lebih dari 2 menit. Kamu dapat mengambil alih kontrol rute & akhiri konvoi.")
                .setPositiveButton("Ambil Alih Host", (d, w) ->
                        host.getRoomManager().claimHostRole(room, uid, new FirebaseRoomManager.RoomCallback() {
                            @Override
                            public void onSuccess(String code) {
                                if (host.isUiDestroyed()) return;
                                host.getRoomManager().sendBroadcast(room, host.getCurrentDisplayName(),
                                        "Saya mengambil alih peran Host karena Host sebelumnya terputus.");
                            }

                            @Override
                            public void onError(String message) {
                                if (host.isUiDestroyed()) return;
                                host.showQuickNotice(message, 2600L);
                            }
                        }))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    public void confirmLeaveOrEndConvoy() {
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        if (room == null) return;
        dismissActiveConfirmDialog();
        if (vm.isSimulationMode()) {
            activeConfirmDialog = new MaterialAlertDialogBuilder(host.getActivity())
                    .setTitle("Keluar dari Lab Simulasi?")
                    .setMessage("Sandbox offline akan dihentikan dan kamu kembali ke peta utama.")
                    .setPositiveButton("Keluar Simulasi", (d, w) -> exitConvoyOrDemo(false))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
            return;
        }
        if (vm.isHost()) {
            activeConfirmDialog = new MaterialAlertDialogBuilder(host.getActivity())
                    .setTitle("Akhiri Konvoi?")
                    .setMessage("Mengakhiri konvoi akan menutup room " + room + " untuk seluruh rombongan dan menyimpan riwayat.")
                    .setPositiveButton("Akhiri untuk Semua", (d, w) -> {
                        host.getRoomManager().sendBroadcast(room, "Host", "Konvoi telah diakhiri oleh Host.");
                        host.getRoomManager().finishAndCleanupRoom(room);
                    })
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
        } else {
            boolean eligiblePartialSave = vm.getElapsedTripMinutes() >= 1L;
            MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(host.getActivity())
                    .setTitle("Keluar dari Room?")
                    .setMessage("Kamu akan keluar dari room " + room + " dan kembali ke peta utama.");
            if (eligiblePartialSave) {
                b.setPositiveButton("Keluar & Simpan Riwayat", (d, w) -> exitConvoyOrDemo(true));
                b.setNeutralButton("Keluar Tanpa Simpan", (d, w) -> exitConvoyOrDemo(false));
            } else {
                b.setPositiveButton("Keluar Room", (d, w) -> exitConvoyOrDemo(false));
            }
            activeConfirmDialog = b.setNegativeButton("Tetap di Konvoi", null).show();
        }
    }

    public void onDestroy() {
        dismissActiveConfirmDialog();
    }

    private void dismissActiveConfirmDialog() {
        if (activeConfirmDialog != null && activeConfirmDialog.isShowing()) {
            activeConfirmDialog.dismiss();
        }
        activeConfirmDialog = null;
    }

    public void exitConvoyOrDemo(boolean saveHistory) {
        ConvoyViewModel vm = host.getViewModel();
        String endedRoomCode = vm.getActiveRoomCode();
        if (endedRoomCode == null) return;
        boolean wasSim = vm.isSimulationMode();

        TripHistoryEntity savedSummary = null;
        if (saveHistory && !wasSim) {
            savedSummary = vm.buildTripHistoryEntity(endedRoomCode);
            savedSummary.vehicleType = host.getCurrentVehicleType();
            savedSummary.hazardCount = vm.getLatestHazards().size();
            String myUid = host.getCurrentUid();
            if (vm.isHost()) {
                savedSummary.role = "HOST";
            } else if (myUid != null && myUid.equals(vm.getSweeperUid())) {
                savedSummary.role = "SWEEPER";
            } else {
                savedSummary.role = "MEMBER";
            }
            final TripHistoryEntity toInsert = savedSummary;
            AppDatabase.databaseWriteExecutor.execute(() -> {
                long newId = AppDatabase.getInstance(host.getActivity()).tripHistoryDao().insert(toInsert);
                toInsert.id = (int) newId;
            });
        }

        if (wasSim) {
            host.getDemoEngine().stopSandbox();
        } else {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u != null) host.getRoomManager().leaveRoom(endedRoomCode, u.getUid());
            host.getRoomManager().detachAllListeners();
        }
        host.getPrefsManager().clearPendingSos();


        Intent stopSvc = new Intent(host.getActivity(), ConvoyForegroundService.class);
        host.getActivity().stopService(stopSvc);
        ConvoyServiceBus.reset();

        vm.clearSession();
        host.resetTurnTracker();
        host.setHostOfflineBannerActive(false);
        host.resetSosObservedFlags();
        host.dismissSosDialogSafely();
        host.getMapHelper().clearConvoyMarkers();
        host.getMapHelper().setSweeperUid(null);
        ActivityMainBinding binding = host.getBinding();
        binding.tvLogChat.setText("");
        binding.cardLogChat.setVisibility(View.GONE);
        binding.tvGapMeter.setText(binding.cockpitShortcuts == null ? "Menunggu anggota…" : "0");
        binding.cardGapMeter.setCardBackgroundColor(
                androidx.core.content.ContextCompat.getColor(host.getActivity(), R.color.cockpit_pill_bg));
        if (binding.cardLaggingAction != null) {
            binding.cardLaggingAction.setVisibility(View.GONE);
        }
        if (binding.viewTransitPendingDot != null) {
            binding.viewTransitPendingDot.setVisibility(View.GONE);
        }
        host.applySosButtonVisual(false);
        host.updateTelemetryPill();

        host.showQuickNotice(wasSim ? "Lab Simulasi selesai"
                : (saveHistory ? "Konvoi berakhir & riwayat disimpan" : "Keluar dari room"));

        if (savedSummary != null) {
            showTouringSummaryCard(savedSummary);
        }
    }

    private void showTouringSummaryCard(TripHistoryEntity trip) {
        View view = host.getActivity().getLayoutInflater().inflate(R.layout.dialog_trip_summary, null);
        TextView tvBadge = view.findViewById(R.id.tvSummaryBadge);
        TextView tvDetails = view.findViewById(R.id.tvSummaryDetails);

        String badgeText = (trip.sosCount == 0)
                ? "Zero Accident (0 Insiden SOS)"
                : "Tercatat " + trip.sosCount + " Insiden SOS";
        tvBadge.setText(badgeText);

        String transits = (trip.transitSummary != null && !trip.transitSummary.isEmpty())
                ? trip.transitSummary : "Langsung tanpa transit";
        String detailText = String.format(Locale.getDefault(),
                "Room: %s\nTujuan: %s\nJarak Tempuh Aktual: %.1f km\nDurasi: %d menit\nKecepatan Rata-rata / Maks: %d / %d km/j\nJumlah Rider: %d orang\nTitik Singgah: %s",
                trip.roomCode, trip.destinationName, trip.totalDistanceKm,
                trip.durationMinutes, Math.round(trip.avgSpeedKmh), Math.round(trip.maxSpeedKmh),
                trip.memberCount, transits);
        tvDetails.setText(detailText);

        dismissActiveConfirmDialog();
        AlertDialog dialog = new MaterialAlertDialogBuilder(host.getActivity()).setView(view).create();
        activeConfirmDialog = dialog;
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        view.findViewById(R.id.btnShareSummary).setOnClickListener(v -> {
            dialog.dismiss();
            TripDebriefBottomSheet sheet = new TripDebriefBottomSheet();
            sheet.setTrip(trip);
            sheet.show(host.getActivity().getSupportFragmentManager(), "TripDebriefSheet");
        });
        view.findViewById(R.id.btnCloseSummary).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private static List<Member> sortMembersByDistanceFrom(List<Member> members, Member anchor) {
        List<Member> sorted = new ArrayList<>(members);
        if (anchor != null) {
            sorted.sort((a, b) -> Integer.compare(
                    distanceBetweenMembers(anchor, a),
                    distanceBetweenMembers(anchor, b)));
        }
        return sorted;
    }

    private static int distanceBetweenMembers(Member a, Member b) {
        if (a == null || b == null) return 0;
        float[] d = new float[1];
        Location.distanceBetween(a.getLat(), a.getLng(), b.getLat(), b.getLng(), d);
        return Math.round(d[0]);
    }
}
