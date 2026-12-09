package com.koncodalan.util;

import android.content.Context;
import android.util.Log;
import androidx.annotation.Nullable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pencatat crash lokal ringan (CrashReporter) sebagai fondasi observabilitas lapangan:
 * - Menangkap uncaught exception ke berkas internal (last_crash.log) sebelum meneruskan ke default handler
 * - Siap disambungkan ke Firebase Crashlytics tanpa mengunci build lokal/CI
 */
public final class CrashReporter {

    private static final String TAG = "KoncoDalanCrash";
    private static final String CRASH_FILE = "last_crash.log";
    private static final AtomicBoolean installed = new AtomicBoolean(false);
    private static volatile Context appContext;

    private CrashReporter() {}

    public static void install(Context context) {
        if (context == null || !installed.compareAndSet(false, true)) return;
        appContext = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                persistCrash("UNCAUGHT[" + thread.getName() + "]", throwable);
            } finally {
                if (previous != null) {
                    previous.uncaughtException(thread, throwable);
                }
            }
        });
    }

    public static void recordNonFatal(String tag, Throwable throwable) {
        if (throwable == null) return;
        Log.e(TAG, tag, throwable);
        persistCrash("NON_FATAL[" + tag + "]", throwable);
    }

    @Nullable
    public static String readLastCrashLog(Context context) {
        if (context == null) return null;
        File file = new File(context.getApplicationContext().getFilesDir(), CRASH_FILE);
        if (!file.exists()) return null;
        try {
            byte[] data = java.nio.file.Files.readAllBytes(file.toPath());
            return new String(data, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void clearLastCrashLog(Context context) {
        if (context == null) return;
        File file = new File(context.getApplicationContext().getFilesDir(), CRASH_FILE);
        if (file.exists()) file.delete();
    }

    private static synchronized void persistCrash(String header, Throwable throwable) {
        Context ctx = appContext;
        if (ctx == null || throwable == null) return;
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            pw.println(ts + " | " + header);
            throwable.printStackTrace(pw);
            pw.flush();
            File file = new File(ctx.getFilesDir(), CRASH_FILE);
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(sw.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }
}
