package com.koncodalan.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.TilesOverlay;

public class OsmMapHelper {

    private final Context context;
    private final MapView mapView;
    private final Map<String, Marker> memberMarkers = new HashMap<>();
    private final Map<String, Marker> transitMarkers = new HashMap<>();
    private final Map<String, Marker> hazardMarkers = new HashMap<>();
    private final Map<Integer, Drawable> arrowIconCache = new HashMap<>();
    private Drawable hazardIconCache;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private Marker myLocationMarker;
    private Polyline activeRouteLine;
    private String sweeperUid;

    public OsmMapHelper(Context context, MapView mapView) {
        this.context = context;
        this.mapView = mapView;
        Configuration.getInstance().setUserAgentValue(context.getPackageName());
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.getController().setZoom(16.0);
        // Default titik awal: Area ITS Surabaya
        mapView.getController().setCenter(new GeoPoint(-7.282356, 112.794925));
    }

    public void centerTo(double lat, double lng) {
        mapView.getController().animateTo(new GeoPoint(lat, lng));
    }

    public void updateMyLocation(double lat, double lng) {
        if (myLocationMarker == null) {
            myLocationMarker = new Marker(mapView);
            myLocationMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            myLocationMarker.setIcon(getArrowIcon(Color.parseColor("#2E7D32")));
            myLocationMarker.setTitle("Lokasi Saya");
            mapView.getOverlays().add(myLocationMarker);
        }
        myLocationMarker.setPosition(new GeoPoint(lat, lng));
        mapView.invalidate();
    }

    public void updateMyLocationBearing(float azimuth) {
        if (myLocationMarker != null) {
            myLocationMarker.setRotation(azimuth);
            mapView.invalidate();
        }
    }

    private Drawable getArrowIcon(int fillColor) {
        Drawable cached = arrowIconCache.get(fillColor);
        if (cached != null) return cached;

        int size = 64;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Path path = new Path();
        path.moveTo(size / 2f, 4f);
        path.lineTo(size - 8f, size - 8f);
        path.lineTo(size / 2f, size - 20f);
        path.lineTo(8f, size - 8f);
        path.close();

        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setColor(fillColor);
        fillPaint.setStyle(Paint.Style.FILL);
        canvas.drawPath(path, fillPaint);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(4f);
        canvas.drawPath(path, strokePaint);

        Drawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        arrowIconCache.put(fillColor, drawable);
        return drawable;
    }

    public void setDarkMode(boolean isDark) {
        if (isDark) {
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(TilesOverlay.INVERT_COLORS);
        } else {
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(null);
        }
        mapView.invalidate();
    }

    public void setSweeperUid(String sweeperUid) {
        this.sweeperUid = sweeperUid;
    }

    public void updateMemberMarkers(List<Member> members) {
        long now = System.currentTimeMillis();
        for (Member m : members) {
            Marker marker = memberMarkers.get(m.getUid());
            if (marker == null) {
                marker = new Marker(mapView);
                marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
                mapView.getOverlays().add(marker);
                memberMarkers.put(m.getUid(), marker);
            }

            boolean isSignalLost = m.getLastUpdated() > 0 && (now - m.getLastUpdated()) > 60_000L;
            int color;
            String statusLabel;
            if (isSignalLost) {
                color = Color.parseColor("#9E9E9E"); // Abu-abu: Sinyal hilang > 1 menit
                statusLabel = "Last Known Location (" + timeFormat.format(new Date(m.getLastUpdated())) + ")";
            } else if ("SOS".equals(m.getStatus())) {
                color = Color.parseColor("#E53935"); // Merah: Darurat SOS
                statusLabel = "DARURAT SOS";
            } else if ("STOPPED".equals(m.getStatus()) || "LOW_FUEL".equals(m.getStatus())
                    || "REST_REQ".equals(m.getStatus())) {
                color = Color.parseColor("#FBC02D"); // Kuning: Berhenti / Kendala
                statusLabel = "Kendala/Berhenti (" + m.getStatus() + ")";
            } else {
                boolean isSweeper = sweeperUid != null && sweeperUid.equals(m.getUid());
                color = isSweeper ? Color.parseColor("#7B1FA2") : Color.parseColor("#1E88E5"); // Ungu = Sweeper, Biru = OK
                statusLabel = isSweeper ? "SWEEPER (OK)" : "OK";
            }

            marker.setIcon(getArrowIcon(color));
            marker.setPosition(new GeoPoint(m.getLat(), m.getLng()));
            marker.setRotation(m.getBearing());
            String roleTag = (sweeperUid != null && sweeperUid.equals(m.getUid())) ? " [SWEEPER]" : "";
            marker.setTitle(m.getName() + roleTag + " (" + m.getVehicleType() + ")");
            marker.setSnippet("Kecepatan: " + Math.round(m.getSpeed()) + " km/j | " + statusLabel);
        }
        mapView.invalidate();
    }

    public void updateTransitMarkers(List<TransitPoint> transits) {
        // Hapus marker transit lama agar bersih saat Host menekan "Lanjut ke Tujuan Utama"
        for (Marker old : transitMarkers.values()) {
            mapView.getOverlays().remove(old);
        }
        transitMarkers.clear();

        for (TransitPoint tp : transits) {
            if (!"APPROVED".equals(tp.getStatus())) continue;
            Marker marker = new Marker(mapView);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            marker.setPosition(new GeoPoint(tp.getLat(), tp.getLng()));
            marker.setTitle("Transit: " + tp.getName());
            marker.setSnippet("Kategori: " + tp.getCategory());
            mapView.getOverlays().add(marker);
            transitMarkers.put(tp.getId(), marker);
        }
        mapView.invalidate();
    }

    public void updateHazardMarkers(List<Hazard> hazards) {
        for (Marker old : hazardMarkers.values()) {
            mapView.getOverlays().remove(old);
        }
        hazardMarkers.clear();

        for (Hazard h : hazards) {
            Marker marker = new Marker(mapView);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            marker.setIcon(getHazardIcon());
            marker.setPosition(new GeoPoint(h.getLat(), h.getLng()));
            marker.setTitle("Hambatan: " + h.getType());
            marker.setSnippet("Dilaporkan oleh " + h.getReportedBy());
            mapView.getOverlays().add(marker);
            hazardMarkers.put(h.getId(), marker);
        }
        mapView.invalidate();
    }

    private Drawable getHazardIcon() {
        if (hazardIconCache != null) return hazardIconCache;

        int size = 56;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(Color.parseColor("#FB8C00"));
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 4f, bgPaint);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(4f);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 4f, strokePaint);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(34f);
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("!", size / 2f, size / 2f + 12f, textPaint);

        hazardIconCache = new BitmapDrawable(context.getResources(), bitmap);
        return hazardIconCache;
    }

    public void clearConvoyMarkers() {
        for (Marker m : memberMarkers.values()) {
            mapView.getOverlays().remove(m);
        }
        memberMarkers.clear();
        for (Marker m : transitMarkers.values()) {
            mapView.getOverlays().remove(m);
        }
        transitMarkers.clear();
        for (Marker m : hazardMarkers.values()) {
            mapView.getOverlays().remove(m);
        }
        hazardMarkers.clear();
        mapView.invalidate();
    }

    public void drawRoute(List<GeoPoint> points) {
        if (activeRouteLine != null) {
            mapView.getOverlays().remove(activeRouteLine);
        }
        activeRouteLine = new Polyline();
        activeRouteLine.setPoints(points);
        activeRouteLine.getOutlinePaint().setColor(Color.parseColor("#1E88E5"));
        activeRouteLine.getOutlinePaint().setStrokeWidth(12f);
        mapView.getOverlays().add(0, activeRouteLine);
        mapView.invalidate();
    }
}