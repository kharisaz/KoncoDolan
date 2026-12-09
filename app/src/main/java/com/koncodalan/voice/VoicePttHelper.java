package com.koncodalan.voice;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;

public class VoicePttHelper {

    public interface VoiceCallback {
        void onResult(String spokenText);
        void onError(String errorMsg, boolean suggestTextFallback);
    }

    private final SpeechRecognizer speechRecognizer;
    private final Intent recognizerIntent;
    private final boolean available;
    private boolean isListening = false;
    private volatile boolean destroyed = false;

    public VoicePttHelper(Context context, VoiceCallback callback) {
        this.available = SpeechRecognizer.isRecognitionAvailable(context);
        if (!available) {
            this.speechRecognizer = null;
            this.recognizerIntent = null;
            return;
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context);
        recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() { isListening = false; }
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}

            @Override
            public void onError(int error) {
                isListening = false;
                if (destroyed) return;
                String msg;
                boolean fallback = true;
                switch (error) {
                    case SpeechRecognizer.ERROR_NO_MATCH:
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                        msg = "Suara tidak terdeteksi. Coba tahan lebih lama atau ketik pesan.";
                        break;
                    case SpeechRecognizer.ERROR_AUDIO:
                    case SpeechRecognizer.ERROR_CLIENT:
                        msg = "Mikrofon perangkat/emulator tidak tersedia. Gunakan ketik cepat.";
                        break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                        msg = "Koneksi internet dibutuhkan untuk pengenalan suara.";
                        fallback = false;
                        break;
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                        msg = "Izin mikrofon belum diaktifkan.";
                        fallback = false;
                        break;
                    default:
                        msg = "Layanan suara tidak merespons (kode " + error + "). Gunakan ketik cepat.";
                        break;
                }
                callback.onError(msg, fallback);
            }

            @Override
            public void onResults(Bundle results) {
                isListening = false;
                if (destroyed) return;
                ArrayList<String> matches = results != null
                        ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (matches != null && !matches.isEmpty()) {
                    callback.onResult(matches.get(0));
                } else {
                    callback.onError("Suara kosong. Gunakan ketik cepat.", true);
                }
            }
        });
    }

    public boolean isAvailable() {
        return !destroyed && available && speechRecognizer != null;
    }

    public void startListening() {
        if (!isAvailable()) return;
        isListening = true;
        speechRecognizer.startListening(recognizerIntent);
    }

    public void stopListening() {
        if (!isAvailable() || !isListening) return;
        isListening = false;
        speechRecognizer.stopListening();
    }

    public void cancelListening() {
        if (!isAvailable() || !isListening) return;
        isListening = false;
        speechRecognizer.cancel();
    }

    public void destroy() {
        destroyed = true;
        isListening = false;
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
    }
}
