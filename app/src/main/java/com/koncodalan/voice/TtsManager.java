package com.koncodalan.voice;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

public class TtsManager {

    private TextToSpeech tts;
    private boolean isReady = false;

    public TtsManager(Context context) {
        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("id", "ID"));
                isReady = (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED);
                tts.setSpeechRate(1.05f);
            }
        });
    }

    public void speak(String text) {
        if (isReady && text != null && !text.isEmpty()) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "KONCO_TTS");
        }
    }

    public void shutdown() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
    }
}