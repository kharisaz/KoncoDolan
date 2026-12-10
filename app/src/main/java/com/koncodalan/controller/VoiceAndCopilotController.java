package com.koncodalan.controller;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.location.Location;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.JsonObject;
import com.koncodalan.R;
import com.koncodalan.data.remote.RetrofitClient;
import com.koncodalan.databinding.ActivityMainBinding;
import com.koncodalan.map.RouteManager;
import com.koncodalan.model.AiResponse;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.ui.AiCopilotBottomSheet;
import com.koncodalan.ui.ConvoyBriefingBottomSheet;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import com.koncodalan.util.TripDebriefCalculator;
import com.koncodalan.viewmodel.ConvoyViewModel;
import com.koncodalan.voice.LocalVoiceRouter;
import com.koncodalan.voice.VoiceClipPlayer;
import com.koncodalan.voice.VoiceClipRecorder;
import com.koncodalan.voice.VoicePttHelper;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Mengelola seluruh komunikasi suara & AI Co-Pilot:
 * - Push-to-Talk (SpeechRecognizer) + jalur cepat lokal 0 ms (LocalVoiceRouter)
 * - Walkie-Talkie klip audio langsung antar anggota (AMR_NB <= 6 detik)
 * - Pemicu hands-free lewat tombol headset/interkom Bluetooth
 * - AI Co-Pilot endpoint + fallback offline
 * - Briefing Pra-Perjalanan di Lobi
 */
public class VoiceAndCopilotController {

    private interface TokenCallback {
        void onTokenReady(String bearerHeaderOrNull);
    }

    private final MainUiHost host;
    private VoicePttHelper voicePttHelper;
    private VoiceClipRecorder voiceClipRecorder;
    private VoiceClipPlayer voiceClipPlayer;
    private long pttDownTimeMs = 0L;
    private boolean headsetPttActive = false;
    private String lastAiPromptText;
    private AiResponse lastAiResponse;
    private String lastAiPoiMeta;
    private boolean lastAiTransitSubmitted = false;

    public VoiceAndCopilotController(MainUiHost host) {
        this.host = host;
    }

    public void init() {
        voiceClipRecorder = new VoiceClipRecorder(host.getActivity());
        voiceClipPlayer = new VoiceClipPlayer(host.getActivity());
        voicePttHelper = new VoicePttHelper(host.getActivity(), new VoicePttHelper.VoiceCallback() {
            @Override
            public void onResult(String spokenText) {
                headsetPttActive = false;
                host.showQuickNotice("Suara: " + spokenText);
                sendToAiCopilot(spokenText);
            }

            @Override
            public void onError(String errorMsg, boolean suggestTextFallback) {
                headsetPttActive = false;
                host.showQuickNotice(errorMsg);
                if (suggestTextFallback) showAiTextFallbackDialog();
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    public void wireViews() {
        ActivityMainBinding binding = host.getBinding();
        if (binding.btnSearchMic != null) {
            binding.btnSearchMic.setOnClickListener(v -> showAiTextFallbackDialog());
        }

        // PTT utama di cockpit (tahan = AI Co-Pilot suara, ketuk cepat = teks Co-Pilot)
        wirePttButton(binding.btnPtt, false);
        if (binding.btnFocusPtt != null) {
            wirePttButton(binding.btnFocusPtt, true);
        }
        // Walkie-Talkie audio langsung antar rider (jika tersedia di layout)
        if (binding.btnWalkieTalkie != null) {
            wireWalkieTalkieButton(binding.btnWalkieTalkie);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void wirePttButton(View button, boolean isFocusButton) {
        ActivityMainBinding binding = host.getBinding();
        button.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                pttDownTimeMs = System.currentTimeMillis();
                if (!voicePttHelper.isAvailable()) {
                    // Tunggu ACTION_UP agar tidak membuka 2 sheet bertumpuk
                    return true;
                }
                if (ContextCompat.checkSelfPermission(host.getActivity(), Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    host.requestAudioPermission();
                    return true;
                }
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(100).start();
                if (!isFocusButton) {
                    if (binding.tvPttLabel != null) {
                        binding.tvPttLabel.setText(R.string.ptt_listening_short);
                    } else {
                        binding.btnPtt.setText(R.string.btn_ptt_listening);
                    }
                } else if (binding.btnFocusPtt != null) {
                    binding.btnFocusPtt.setText(R.string.btn_ptt_listening);
                }
                v.setBackgroundTintList(ContextCompat.getColorStateList(host.getActivity(), R.color.status_ok));
                voicePttHelper.startListening();
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                if (!isFocusButton) {
                    if (binding.tvPttLabel != null) {
                        binding.tvPttLabel.setText(R.string.cockpit_copilot);
                    } else {
                        binding.btnPtt.setText(R.string.btn_ptt_hold);
                    }
                } else if (binding.btnFocusPtt != null) {
                    binding.btnFocusPtt.setText(R.string.btn_ptt_hold);
                }
                v.setBackgroundTintList(ContextCompat.getColorStateList(host.getActivity(), R.color.primary));
                long heldMs = System.currentTimeMillis() - pttDownTimeMs;
                boolean isShortTapOrCancel = (event.getAction() == MotionEvent.ACTION_CANCEL) || heldMs < 450;
                if (voicePttHelper.isAvailable()
                        && ContextCompat.checkSelfPermission(host.getActivity(), Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    if (isShortTapOrCancel) {
                        voicePttHelper.cancelListening();
                    } else {
                        voicePttHelper.stopListening();
                    }
                }
                if (event.getAction() == MotionEvent.ACTION_UP
                        && (!voicePttHelper.isAvailable() || heldMs < 450)) {
                    showAiTextFallbackDialog();
                }
                return true;
            }
            return false;
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void wireWalkieTalkieButton(View button) {
        button.setOnTouchListener((v, event) -> {
            String room = host.getViewModel().getActiveRoomCode();
            if (room == null) return false;
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (ContextCompat.checkSelfPermission(host.getActivity(), Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    host.requestAudioPermission();
                    return true;
                }
                if (voiceClipRecorder.start()) {
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(100).start();
                    v.setBackgroundTintList(ContextCompat.getColorStateList(host.getActivity(), R.color.status_ok));
                    host.showQuickNotice("Merekam Walkie-Talkie (maks 6 detik)…", 6000L);
                }
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                v.setBackgroundTintList(ContextCompat.getColorStateList(host.getActivity(), R.color.accent_container));
                if (event.getAction() == MotionEvent.ACTION_CANCEL) {
                    voiceClipRecorder.cancel();
                    return true;
                }
                VoiceClipRecorder.EncodedClip clip = voiceClipRecorder.stopAndEncode();
                if (clip == null) {
                    host.showQuickNotice("Tahan tombol Walkie-Talkie minimal 0.5 detik untuk merekam.");
                    return true;
                }
                String uname = host.getCurrentDisplayName();
                if (host.getViewModel().isSimulationMode()) {
                    host.getDemoEngine().sendBroadcast(uname, "🎙 Pesan suara (" + (clip.durationMs / 1000.0) + " dtk)");
                    playIncomingVoiceClip(uname, clip.audioBase64);
                } else {
                    host.getRoomManager().sendVoiceClip(room, uname, clip.audioBase64, clip.durationMs);
                }
                host.showQuickNotice("Klip suara dikirim ke rombongan!");
                return true;
            }
            return false;
        });
    }

    public void playIncomingVoiceClip(String senderName, String audioBase64) {
        host.showQuickNotice("🎙 Walkie-Talkie dari " + senderName, 2400L);
        voiceClipPlayer.enqueue(audioBase64);
    }

    /**
     * Dukungan hands-free tombol headset / interkom helm Bluetooth saat mode konvoi aktif.
     */
    public boolean handleHardwareKeyDown(int keyCode) {
        ConvoyViewModel vm = host.getViewModel();
        if (vm.getActiveRoomCode() == null || !Constants.ROOM_ACTIVE.equals(vm.getCurrentRoomStatus())) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (ContextCompat.checkSelfPermission(host.getActivity(), Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                host.requestAudioPermission();
                return true;
            }
            if (!headsetPttActive && voicePttHelper.isAvailable()) {
                headsetPttActive = true;
                host.getTtsManager().speak("Silakan bicara.");
                host.showQuickNotice("Hands-Free PTT aktif — bicara sekarang…");
                voicePttHelper.startListening();
            } else if (headsetPttActive) {
                headsetPttActive = false;
                voicePttHelper.stopListening();
            }
            return true;
        }
        return false;
    }

    public void showAiTextFallbackDialog() {
        if (host.isUiDestroyed()) return;
        androidx.fragment.app.FragmentManager fm = host.getActivity().getSupportFragmentManager();
        if (fm.isStateSaved() || fm.findFragmentByTag("AiCopilotSheet") != null) return;
        AiCopilotBottomSheet sheet = new AiCopilotBottomSheet();
        sheet.setLastExchange(lastAiPromptText, lastAiResponse, lastAiPoiMeta,
                host.getViewModel().isHost(), lastAiTransitSubmitted);
        sheet.setListener(new AiCopilotBottomSheet.AiPromptListener() {
            @Override
            public void onPromptSubmitted(String prompt) {
                sendToAiCopilot(prompt);
            }

            @Override
            public void onVoiceMicClicked() {
                startVoicePttFromSheet();
            }

            @Override
            public void onProposeSuggestedTransit(AiResponse ai) {
                proposeSuggestedTransitFromAi(ai);
            }
        });
        sheet.show(fm, "AiCopilotSheet");
    }

    private void startVoicePttFromSheet() {
        if (voicePttHelper == null || !voicePttHelper.isAvailable()) {
            host.showQuickNotice("Pengenalan suara tidak tersedia di perangkat ini.");
            return;
        }
        if (ContextCompat.checkSelfPermission(host.getActivity(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            host.requestAudioPermission();
            return;
        }
        host.showQuickNotice("Mendengarkan perintah suara…", 3500L);
        voicePttHelper.startListening();
    }

    private void proposeSuggestedTransitFromAi(AiResponse ai) {
        if (ai == null || ai.getSuggestedLat() == 0.0) return;
        if (lastAiTransitSubmitted) {
            host.showQuickNotice("Titik singgah ini sudah diajukan.");
            return;
        }
        ConvoyViewModel vm = host.getViewModel();
        String room = vm.getActiveRoomCode();
        String cat = (ai.getCategory() != null && !ai.getCategory().isEmpty()) ? ai.getCategory() : "SPBU";
        if (room != null) {
            lastAiTransitSubmitted = true;
            String uid = host.getCurrentUid() != null ? host.getCurrentUid() : "anon";
            String uname = host.getCurrentDisplayName();
            TransitPoint tp = new TransitPoint(null, ai.getSuggestedName(), cat,
                    ai.getSuggestedLat(), ai.getSuggestedLng(),
                    uid, uname, vm.isHost() ? "APPROVED" : "PENDING",
                    System.currentTimeMillis());
            if (vm.isSimulationMode()) host.getDemoEngine().addTransit(tp);
            else host.getRoomManager().requestTransit(room, tp);
            host.showQuickNotice(vm.isHost()
                    ? "Titik singgah " + ai.getSuggestedName() + " ditambahkan"
                    : "Mengajukan " + ai.getSuggestedName() + " ke Host");
        } else {
            host.searchNearestSoloPoi(cat);
        }
    }

    private void recordAiExchange(String prompt, AiResponse ai, double userLat, double userLng, boolean transitAlreadySubmitted) {
        this.lastAiPromptText = prompt;
        this.lastAiResponse = ai;
        this.lastAiTransitSubmitted = transitAlreadySubmitted;
        if (ai != null && "SUGGEST_TRANSIT".equals(ai.getActionType()) && ai.getSuggestedLat() != 0.0) {
            float[] dist = new float[1];
            Location.distanceBetween(userLat, userLng, ai.getSuggestedLat(), ai.getSuggestedLng(), dist);
            int extraMin = Math.max(1, Math.round(dist[0] / 750f));
            this.lastAiPoiMeta = RoomCodeUtil.formatDistance(Math.round(dist[0]))
                    + " · +" + extraMin + " mnt · Sejalur";
        } else {
            this.lastAiPoiMeta = null;
        }
    }

    public void sendToAiCopilot(String spokenText) {
        ConvoyViewModel vm = host.getViewModel();
        final double snapLat = vm.getLastLat();
        final double snapLng = vm.getLastLng();
        final String targetRoom = vm.getActiveRoomCode();
        final boolean wasSim = vm.isSimulationMode();

        LocalVoiceRouter.Decision localDecision = LocalVoiceRouter.route(spokenText);
        if (localDecision.action == LocalVoiceRouter.Action.FIND_POI) {
            String reply = "Mencari " + RouteManager.categoryDisplayLabel(localDecision.category) + " terdekat.";
            AiResponse localAi = new AiResponse();
            localAi.setReplyText(reply);
            localAi.setActionType("NONE");
            recordAiExchange(spokenText, localAi, snapLat, snapLng, false);
            host.getTtsManager().speak(reply);
            if (targetRoom != null) host.requestNearestTransitByCategory(localDecision.category);
            else host.searchNearestSoloPoi(localDecision.category);
            return;
        }
        if (localDecision.action == LocalVoiceRouter.Action.REPORT_HAZARD) {
            if (targetRoom != null && targetRoom.equals(vm.getActiveRoomCode())) {
                String uname = host.getCurrentDisplayName();
                Hazard h = new Hazard(null, localDecision.category, snapLat, snapLng,
                        uname, host.getCurrentUid(), System.currentTimeMillis());
                if (wasSim) host.getDemoEngine().addHazard(h);
                else host.getRoomManager().reportHazard(targetRoom, h);
                String warn = "Info " + uname + ": hati-hati ada "
                        + localDecision.category.toLowerCase(Locale.ROOT) + " di depan.";
                if (wasSim) host.getDemoEngine().sendBroadcast(uname, warn);
                else host.getRoomManager().sendBroadcast(targetRoom, uname, warn);
                AiResponse localAi = new AiResponse();
                localAi.setReplyText("Penanda " + localDecision.category + " sudah dipasang dan disiarkan ke rombongan.");
                localAi.setActionType("ALERT_GROUP");
                recordAiExchange(spokenText, localAi, snapLat, snapLng, false);
                host.showQuickNotice("Penanda " + localDecision.category + " dipasang");
            } else {
                host.showQuickNotice("Lapor hambatan hanya tersedia saat mode Konvoi aktif.");
            }
            return;
        }
        if (localDecision.action == LocalVoiceRouter.Action.STATUS_BRIEFING) {
            String summary = buildShortVoiceBriefing();
            AiResponse localAi = new AiResponse();
            localAi.setReplyText(summary);
            localAi.setActionType("NONE");
            recordAiExchange(spokenText, localAi, snapLat, snapLng, false);
            host.getTtsManager().speak(summary);
            host.showQuickNotice(summary, 2600L);
            return;
        }

        Map<String, Object> body = new HashMap<>();
        body.put("prompt", spokenText);
        body.put("lat", snapLat);
        body.put("lng", snapLng);
        body.put("room_code", targetRoom);
        body.put("convoy_context", buildConvoyContextSummary());

        vm.setAiLoading(true);
        fetchAuthHeader(authHeader -> RetrofitClient.getAiService().askCopilot(authHeader, body)
                .enqueue(new Callback<AiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<AiResponse> call, @NonNull Response<AiResponse> response) {
                        vm.setAiLoading(false);
                        if (host.isUiDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            AiResponse ai = response.body();
                            boolean autoSubmittedTransit = false;
                            if (targetRoom != null && targetRoom.equals(vm.getActiveRoomCode())) {
                                String uid = host.getCurrentUid() != null ? host.getCurrentUid() : "anon";
                                String uname = host.getCurrentDisplayName();
                                if ("SUGGEST_TRANSIT".equals(ai.getActionType()) && ai.getSuggestedLat() != 0.0) {
                                    String cat = (ai.getCategory() != null && !ai.getCategory().isEmpty())
                                            ? ai.getCategory() : "SPBU";
                                    TransitPoint tp = new TransitPoint(null, ai.getSuggestedName(), cat,
                                            ai.getSuggestedLat(), ai.getSuggestedLng(),
                                            uid, uname, vm.isHost() ? "APPROVED" : "PENDING",
                                            System.currentTimeMillis());
                                    if (wasSim) host.getDemoEngine().addTransit(tp);
                                    else host.getRoomManager().requestTransit(targetRoom, tp);
                                    autoSubmittedTransit = true;
                                } else if ("ALERT_GROUP".equals(ai.getActionType())) {
                                    String hazType = (ai.getCategory() != null && !ai.getCategory().isEmpty())
                                            ? ai.getCategory() : "MACET";
                                    Hazard h = new Hazard(null, hazType, snapLat, snapLng,
                                            uname, host.getCurrentUid(), System.currentTimeMillis());
                                    if (wasSim) host.getDemoEngine().addHazard(h);
                                    else host.getRoomManager().reportHazard(targetRoom, h);
                                }
                                if (wasSim) host.getDemoEngine().sendBroadcast("AI Co-Pilot", ai.getReplyText());
                                else host.getRoomManager().sendBroadcast(targetRoom, "AI Co-Pilot", ai.getReplyText());
                            } else {
                                host.getTtsManager().speak(ai.getReplyText());
                                host.showQuickNotice("AI: " + ai.getReplyText(), 2600L);
                            }
                            recordAiExchange(spokenText, ai, snapLat, snapLng, autoSubmittedTransit);
                        } else {
                            handleOfflinePttFallback(spokenText, targetRoom, wasSim, snapLat, snapLng);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<AiResponse> call, @NonNull Throwable t) {
                        vm.setAiLoading(false);
                        if (host.isUiDestroyed()) return;
                        handleOfflinePttFallback(spokenText, targetRoom, wasSim, snapLat, snapLng);
                    }
                }));
    }

    private void handleOfflinePttFallback(String spokenText, String targetRoom, boolean wasSim,
                                          double lat, double lng) {
        String lower = spokenText != null ? spokenText.toLowerCase(Locale.ROOT) : "";
        String uname = host.getCurrentDisplayName();

        if (lower.contains("bensin") || lower.contains("spbu") || lower.contains("bbm")) {
            host.getTtsManager().speak("Mencari SPBU terdekat.");
            if (targetRoom != null) host.requestNearestTransitByCategory("SPBU");
            else host.searchNearestSoloPoi("SPBU");
            return;
        }
        if (lower.contains("masjid") || lower.contains("mushola") || lower.contains("sholat") || lower.contains("salat")) {
            host.getTtsManager().speak("Mencari masjid terdekat.");
            if (targetRoom != null) host.requestNearestTransitByCategory("MASJID");
            else host.searchNearestSoloPoi("MASJID");
            return;
        }
        if (lower.contains("bengkel") || lower.contains("bocor") || lower.contains("mogok") || lower.contains("servis")) {
            host.getTtsManager().speak("Mencari bengkel terdekat.");
            if (targetRoom != null) host.requestNearestTransitByCategory("BENGKEL");
            else host.searchNearestSoloPoi("BENGKEL");
            return;
        }
        if (lower.contains("makan") || lower.contains("restoran") || lower.contains("lapar")
                || lower.contains("kopi") || lower.contains("istirahat")) {
            host.getTtsManager().speak("Mencari restoran terdekat.");
            if (targetRoom != null) host.requestNearestTransitByCategory("REST_AREA");
            else host.searchNearestSoloPoi("REST_AREA");
            return;
        }
        if (lower.contains("macet") || lower.contains("lubang") || lower.contains("hujan")) {
            String type = lower.contains("lubang") ? "LUBANG" : (lower.contains("hujan") ? "HUJAN" : "MACET");
            if (targetRoom != null && targetRoom.equals(host.getViewModel().getActiveRoomCode())) {
                Hazard h = new Hazard(null, type, lat, lng, uname, host.getCurrentUid(), System.currentTimeMillis());
                if (wasSim) host.getDemoEngine().addHazard(h);
                else host.getRoomManager().reportHazard(targetRoom, h);
                String warn = "Info " + uname + ": hati-hati ada " + type.toLowerCase(Locale.ROOT) + " di depan.";
                if (wasSim) host.getDemoEngine().sendBroadcast(uname, warn);
                else host.getRoomManager().sendBroadcast(targetRoom, uname, warn);
                host.showQuickNotice("Penanda " + type + " dipasang (mode lokal)");
            }
            return;
        }
        if (lower.contains("berapa") || lower.contains("sampai") || lower.contains("jarak")
                || lower.contains("ketinggalan") || lower.contains("kondisi") || lower.contains("posisi")) {
            String summary = buildShortVoiceBriefing();
            host.getTtsManager().speak(summary);
            host.showQuickNotice(summary, 2600L);
            return;
        }

        if (targetRoom != null && targetRoom.equals(host.getViewModel().getActiveRoomCode())) {
            if (wasSim) host.getDemoEngine().sendBroadcast(uname, spokenText);
            else host.getRoomManager().sendBroadcast(targetRoom, uname, spokenText);
            host.showQuickNotice("Pesan suara dikirim ke rombongan");
        } else {
            host.showQuickNotice("Co-Pilot offline. Gunakan pencarian atau tombol kategori.");
        }
    }

    public void openConvoyBriefingSheet() {
        ConvoyViewModel vm = host.getViewModel();
        final String room = vm.getActiveRoomCode();
        if (room == null) return;
        final String destName = vm.hasDestination() ? vm.getDestName() : "Tujuan Konvoi";
        final String vehicle = host.getCurrentVehicleType();
        final int memberCount = Math.max(1, vm.getLatestMembers().size());
        final double distKm = vm.getLastRouteDistanceKm();
        final double durMin = vm.getLastRouteDurationMin();
        final int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        final String timeOfDay = (hour >= 18 || hour < 5) ? "Malam"
                : (hour < 11 ? "Pagi" : (hour < 15 ? "Siang" : "Sore"));

        ConvoyBriefingBottomSheet sheet = new ConvoyBriefingBottomSheet();
        sheet.setTripMeta(room, destName, vehicle, memberCount, distKm, durMin);
        sheet.setConfig(vm.isHost(), new ConvoyBriefingBottomSheet.BriefingActionListener() {
            @Override
            public void onApplyRecommendedGap(int gapMeters) {
                host.getPrefsManager().setSeparationThresholdMeters(gapMeters);
                vm.getConvoyMonitor().setSeparationThresholdMeters(gapMeters);
                if (vm.isHost() && !vm.isSimulationMode()) {
                    host.getRoomManager().updateSeparationThreshold(room, gapMeters);
                }
                host.showQuickNotice("Jarak pisah rombongan disetel ke " + gapMeters + " m");
            }

            @Override
            public void onSpeakTts(String ttsScript) {
                host.getTtsManager().speak(ttsScript);
            }

            @Override
            public void onBroadcastBriefing(String message) {
                if (vm.isSimulationMode()) host.getDemoEngine().sendBroadcast("Briefing Host", message);
                else host.getRoomManager().sendBroadcast(room, "Briefing Host", message);
                host.showQuickNotice("Briefing disiarkan ke seluruh anggota");
            }
        });
        sheet.show(host.getActivity().getSupportFragmentManager(), "ConvoyBriefingSheet");

        Map<String, Object> body = new HashMap<>();
        body.put("destination_name", destName);
        body.put("dest_lat", vm.getDestLat());
        body.put("dest_lng", vm.getDestLng());
        body.put("vehicle_type", vehicle);
        body.put("member_count", memberCount);
        body.put("distance_km", distKm);
        body.put("duration_min", durMin);
        body.put("time_of_day", timeOfDay);

        final double weatherLat = (vm.hasDestination() && !(vm.getDestLat() == 0.0 && vm.getDestLng() == 0.0))
                ? vm.getDestLat() : vm.getLastLat();
        final double weatherLng = (vm.hasDestination() && !(vm.getDestLat() == 0.0 && vm.getDestLng() == 0.0))
                ? vm.getDestLng() : vm.getLastLng();

        fetchAuthHeader(authHeader -> RetrofitClient.getAiService().requestConvoyBriefing(authHeader, body)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (host.isUiDestroyed()) return;
                        if (response.isSuccessful() && response.body() != null) {
                            sheet.bindBriefing(response.body());
                        } else {
                            bindBriefingWithDirectWeatherFallback(
                                    sheet, destName, vehicle, memberCount, distKm, durMin, timeOfDay,
                                    weatherLat, weatherLng);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (host.isUiDestroyed()) return;
                        bindBriefingWithDirectWeatherFallback(
                                sheet, destName, vehicle, memberCount, distKm, durMin, timeOfDay,
                                weatherLat, weatherLng);
                    }
                }));
    }

    private void bindBriefingWithDirectWeatherFallback(ConvoyBriefingBottomSheet sheet,
                                                       String destName, String vehicle, int memberCount,
                                                       double distKm, double durMin, String timeOfDay,
                                                       double lat, double lng) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng) || (lat == 0.0 && lng == 0.0)) {
            sheet.bindBriefing(TripDebriefCalculator.buildOfflineBriefing(
                    destName, vehicle, memberCount, distKm, durMin, timeOfDay, null));
            return;
        }
        RetrofitClient.getOpenMeteoService()
                .getOpenMeteoCurrentWeather(lat, lng, "temperature_2m,weather_code")
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(@NonNull Call<JsonObject> call, @NonNull Response<JsonObject> response) {
                        if (host.isUiDestroyed()) return;
                        String weather = null;
                        if (response.isSuccessful() && response.body() != null && response.body().has("current")) {
                            try {
                                JsonObject cur = response.body().getAsJsonObject("current");
                                if (cur != null && cur.has("temperature_2m") && !cur.get("temperature_2m").isJsonNull()) {
                                    int temp = (int) Math.round(cur.get("temperature_2m").getAsDouble());
                                    int code = cur.has("weather_code") && !cur.get("weather_code").isJsonNull()
                                            ? cur.get("weather_code").getAsInt() : 3;
                                    weather = temp + "°C • " + TripDebriefCalculator.translateWmoWeatherCode(code);
                                }
                            } catch (Exception ignored) {}
                        }
                        sheet.bindBriefing(TripDebriefCalculator.buildOfflineBriefing(
                                destName, vehicle, memberCount, distKm, durMin, timeOfDay, weather));
                    }

                    @Override
                    public void onFailure(@NonNull Call<JsonObject> call, @NonNull Throwable t) {
                        if (host.isUiDestroyed()) return;
                        sheet.bindBriefing(TripDebriefCalculator.buildOfflineBriefing(
                                destName, vehicle, memberCount, distKm, durMin, timeOfDay, null));
                    }
                });
    }

    private void fetchAuthHeader(TokenCallback callback) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            callback.onTokenReady(null);
            return;
        }
        user.getIdToken(false)
                .addOnSuccessListener(result -> {
                    String token = result.getToken();
                    callback.onTokenReady(token != null ? ("Bearer " + token) : null);
                })
                .addOnFailureListener(e -> callback.onTokenReady(null));
    }

    private String buildConvoyContextSummary() {
        ConvoyViewModel vm = host.getViewModel();
        StringBuilder sb = new StringBuilder();
        sb.append("Tujuan: ").append(vm.hasDestination() ? vm.getDestName() : "Belum diatur")
                .append(" | Sisa jarak: ").append(String.format(Locale.US, "%.1f", vm.getLastRouteDistanceKm()))
                .append(" km (estimasi ").append(Math.round(vm.getLastRouteDurationMin())).append(" menit)");
        if (!vm.getApprovedTransitNames().isEmpty()) {
            sb.append(" | Singgah aktif: ").append(String.join(", ", vm.getApprovedTransitNames()));
        }
        if (!vm.getLatestHazards().isEmpty()) {
            sb.append(" | Hambatan dilaporkan: ").append(vm.getLatestHazards().size()).append(" titik");
        }
        sb.append(". ");
        List<Member> members = vm.getLatestMembers();
        if (members.isEmpty()) {
            sb.append("Belum ada anggota lain di room.");
            return sb.toString();
        }
        Member hostMember = vm.findHostMember(members, host.getCurrentUid());
        List<Member> sorted = sortMembersByDistanceFrom(members, hostMember);
        sb.append("Daftar pengendara: ");
        for (int i = 0; i < sorted.size(); i++) {
            Member m = sorted.get(i);
            int dist = distanceBetweenMembers(hostMember, m);
            if (i > 0) sb.append("; ");
            sb.append(i + 1).append(". ").append(m.getName() != null ? m.getName() : "Rider");
            if (hostMember != null && m.getUid().equals(hostMember.getUid())) sb.append(" [Host]");
            if (vm.getSweeperUid() != null && vm.getSweeperUid().equals(m.getUid())) sb.append(" [Sweeper]");
            sb.append(" (").append(dist).append("m, ").append(Math.round(m.getSpeed())).append(" km/j, ").append(m.getStatus()).append(")");
        }
        return sb.toString();
    }

    private String buildShortVoiceBriefing() {
        ConvoyViewModel vm = host.getViewModel();
        StringBuilder sb = new StringBuilder();
        if (vm.hasDestination() && vm.getLastRouteDistanceKm() > 0) {
            sb.append(String.format(Locale.getDefault(),
                    "Sisa perjalanan %.1f kilometer, sekitar %d menit menuju %s. ",
                    vm.getLastRouteDistanceKm(),
                    Math.max(1, Math.round(vm.getLastRouteDurationMin())),
                    vm.getDestName()));
        }
        List<Member> members = vm.getLatestMembers();
        if (members.size() > 1) {
            Member hostMember = vm.findHostMember(members, host.getCurrentUid());
            List<Member> sorted = sortMembersByDistanceFrom(members, hostMember);
            Member farthest = sorted.get(sorted.size() - 1);
            int maxGap = distanceBetweenMembers(hostMember, farthest);
            sb.append("Rombongan ").append(members.size()).append(" kendaraan, terjauh ")
                    .append(farthest.getName()).append(" berjarak ")
                    .append(RoomCodeUtil.formatDistance(maxGap)).append(".");
        } else if (sb.length() == 0) {
            sb.append("Kondisi aman, belum ada rute aktif.");
        }
        return sb.toString().trim();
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

    public void onDestroy() {
        if (voicePttHelper != null) voicePttHelper.destroy();
        if (voiceClipRecorder != null) voiceClipRecorder.cancel();
        if (voiceClipPlayer != null) voiceClipPlayer.release();
    }
}
