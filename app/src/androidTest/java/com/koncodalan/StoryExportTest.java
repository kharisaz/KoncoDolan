package com.koncodalan;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.BitmapFactory;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.koncodalan.data.local.TripHistoryEntity;
import com.koncodalan.ui.HistoryActivity;
import com.koncodalan.ui.StoryPreviewActivity;
import com.koncodalan.ui.TripDebriefBottomSheet;
import java.io.InputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class StoryExportTest {
    @Test public void exportsRecordedTrack() throws Exception {
        checkStory("[[-7.2,112.7],[-7.21,112.72]]", false);
    }

    @Test public void exportsIllustrationForOlderTrip() throws Exception {
        checkStory(null, true);
    }

    private void checkStory(String track, boolean illustration) throws Exception {
        TripHistoryEntity trip = new TripHistoryEntity();
        trip.destinationName = "Tujuan uji";
        trip.routeTraceJson = track;
        trip.aiDebriefJson = "{\"summary\":\"Perjalanan uji\"}";
        Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = runner.addMonitor(StoryPreviewActivity.class.getName(), null, false);
        try (ActivityScenario<HistoryActivity> scenario = ActivityScenario.launch(HistoryActivity.class)) {
            TripDebriefBottomSheet sheet = new TripDebriefBottomSheet();
            scenario.onActivity(activity -> {
                sheet.setTrip(trip);
                sheet.showNow(activity.getSupportFragmentManager(), "testStory");
            });
            runner.waitForIdleSync();
            scenario.onActivity(activity -> {
                TextView timeline = sheet.requireView().findViewById(R.id.tvDebriefTimeline);
                assertEquals(illustration, timeline.getText().toString().startsWith("Ilustrasi rute"));
                sheet.requireView().findViewById(R.id.btnDebriefShareImage).performClick();
            });
            Activity preview = runner.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("Preview Story harus terbuka", preview);
            try (InputStream png = preview.getContentResolver().openInputStream(preview.getIntent().getData())) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(png, null, bounds);
                assertEquals("image/png", bounds.outMimeType);
                assertEquals(1080, bounds.outWidth);
                assertEquals(1920, bounds.outHeight);
            } finally {
                runner.runOnMainSync(preview::finish);
            }
        } finally {
            runner.removeMonitor(monitor);
        }
    }
}
