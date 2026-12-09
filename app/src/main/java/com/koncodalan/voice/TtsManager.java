package com.koncodalan.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;
import java.util.UUID;

/**
 * Manajer Text-to-Speech dengan:
 * - Antrean QUEUE_ADD untuk pesan normal agar pesan bersamaan tidak saling memotong
 * - Prioritas QUEUE_FLUSH khusus pesan darurat SOS
 * - AudioFocus ducking hanya dilepas saat utterance terakhir benar-benar selesai
 * - Fallback bahasa otomatis jika paket suara id_ID tidak terpasang
 */
public class TtsManager {

    private final AudioManager audioManager;
    private TextToSpeech tts;
    private AudioFocusRequest focusRequest;
    private volatile boolean isReady = false;
    private volatile boolean destroyed = false;
    private volatile String latestUtteranceId = "";
    private volatile String lastSpokenText = "";

    public TtsManager(Context context) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);

        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            if (destroyed) return;
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("id", "ID"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    res = tts.setLanguage(Locale.getDefault());
                }
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    res = tts.setLanguage(Locale.US);
                }
                isReady = (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED);
                tts.setSpeechRate(1.05f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {}

                    @Override
                    public void onDone(String utteranceId) {
                        if (utteranceId != null && utteranceId.equals(latestUtteranceId)) {
                            abandonFocus();
                        }
                    }

                    @Override
                    public void onError(String utteranceId) {
                        if (utteranceId != null && utteranceId.equals(latestUtteranceId)) {
                            abandonFocus();
                        }
                    }
                });
            }
        });
    }

    public void speak(String text) {
        speakInternal(text, false);
    }

    public void speakUrgent(String text) {
        speakInternal(text, true);
    }

    public void replayLast() {
        String last = lastSpokenText;
        if (last != null && !last.isEmpty()) {
            speakInternal(last, true);
        }
    }

    public String getLastSpokenText() {
        return lastSpokenText;
    }

    private synchronized void speakInternal(String text, boolean urgent) {
        if (destroyed || !isReady || tts == null || text == null || text.trim().isEmpty()) return;
        String clean = text.trim();
        lastSpokenText = clean;
        requestFocus();
        int mode = urgent ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
        String utteranceId = "KONCO_" + UUID.randomUUID().toString().substring(0, 8);
        latestUtteranceId = utteranceId;
        tts.speak(clean, mode, null, utteranceId);
    }

    private synchronized void requestFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest == null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs)
                        .build();
            }
            audioManager.requestAudioFocus(focusRequest);
        }
    }

    private synchronized void abandonFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    public synchronized void shutdown() {
        destroyed = true;
        isReady = false;
        latestUtteranceId = "";
        abandonFocus();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {}
            tts = null;
        }
    }
}
