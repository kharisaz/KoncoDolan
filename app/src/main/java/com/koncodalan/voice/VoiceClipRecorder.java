package com.koncodalan.voice;

import android.content.Context;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Base64;
import androidx.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Perekam klip suara walkie-talkie ringan (AMR_NB, maks 6 detik, ~10 KB)
 * agar bisa dikirim cepat antar anggota konvoi walau sinyal seluler terbatas.
 */
public class VoiceClipRecorder {

    public static final int MAX_DURATION_MS = 6_000;
    public static final int MIN_DURATION_MS = 450;
    private static final int MAX_AUDIO_BYTES = 22_000;

    public static final class EncodedClip {
        public final String audioBase64;
        public final long durationMs;

        public EncodedClip(String audioBase64, long durationMs) {
            this.audioBase64 = audioBase64;
            this.durationMs = durationMs;
        }
    }

    private final Context appContext;
    private MediaRecorder recorder;
    private File outputFile;
    private long startedAtMs = 0L;
    private boolean recording = false;
    private volatile boolean maxDurationReached = false;

    public VoiceClipRecorder(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean isRecording() {
        return recording;
    }

    public boolean start() {
        if (recording) return false;
        cleanupRecorder();
        try {
            outputFile = new File(appContext.getCacheDir(), "koncodalan_ptt_out.amr");
            if (outputFile.exists()) outputFile.delete();

            recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(appContext)
                    : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            recorder.setMaxDuration(MAX_DURATION_MS);
            maxDurationReached = false;
            recorder.setOnInfoListener((mr, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    maxDurationReached = true;
                }
            });
            recorder.setOutputFile(outputFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            startedAtMs = System.currentTimeMillis();
            recording = true;
            return true;
        } catch (Exception e) {
            cleanupRecorder();
            return false;
        }
    }

    @Nullable
    public EncodedClip stopAndEncode() {
        if (!recording) return null;
        recording = false;
        long durationMs = Math.min(MAX_DURATION_MS, Math.max(0L, System.currentTimeMillis() - startedAtMs));
        try {
            if (recorder != null && !maxDurationReached) {
                recorder.stop();
            }
        } catch (RuntimeException ignored) {
            // Rekam terlalu pendek -> abaikan (tetap lanjutkan jika maxDurationReached sudah menutup file)
            if (!maxDurationReached) {
                cleanupRecorder();
                deleteTempFile();
                return null;
            }
        } finally {
            cleanupRecorder();
        }

        if (durationMs < MIN_DURATION_MS || outputFile == null || !outputFile.exists()) {
            deleteTempFile();
            return null;
        }

        try {
            byte[] bytes = readFileBytes(outputFile);
            deleteTempFile();
            if (bytes.length == 0 || bytes.length > MAX_AUDIO_BYTES) {
                return null;
            }
            String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
            return new EncodedClip(b64, Math.min(durationMs, MAX_DURATION_MS));
        } catch (IOException e) {
            deleteTempFile();
            return null;
        }
    }

    public void cancel() {
        recording = false;
        try {
            if (recorder != null) recorder.stop();
        } catch (Exception ignored) {}
        cleanupRecorder();
        deleteTempFile();
    }

    private void cleanupRecorder() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {}
            recorder = null;
        }
    }

    private void deleteTempFile() {
        if (outputFile != null && outputFile.exists()) {
            outputFile.delete();
        }
    }

    private static byte[] readFileBytes(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[2048];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}
