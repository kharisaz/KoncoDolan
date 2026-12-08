package com.koncodalan.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.TransitPoint;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    private final Map<String, Drawable> hazardBadgeCache = new HashMap<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private Marker myLocationMarker;
    private Marker destinationMarker;
    private Drawable destinationIconCache;
    private boolean showMyLocationMarker = true;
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

    public void setShowMyLocationMarker(boolean show) {
        this.showMyLocationMarker = show;
        if (myLocationMarker != null) {
            myLocationMarker.setEnabled(show);
            mapView.invalidate();
        }
    }

    public void updateMyLocation(double lat, double lng) {
        if (myLocationMarker == null) {
            myLocationMarker = new Marker(mapView);
            myLocationMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            myLocationMarker.setIcon(getArrowIcon(Color.parseColor("#047857")));
            myLocationMarker.setTitle("Lokasi Saya");
            mapView.getOverlays().add(myLocationMarker);
        }
        myLocationMarker.setEnabled(showMyLocationMarker);
        myLocationMarker.setPosition(new GeoPoint(lat, lng));
        mapView.invalidate();
    }

    public void setDestinationMarker(String name, double lat, double lng) {
        if (destinationMarker == null) {
            destinationMarker = new Marker(mapView);
            destinationMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            destinationMarker.setIcon(getDestinationIcon());
            mapView.getOverlays().add(destinationMarker);
        }
        destinationMarker.setPosition(new GeoPoint(lat, lng));
        destinationMarker.setTitle("Tujuan: " + (name != null ? name : "Tujuan Konvoi"));
        destinationMarker.setEnabled(true);
        mapView.invalidate();
    }

    private Drawable getDestinationIcon() {
        if (destinationIconCache != null) return destinationIconCache;
        int w = 56, h = 68;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.parseColor("#047857"));
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(4f);

        // Pin tujuan berbentuk tetesan/teardrop modern
        canvas.drawCircle(w / 2f, 24f, 20f, fill);
        canvas.drawCircle(w / 2f, 24f, 20f, stroke);
        Path tail = new Path();
        tail.moveTo(w / 2f - 13f, 36f);
        tail.lineTo(w / 2f + 13f, 36f);
        tail.lineTo(w / 2f, h - 4f);
        tail.close();
        canvas.drawPath(tail, fill);

        Paint centerDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        centerDot.setColor(Color.parseColor("#FBBF24"));
        canvas.drawCircle(w / 2f, 24f, 8f, centerDot);

        destinationIconCache = new BitmapDrawable(context.getResources(), bitmap);
        return destinationIconCache;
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
        Set<String> activeUids = new HashSet<>();
        for (Member m : members) {
            if (m.getUid() == null) continue;
            activeUids.add(m.getUid());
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

        // Hapus marker "hantu" milik anggota yang sudah keluar atau bot yang sudah dihentikan
        Iterator<Map.Entry<String, Marker>> it = memberMarkers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Marker> entry = it.next();
            if (!activeUids.contains(entry.getKey())) {
                mapView.getOverlays().remove(entry.getValue());
                it.remove();
            }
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
            // Anchor di bawah agar badge melayang tepat di atas titik jalan & tidak ketutup panah kendaraan
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            String type = (h.getType() != null && !h.getType().isEmpty()) ? h.getType() : "HAZARD";
            marker.setIcon(getHazardBadgeIcon(type));
            marker.setPosition(new GeoPoint(h.getLat(), h.getLng()));
            marker.setTitle("Hambatan: " + type);
            String jam = h.getTimestamp() > 0 ? timeFormat.format(new Date(h.getTimestamp())) : "-";
            marker.setSnippet("Dilaporkan oleh " + h.getReportedBy() + " (" + jam + ")");
            // Tambahkan di paling atas overlay agar selalu terlihat oleh pengendara di belakang
            mapView.getOverlays().add(marker);
            hazardMarkers.put(h.getId(), marker);
        }
        mapView.invalidate();
    }

    private Drawable getHazardBadgeIcon(String type) {
        Drawable cached = hazardBadgeCache.get(type);
        if (cached != null) return cached;

        String label = "⚠ " + type;
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(26f);
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);

        int padX = 24;
        int pillW = Math.max(130, (int) Math.ceil(textPaint.measureText(label)) + padX * 2);
        int pillH = 52;
        int pointerH = 14;
        int totalH = pillH + pointerH + 4;

        Bitmap bitmap = Bitmap.createBitmap(pillW, totalH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        int bgColor = "MACET".equals(type) ? Color.parseColor("#DC2626")
                : ("HUJAN".equals(type) ? Color.parseColor("#0284C7") : Color.parseColor("#D97706"));

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(bgColor);
        bgPaint.setStyle(Paint.Style.FILL);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(4f);

        RectF rect = new RectF(3f, 3f, pillW - 3f, pillH - 1f);
        canvas.drawRoundRect(rect, 24f, 24f, bgPaint);
        canvas.drawRoundRect(rect, 24f, 24f, strokePaint);

        // Segitiga penunjuk ke titik persis di jalan
        Path pointer = new Path();
        pointer.moveTo(pillW / 2f - 10f, pillH - 2f);
        pointer.lineTo(pillW / 2f + 10f, pillH - 2f);
        pointer.lineTo(pillW / 2f, pillH + pointerH);
        pointer.close();
        canvas.drawPath(pointer, bgPaint);

        canvas.drawText(label, pillW / 2f, pillH / 2f + 10f, textPaint);

        Drawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        hazardBadgeCache.put(type, drawable);
        return drawable;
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
        if (activeRouteLine != null) {
            mapView.getOverlays().remove(activeRouteLine);
            activeRouteLine = null;
        }
        if (destinationMarker != null) {
            destinationMarker.setEnabled(false);
        }
        setShowMyLocationMarker(true);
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