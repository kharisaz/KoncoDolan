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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pemutar klip suara walkie-talkie berantrean dengan AudioFocus ducking
 * agar pesan suara dari beberapa rider diputar berurutan tanpa saling menimpa.
 * Decode Base64 & I/O file sementara dijalankan di background thread agar tidak memblokir UI.
 */
public class VoiceClipPlayer {

    private static final class QueuedClip {
        final String audioBase64;
        QueuedClip(String audioBase64) { this.audioBase64 = audioBase64; }
    }

    private final Context appContext;
    private final AudioManager audioManager;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Queue<QueuedClip> queue = new ArrayDeque<>();
    private MediaPlayer activePlayer;
    private File activeTempFile;
    private AudioFocusRequest focusRequest;
    private boolean focusHeld = false;
    private boolean playing = false;
    private boolean released = false;

    public VoiceClipPlayer(Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
    }

    public synchronized void enqueue(String audioBase64) {
        if (released || audioBase64 == null || audioBase64.isEmpty()) return;
        if (queue.size() >= 5) {
            queue.poll(); // jaga antrean tetap segar
        }
        queue.offer(new QueuedClip(audioBase64));
        if (!playing) {
            playing = true;
            scheduleNextDecode();
        }
    }

    private void scheduleNextDecode() {
        final QueuedClip next;
        synchronized (this) {
            if (released) {
                playing = false;
                abandonFocus();
                return;
            }
            next = queue.poll();
            if (next == null) {
                playing = false;
                abandonFocus();
                return;
            }
        }

        ioExecutor.execute(() -> {
            File tempFile = null;
            try {
                byte[] bytes = Base64.decode(next.audioBase64, Base64.DEFAULT);
                tempFile = File.createTempFile("kd_voice_", ".amr", appContext.getCacheDir());
                try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                    fos.write(bytes);
                }

                final File preparedFile = tempFile;
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                mp.setDataSource(preparedFile.getAbsolutePath());
                mp.setOnCompletionListener(player -> finishCurrentAndContinue());
                mp.setOnErrorListener((player, what, extra) -> {
                    finishCurrentAndContinue();
                    return true;
                });
                mp.prepare();

                synchronized (VoiceClipPlayer.this) {
                    if (released) {
                        try { mp.release(); } catch (Exception ignored) {}
                        if (preparedFile.exists()) preparedFile.delete();
                        return;
                    }
                    activeTempFile = preparedFile;
                    activePlayer = mp;
                    requestFocusIfNeeded();
                    mp.start();
                }
            } catch (Exception e) {
                if (tempFile != null && tempFile.exists()) tempFile.delete();
                finishCurrentAndContinue();
            }
        });
    }

    private void finishCurrentAndContinue() {
        synchronized (this) {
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
        }
        scheduleNextDecode();
    }

    private void requestFocusIfNeeded() {
        if (audioManager == null || focusHeld) return;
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
        } else {
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        }
        focusHeld = true;
    }

    private void abandonFocus() {
        if (audioManager == null || !focusHeld) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
        focusHeld = false;
    }

    public synchronized void release() {
        released = true;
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
        ioExecutor.shutdownNow();
    }
}
