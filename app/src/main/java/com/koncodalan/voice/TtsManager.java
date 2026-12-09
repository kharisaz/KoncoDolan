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
 * - AudioFocus ducking agar musik/navigasi lain meredup rapi saat Co-Pilot berbicara
 * - Replay pesan terakhir
 */
public class TtsManager {

    private final AudioManager audioManager;
    private TextToSpeech tts;
    private AudioFocusRequest focusRequest;
    private boolean isReady = false;
    private String lastSpokenText = "";

    public TtsManager(Context context) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);

        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("id", "ID"));
                isReady = (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED);
                tts.setSpeechRate(1.05f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {}
                    @Override public void onDone(String utteranceId) { abandonFocus(); }
                    @Override public void onError(String utteranceId) { abandonFocus(); }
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
        if (lastSpokenText != null && !lastSpokenText.isEmpty()) {
            speakInternal(lastSpokenText, true);
        }
    }

    public String getLastSpokenText() {
        return lastSpokenText;
    }

    private void speakInternal(String text, boolean urgent) {
        if (!isReady || text == null || text.trim().isEmpty()) return;
        lastSpokenText = text.trim();
        requestFocus();
        int mode = urgent ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
        String utteranceId = "KONCO_" + UUID.randomUUID().toString().substring(0, 8);
        tts.speak(lastSpokenText, mode, null, utteranceId);
    }

    private void requestFocus() {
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

    private void abandonFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    public void shutdown() {
        abandonFocus();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
    }
}
