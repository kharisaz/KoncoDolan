package com.koncodalan.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.Queue;

/**
 * Pemutar klip suara walkie-talkie berantrean dengan AudioFocus ducking
 * agar pesan suara dari beberapa rider diputar berurutan tanpa saling menimpa.
 */
public class VoiceClipPlayer {

    private static final class QueuedClip {
        final String audioBase64;
        QueuedClip(String audioBase64) { this.audioBase64 = audioBase64; }
    }

    private final Context appContext;
    private final AudioManager audioManager;
    private final Queue<QueuedClip> queue = new ArrayDeque<>();
    private MediaPlayer activePlayer;
    private File activeTempFile;
    private AudioFocusRequest focusRequest;
    private boolean playing = false;

    public VoiceClipPlayer(Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
    }

    public synchronized void enqueue(String audioBase64) {
        if (audioBase64 == null || audioBase64.isEmpty()) return;
        if (queue.size() >= 5) {
            queue.poll(); // jaga antrean tetap segar
        }
        queue.offer(new QueuedClip(audioBase64));
        if (!playing) {
            playNext();
        }
    }

    private synchronized void playNext() {
        QueuedClip next = queue.poll();
        if (next == null) {
            playing = false;
            abandonFocus();
            return;
        }
        playing = true;
        try {
            byte[] bytes = Base64.decode(next.audioBase64, Base64.DEFAULT);
            activeTempFile = File.createTempFile("kd_voice_", ".amr", appContext.getCacheDir());
            try (FileOutputStream fos = new FileOutputStream(activeTempFile)) {
                fos.write(bytes);
            }

            requestFocus();
            activePlayer = new MediaPlayer();
            activePlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            activePlayer.setDataSource(activeTempFile.getAbsolutePath());
            activePlayer.setOnCompletionListener(mp -> finishCurrentAndContinue());
            activePlayer.setOnErrorListener((mp, what, extra) -> {
                finishCurrentAndContinue();
                return true;
            });
            activePlayer.prepare();
            activePlayer.start();
        } catch (Exception e) {
            finishCurrentAndContinue();
        }
    }

    private synchronized void finishCurrentAndContinue() {
        if (activePlayer != null) {
            try {
                activePlayer.release();
            } catch (Exception ignored) {}
            activePlayer = null;
        }
        if (activeTempFile != null && activeTempFile.exists()) {
            activeTempFile.delete();
            activeTempFile = null;
        }
        playNext();
    }

    private void requestFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .build();
            audioManager.requestAudioFocus(focusRequest);
        } else {
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        }
    }

    private void abandonFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
            focusRequest = null;
        }
    }

    public synchronized void release() {
        queue.clear();
        playing = false;
        if (activePlayer != null) {
            try {
                activePlayer.release();
            } catch (Exception ignored) {}
            activePlayer = null;
        }
        if (activeTempFile != null && activeTempFile.exists()) {
            activeTempFile.delete();
            activeTempFile = null;
        }
        abandonFocus();
    }
}
