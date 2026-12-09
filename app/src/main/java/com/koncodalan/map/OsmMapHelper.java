package com.koncodalan.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import com.koncodalan.data.remote.FirebaseRoomManager;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.Member;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyMonitor;
import com.koncodalan.util.Constants;
import com.koncodalan.util.RoomCodeUtil;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.osmdroid.config.Configuration;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.cachemanager.CacheManager;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.CopyrightOverlay;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.TilesOverlay;

public class OsmMapHelper {

    public interface MemberClickListener {
        void onMemberMarkerClicked(Member member);
    }

    public interface PoiMarkerClickListener {
        void onPoiMarkerClicked(PlaceResult place, int index);
    }

    public interface MapLongPressListener {
        void onMapLongPressed(double lat, double lng);
    }

    public interface OfflineCacheCallback {
        void onCacheFinished(boolean success);
    }

    private final Context context;
    private final MapView mapView;
    private final Map<String, Marker> memberMarkers = new HashMap<>();
    private final Map<String, Marker> transitMarkers = new HashMap<>();
    private final Map<String, Marker> hazardMarkers = new HashMap<>();
    private final List<Marker> poiSearchMarkers = new ArrayList<>();
    private final Map<String, Drawable> poiPinCache = new HashMap<>();
    private final Map<String, Drawable> riderBadgeCache = new HashMap<>();
    private final Map<Integer, Drawable> arrowIconCache = new HashMap<>();
    private final Map<String, Drawable> hazardBadgeCache = new HashMap<>();
    private final Map<String, Drawable> transitBadgeCache = new HashMap<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private Marker myLocationMarker;
    private Marker destinationMarker;
    private Marker previewPinMarker;
    private Drawable destinationIconCache;
    private Drawable previewPinIconCache;
    private boolean showMyLocationMarker = true;
    private Polyline activeRouteCasing;
    private Polyline activeRouteLine;
    private Polyline secondaryRouteCasing;
    private Polyline secondaryRouteLine;
    private Polyline catchUpRouteLine;
    private String sweeperUid;
    private MemberClickListener memberClickListener;
    private MapLongPressListener longPressListener;

    public OsmMapHelper(Context context, MapView mapView) {
        this.context = context;
        this.mapView = mapView;
        Configuration.getInstance().setUserAgentValue(Constants.NOMINATIM_USER_AGENT);
        Configuration.getInstance().setTileFileSystemCacheMaxBytes(80L * 1024L * 1024L);
        Configuration.getInstance().setTileFileSystemCacheTrimBytes(64L * 1024L * 1024L);
        if (Constants.OSM_TILE_URL != null && !Constants.OSM_TILE_URL.trim().isEmpty()) {
            XYTileSource customSource = new XYTileSource(
                    "KoncoDalanCustomTiles",
                    4, 19, 256, ".png",
                    new String[]{Constants.OSM_TILE_URL.trim()},
                    "© OpenStreetMap contributors",
                    new TileSourcePolicy(2, TileSourcePolicy.FLAG_NO_PREVENTIVE));
            mapView.setTileSource(customSource);
        } else {
            mapView.setTileSource(TileSourceFactory.MAPNIK);
        }
        mapView.setMultiTouchControls(true);
        mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        mapView.setMinZoomLevel(4.0);
        mapView.setMaxZoomLevel(20.0);
        mapView.getController().setZoom(16.0);
        mapView.getController().setCenter(new GeoPoint(Constants.DEFAULT_LAT, Constants.DEFAULT_LNG));

        CopyrightOverlay copyrightOverlay = new CopyrightOverlay(context);
        copyrightOverlay.setAlignBottom(false);
        copyrightOverlay.setAlignRight(true);
        mapView.getOverlays().add(copyrightOverlay);

        // Long-press pada peta untuk Drop Pin manual ala Google Maps
        MapEventsOverlay eventsOverlay = new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                return false;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                if (longPressListener != null && p != null) {
                    longPressListener.onMapLongPressed(p.getLatitude(), p.getLongitude());
                    return true;
                }
                return false;
            }
        });
        mapView.getOverlays().add(0, eventsOverlay);
    }

    public void setMemberClickListener(MemberClickListener listener) {
        this.memberClickListener = listener;
    }

    public void setMapLongPressListener(MapLongPressListener listener) {
        this.longPressListener = listener;
    }

    public void centerTo(double lat, double lng) {
        mapView.getController().animateTo(new GeoPoint(lat, lng));
    }

    public void centerToWithZoom(double lat, double lng, double zoom) {
        mapView.getController().animateTo(new GeoPoint(lat, lng), zoom, 450L);
    }

    public void zoomIn() {
        double next = Math.min(20.0, mapView.getZoomLevelDouble() + 1.0);
        mapView.getController().zoomTo(next, 250L);
    }

    public void zoomOut() {
        double next = Math.max(4.0, mapView.getZoomLevelDouble() - 1.0);
        mapView.getController().zoomTo(next, 250L);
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
            myLocationMarker.setIcon(getArrowIcon(Color.parseColor("#3730A3")));
            myLocationMarker.setTitle("Lokasi Saya");
            mapView.getOverlays().add(myLocationMarker);
        }
        myLocationMarker.setEnabled(showMyLocationMarker);
        myLocationMarker.setPosition(new GeoPoint(lat, lng));
        mapView.invalidate();
    }

    public void showPreviewPin(String name, String snippet, double lat, double lng) {
        if (previewPinMarker == null) {
            previewPinMarker = new Marker(mapView);
            previewPinMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            previewPinMarker.setIcon(getPreviewPinIcon());
            mapView.getOverlays().add(previewPinMarker);
        }
        previewPinMarker.setPosition(new GeoPoint(lat, lng));
        previewPinMarker.setTitle(name);
        previewPinMarker.setSnippet(snippet);
        previewPinMarker.setEnabled(true);
        previewPinMarker.showInfoWindow();
        mapView.invalidate();
    }

    public void clearPreviewPin() {
        if (previewPinMarker != null) {
            previewPinMarker.closeInfoWindow();
            previewPinMarker.setEnabled(false);
            mapView.invalidate();
        }
    }

    /**
     * Menampilkan seluruh titik hasil pencarian POI (SPBU, Masjid, Rest Area, Bengkel)
     * secara menyebar di peta. Titik terdekat (index 0) mendapat badge khusus "★ Terdekat",
     * dan setiap titik dapat diketuk langsung untuk melihat detail & memilihnya.
     */
    public void showPoiSearchMarkers(List<PlaceResult> places, PlaceResult selected,
                                     PoiMarkerClickListener clickListener) {
        clearPoiSearchMarkers();
        if (places == null || places.isEmpty()) return;

        for (int i = 0; i < places.size(); i++) {
            PlaceResult p = places.get(i);
            boolean isNearest = (i == 0);
            boolean isSelected = (selected != null && selected == p);

            Marker marker = new Marker(mapView);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            marker.setPosition(new GeoPoint(p.getLat(), p.getLng()));
            marker.setIcon(getNumberedPoiPinIcon(i + 1, isSelected || (selected == null && isNearest)));

            String distStr = RoomCodeUtil.formatDistance(p.getDistanceMeters());
            marker.setTitle((isNearest ? "★ Terdekat: " : "#" + (i + 1) + " ") + p.getName());
            marker.setSnippet(distStr + " dari lokasimu");

            final int idx = i;
            final PlaceResult clicked = p;
            marker.setOnMarkerClickListener((m, mv) -> {
                if (clickListener != null) {
                    clickListener.onPoiMarkerClicked(clicked, idx);
                }
                return true;
            });

            mapView.getOverlays().add(marker);
            poiSearchMarkers.add(marker);
        }
        mapView.invalidate();
    }

    public void clearPoiSearchMarkers() {
        for (Marker m : poiSearchMarkers) {
            m.closeInfoWindow();
            mapView.getOverlays().remove(m);
        }
        poiSearchMarkers.clear();
        mapView.invalidate();
    }

    /**
     * Menyesuaikan kamera agar posisi pengguna dan sebaran titik POI di sekitarnya terlihat merata.
     */
    public void fitUserAndPois(double userLat, double userLng, List<PlaceResult> places) {
        if (places == null || places.isEmpty()) return;
        double north = userLat, south = userLat, east = userLng, west = userLng;
        int count = Math.min(6, places.size());
        for (int i = 0; i < count; i++) {
            PlaceResult p = places.get(i);
            north = Math.max(north, p.getLat());
            south = Math.min(south, p.getLat());
            east = Math.max(east, p.getLng());
            west = Math.min(west, p.getLng());
        }
        double latPad = Math.max(0.004, (north - south) * 0.35);
        double lngPad = Math.max(0.004, (east - west) * 0.35);
        BoundingBox box = new BoundingBox(north + latPad, east + lngPad, south - latPad, west - lngPad);
        mapView.zoomToBoundingBox(box, true, 120);
    }

    /**
     * Pin bernomor 1, 2, 3... sesuai Screen 3 konsep UI:
     * - Pin terpilih / #1: bulatan penuh Royal Indigo dengan ring putih
     * - Pin lainnya: bulatan putih dengan garis tepi Royal Indigo
     */
    private Drawable getNumberedPoiPinIcon(int number, boolean hot) {
        String key = "NUM_" + number + "_" + hot;
        Drawable cached = poiPinCache.get(key);
        if (cached != null) return cached;

        int size = hot ? 84 : 68;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        float cx = size / 2f;
        float cy = size / 2f;
        float radius = (size / 2f) - 7f;

        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(Color.parseColor("#260F172A"));
        canvas.drawCircle(cx, cy + 3f, radius + 2f, shadow);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(hot ? Color.parseColor("#3730A3") : Color.WHITE);
        canvas.drawCircle(cx, cy, radius, fill);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(hot ? Color.WHITE : Color.parseColor("#3730A3"));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(hot ? 6f : 4.5f);
        canvas.drawCircle(cx, cy, radius, stroke);

        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(hot ? Color.WHITE : Color.parseColor("#3730A3"));
        txt.setTextSize(hot ? 30f : 24f);
        txt.setFakeBoldText(true);
        txt.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = txt.getFontMetrics();
        canvas.drawText(String.valueOf(number), cx, cy - (fm.ascent + fm.descent) / 2f, txt);

        Drawable d = new BitmapDrawable(context.getResources(), bitmap);
        poiPinCache.put(key, d);
        return d;
    }

    private Drawable getPoiPinIcon(String category, boolean isNearest, boolean isSelected) {
        String normCat = category != null ? category.toUpperCase(Locale.US) : "PLACE";
        String key = normCat + "_" + isNearest + "_" + isSelected;
        Drawable cached = poiPinCache.get(key);
        if (cached != null) return cached;

        int baseColor;
        String code;
        switch (normCat) {
            case "SPBU":
                baseColor = Color.parseColor("#DC2626");
                code = "BBM";
                break;
            case "MASJID":
                baseColor = Color.parseColor("#0F766E");
                code = "MSJ";
                break;
            case "REST_AREA":
                baseColor = Color.parseColor("#B45309");
                code = "MKN";
                break;
            case "BENGKEL":
                baseColor = Color.parseColor("#475569");
                code = "BKL";
                break;
            default:
                baseColor = Color.parseColor("#0284C7");
                code = "PIN";
                break;
        }

        if (isNearest) {
            // Pin spesial titik paling dekat dengan label pill "★ Terdekat"
            String label = "★ Terdekat";
            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(24f);
            textPaint.setFakeBoldText(true);
            textPaint.setTextAlign(Paint.Align.CENTER);

            int pillW = Math.max(150, (int) Math.ceil(textPaint.measureText(label)) + 36);
            int pillH = 52;
            int pointerH = 16;
            int totalH = pillH + pointerH + 6;
            Bitmap bitmap = Bitmap.createBitmap(pillW, totalH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);

            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setColor(baseColor);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(isSelected ? Color.parseColor("#FDE047") : Color.WHITE);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(isSelected ? 6f : 4f);

            RectF rect = new RectF(4f, 4f, pillW - 4f, pillH);
            canvas.drawRoundRect(rect, 24f, 24f, bg);
            canvas.drawRoundRect(rect, 24f, 24f, stroke);

            Path tail = new Path();
            tail.moveTo(pillW / 2f - 10f, pillH - 1f);
            tail.lineTo(pillW / 2f + 10f, pillH - 1f);
            tail.lineTo(pillW / 2f, pillH + pointerH);
            tail.close();
            canvas.drawPath(tail, bg);

            canvas.drawText(label, pillW / 2f, pillH / 2f + 10f, textPaint);
            Drawable d = new BitmapDrawable(context.getResources(), bitmap);
            poiPinCache.put(key, d);
            return d;
        }

        // Pin sebaran untuk titik lainnya (lebih besar & highlight emas jika sedang dipilih)
        int w = isSelected ? 74 : 58;
        int h = isSelected ? 88 : 70;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        float cx = w / 2f;
        float cy = isSelected ? 32f : 26f;
        float r = isSelected ? 26f : 20f;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(baseColor);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(isSelected ? Color.parseColor("#FDE047") : Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(isSelected ? 6f : 4f);

        Path tail = new Path();
        tail.moveTo(cx - r * 0.55f, cy + r * 0.65f);
        tail.lineTo(cx + r * 0.55f, cy + r * 0.65f);
        tail.lineTo(cx, h - 4f);
        tail.close();
        canvas.drawPath(tail, fill);

        canvas.drawCircle(cx, cy, r, fill);
        canvas.drawCircle(cx, cy, r, stroke);

        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(Color.WHITE);
        txt.setTextSize(isSelected ? 19f : 15f);
        txt.setFakeBoldText(true);
        txt.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = txt.getFontMetrics();
        canvas.drawText(code, cx, cy - (fm.ascent + fm.descent) / 2f, txt);

        Drawable d = new BitmapDrawable(context.getResources(), bitmap);
        poiPinCache.put(key, d);
        return d;
    }

    public void setDestinationMarker(String name, double lat, double lng) {
        clearPreviewPin();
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
        destinationIconCache = buildTeardropPin(Color.parseColor("#3730A3"), Color.parseColor("#F59E0B"));
        return destinationIconCache;
    }

    private Drawable getPreviewPinIcon() {
        if (previewPinIconCache != null) return previewPinIconCache;
        previewPinIconCache = buildTeardropPin(Color.parseColor("#B45309"), Color.WHITE);
        return previewPinIconCache;
    }

    private Drawable buildTeardropPin(int mainColor, int dotColor) {
        int w = 60, h = 74;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(mainColor);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(4.5f);

        canvas.drawCircle(w / 2f, 26f, 21f, fill);
        canvas.drawCircle(w / 2f, 26f, 21f, stroke);
        Path tail = new Path();
        tail.moveTo(w / 2f - 14f, 39f);
        tail.lineTo(w / 2f + 14f, 39f);
        tail.lineTo(w / 2f, h - 4f);
        tail.close();
        canvas.drawPath(tail, fill);

        Paint centerDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        centerDot.setColor(dotColor);
        canvas.drawCircle(w / 2f, 26f, 8.5f, centerDot);

        return new BitmapDrawable(context.getResources(), bitmap);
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

    private Drawable getRiderBadgeIcon(String initials, int fillColor) {
        String key = initials + "_" + fillColor;
        Drawable cached = riderBadgeCache.get(key);
        if (cached != null) return cached;

        int size = 84;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        pointerPaint.setColor(fillColor);
        Path pointer = new Path();
        pointer.moveTo(size / 2f, 2f);
        pointer.lineTo(size / 2f - 11f, 20f);
        pointer.lineTo(size / 2f + 11f, 20f);
        pointer.close();
        canvas.drawPath(pointer, pointerPaint);

        float cx = size / 2f;
        float cy = size / 2f + 6f;
        float radius = 26f;

        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setColor(fillColor);
        canvas.drawCircle(cx, cy, radius, fillPaint);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(5f);
        canvas.drawCircle(cx, cy, radius, strokePaint);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(23f);
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(initials, cx, textY, textPaint);

        Drawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        riderBadgeCache.put(key, drawable);
        return drawable;
    }

    private String extractInitials(String name) {
        if (name == null || name.trim().isEmpty()) return "R";
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.US);
        }
        String single = parts[0];
        return single.substring(0, Math.min(2, single.length())).toUpperCase(Locale.US);
    }

    public void setDarkMode(boolean isDark) {
        if (isDark) {
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(TilesOverlay.INVERT_COLORS);
        } else {
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(null);
        }
        mapView.invalidate();
    }

    private String formatOfflineAgeLabel(long lastUpdatedMs, long nowMs) {
        if (lastUpdatedMs <= 0L) return "Offline • posisi terakhir";
        long elapsedMin = Math.max(1L, (nowMs - lastUpdatedMs) / 60_000L);
        String ago = elapsedMin >= 60L
                ? (elapsedMin / 60L) + " jam lalu"
                : elapsedMin + " mnt lalu";
        return "Offline • " + ago + " (" + timeFormat.format(new Date(lastUpdatedMs)) + ")";
    }

    /**
     * Pre-cache ringan tile peta sepanjang koridor rute (zoom 13–15, maks 220 tile)
     * agar peta tetap terbaca saat melintasi area blank spot.
     */
    public void precacheRouteCorridor(List<GeoPoint> routePoints, @androidx.annotation.Nullable OfflineCacheCallback callback) {
        if (routePoints == null || routePoints.size() < 2) return;
        ArrayList<GeoPoint> sampled = new ArrayList<>();
        int stride = Math.max(1, routePoints.size() / 40);
        for (int i = 0; i < routePoints.size(); i += stride) {
            sampled.add(routePoints.get(i));
        }
        GeoPoint last = routePoints.get(routePoints.size() - 1);
        if (sampled.get(sampled.size() - 1) != last) sampled.add(last);

        try {
            CacheManager cacheManager = new CacheManager(mapView);
            BoundingBox bounds = BoundingBox.fromGeoPoints(sampled);
            int estimate = cacheManager.possibleTilesInArea(bounds, 13, 15);
            if (estimate <= 0 || estimate > 220) {
                if (callback != null) callback.onCacheFinished(false);
                return;
            }
            cacheManager.downloadAreaAsyncNoUI(context, sampled, 13, 15, new CacheManager.CacheManagerCallback() {
                @Override public void onTaskComplete() {
                    if (callback != null) callback.onCacheFinished(true);
                }
                @Override public void updateProgress(int progress, int currentZoomLevel, int zoomMin, int zoomMax) {}
                @Override public void downloadStarted() {}
                @Override public void setPossibleTilesInArea(int total) {}
                @Override public void onTaskFailed(int errors) {
                    if (callback != null) callback.onCacheFinished(false);
                }
            });
        } catch (Exception ignored) {
            // TileSource publik tertentu melarang bulk pre-cache (TileSourcePolicyException); fallback ke cache on-demand
            if (callback != null) callback.onCacheFinished(false);
        }
    }

    public static long clearOfflineTileCache(Context context) {
        java.io.File cacheDir = Configuration.getInstance().getOsmdroidTileCache(context);
        long freed = deleteDirContents(cacheDir);
        return freed;
    }

    public static double getOfflineTileCacheSizeMb(Context context) {
        java.io.File cacheDir = Configuration.getInstance().getOsmdroidTileCache(context);
        return computeDirBytes(cacheDir) / (1024.0 * 1024.0);
    }

    private static long computeDirBytes(java.io.File dir) {
        if (dir == null || !dir.exists()) return 0L;
        if (dir.isFile()) return dir.length();
        long sum = 0L;
        java.io.File[] files = dir.listFiles();
        if (files != null) {
            for (java.io.File f : files) sum += computeDirBytes(f);
        }
        return sum;
    }

    private static long deleteDirContents(java.io.File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return 0L;
        long freed = 0L;
        java.io.File[] files = dir.listFiles();
        if (files != null) {
            for (java.io.File f : files) {
                if (f.isDirectory()) {
                    freed += deleteDirContents(f);
                    f.delete();
                } else {
                    freed += f.length();
                    f.delete();
                }
            }
        }
        return freed;
    }

    public void setSweeperUid(String sweeperUid) {
        this.sweeperUid = sweeperUid;
    }

    public void updateMemberMarkers(List<Member> members) {
        long now = FirebaseRoomManager.currentServerTimeMs();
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

            boolean isSignalLost = ConvoyMonitor.isStaleMember(m, now);
            int color;
            String statusLabel;
            if (isSignalLost) {
                color = Color.parseColor("#64748B");
                statusLabel = formatOfflineAgeLabel(m.getLastUpdated(), now);
            } else if (Constants.STATUS_SOS.equals(m.getStatus())) {
                color = Color.parseColor("#B91C1C");
                statusLabel = "DARURAT SOS";
            } else if (Constants.STATUS_STOPPED.equals(m.getStatus())
                    || Constants.STATUS_LOW_FUEL.equals(m.getStatus())
                    || Constants.STATUS_REST_REQ.equals(m.getStatus())) {
                color = Color.parseColor("#B45309");
                statusLabel = "Berhenti/Kendala";
            } else {
                boolean isSweeper = sweeperUid != null && sweeperUid.equals(m.getUid());
                color = isSweeper ? Color.parseColor("#6D28D9") : Color.parseColor("#3730A3");
                statusLabel = isSweeper ? "SWEEPER (OK)" : "Aktif";
            }

            marker.setIcon(getRiderBadgeIcon(extractInitials(m.getName()), color));
            marker.setPosition(new GeoPoint(m.getLat(), m.getLng()));
            marker.setRotation(m.getBearing());
            String roleTag = (sweeperUid != null && sweeperUid.equals(m.getUid())) ? " [SWEEPER]" : "";
            marker.setTitle(m.getName() + roleTag + " (" + m.getVehicleType() + ")");
            marker.setSnippet("Kecepatan: " + Math.round(m.getSpeed()) + " km/j • " + statusLabel);

            final Member clickedMember = m;
            marker.setOnMarkerClickListener((clickedMarker, map) -> {
                clickedMarker.showInfoWindow();
                if (memberClickListener != null) {
                    memberClickListener.onMemberMarkerClicked(clickedMember);
                }
                return true;
            });
        }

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
        for (Marker old : transitMarkers.values()) {
            mapView.getOverlays().remove(old);
        }
        transitMarkers.clear();

        for (TransitPoint tp : transits) {
            if (!"APPROVED".equals(tp.getStatus())) continue;
            Marker marker = new Marker(mapView);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            String shortName = tp.getName() != null ? tp.getName() : "Singgah";
            if (shortName.length() > 18) shortName = shortName.substring(0, 18) + "…";
            marker.setIcon(getTransitBadgeIcon(shortName));
            marker.setPosition(new GeoPoint(tp.getLat(), tp.getLng()));
            marker.setTitle("Singgah: " + tp.getName());
            marker.setSnippet("Kategori: " + tp.getCategory() + " • Diusulkan " + tp.getRequestedByName());
            mapView.getOverlays().add(marker);
            transitMarkers.put(tp.getId(), marker);
        }
        mapView.invalidate();
    }

    private Drawable getTransitBadgeIcon(String shortName) {
        Drawable cached = transitBadgeCache.get(shortName);
        if (cached != null) return cached;

        String label = "★ " + shortName;
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(25f);
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);

        int padX = 22;
        int pillW = Math.max(150, (int) Math.ceil(textPaint.measureText(label)) + padX * 2);
        int pillH = 52;
        int pointerH = 14;
        int totalH = pillH + pointerH + 4;

        Bitmap bitmap = Bitmap.createBitmap(pillW, totalH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(Color.parseColor("#B45309"));
        bgPaint.setStyle(Paint.Style.FILL);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(4f);

        RectF rect = new RectF(3f, 3f, pillW - 3f, pillH - 1f);
        canvas.drawRoundRect(rect, 24f, 24f, bgPaint);
        canvas.drawRoundRect(rect, 24f, 24f, strokePaint);

        Path pointer = new Path();
        pointer.moveTo(pillW / 2f - 10f, pillH - 2f);
        pointer.lineTo(pillW / 2f + 10f, pillH - 2f);
        pointer.lineTo(pillW / 2f, pillH + pointerH);
        pointer.close();
        canvas.drawPath(pointer, bgPaint);

        canvas.drawText(label, pillW / 2f, pillH / 2f + 9f, textPaint);

        Drawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        transitBadgeCache.put(shortName, drawable);
        return drawable;
    }

    public void updateHazardMarkers(List<Hazard> hazards) {
        for (Marker old : hazardMarkers.values()) {
            mapView.getOverlays().remove(old);
        }
        hazardMarkers.clear();

        for (Hazard h : hazards) {
            Marker marker = new Marker(mapView);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            String type = (h.getType() != null && !h.getType().isEmpty()) ? h.getType() : "HAZARD";
            marker.setIcon(getHazardBadgeIcon(type));
            marker.setPosition(new GeoPoint(h.getLat(), h.getLng()));
            marker.setTitle("Hambatan: " + type);
            String jam = h.getTimestamp() > 0 ? timeFormat.format(new Date(h.getTimestamp())) : "-";
            marker.setSnippet("Dilaporkan oleh " + h.getReportedBy() + " (" + jam + ")");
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
                : ("HUJAN".equals(type) ? Color.parseColor("#0284C7") : Color.parseColor("#EA580C"));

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

    public void clearActiveRoute() {
        if (activeRouteLine != null) {
            mapView.getOverlays().remove(activeRouteLine);
            activeRouteLine = null;
        }
        if (activeRouteCasing != null) {
            mapView.getOverlays().remove(activeRouteCasing);
            activeRouteCasing = null;
        }
        if (secondaryRouteLine != null) {
            mapView.getOverlays().remove(secondaryRouteLine);
            secondaryRouteLine = null;
        }
        if (secondaryRouteCasing != null) {
            mapView.getOverlays().remove(secondaryRouteCasing);
            secondaryRouteCasing = null;
        }
        if (destinationMarker != null) {
            destinationMarker.setEnabled(false);
        }
        mapView.invalidate();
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
        clearActiveRoute();
        clearCatchUpRoute();
        clearPreviewPin();
        clearPoiSearchMarkers();
        setShowMyLocationMarker(true);
        mapView.invalidate();
    }

    /**
     * Garis rute utama 2-lapis (Royal Indigo penuh + casing gelap).
     */
    public void drawRoute(List<GeoPoint> points) {
        drawRouteWithPriorityLeg(points, null);
    }

    /**
     * Garis rute 2-segmen untuk perjalanan dengan titik singgah:
     * - primaryPoints (Posisi sekarang -> Singgah): Royal Indigo penuh (prioritas utama).
     * - secondaryPoints (Singgah -> Tujuan Akhir): shade redup / semi-transparan agar fokus tetap ke titik prioritas.
     */
    public void drawRouteWithPriorityLeg(List<GeoPoint> primaryPoints, List<GeoPoint> secondaryPoints) {
        if (activeRouteLine != null) mapView.getOverlays().remove(activeRouteLine);
        if (activeRouteCasing != null) mapView.getOverlays().remove(activeRouteCasing);
        if (secondaryRouteLine != null) mapView.getOverlays().remove(secondaryRouteLine);
        if (secondaryRouteCasing != null) mapView.getOverlays().remove(secondaryRouteCasing);
        activeRouteLine = null;
        activeRouteCasing = null;
        secondaryRouteLine = null;
        secondaryRouteCasing = null;

        int insertIdx = 0;

        // 1. Segmen Lanjutan (Singgah -> Tujuan Akhir) — shade diredupkan (~35% opacity)
        if (secondaryPoints != null && secondaryPoints.size() >= 2) {
            secondaryRouteCasing = new Polyline();
            secondaryRouteCasing.setPoints(secondaryPoints);
            secondaryRouteCasing.getOutlinePaint().setColor(Color.parseColor("#331E1B4B"));
            secondaryRouteCasing.getOutlinePaint().setStrokeWidth(14f);
            secondaryRouteCasing.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
            secondaryRouteCasing.getOutlinePaint().setStrokeJoin(Paint.Join.ROUND);

            secondaryRouteLine = new Polyline();
            secondaryRouteLine.setPoints(secondaryPoints);
            secondaryRouteLine.getOutlinePaint().setColor(Color.parseColor("#594338CA"));
            secondaryRouteLine.getOutlinePaint().setStrokeWidth(9f);
            secondaryRouteLine.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
            secondaryRouteLine.getOutlinePaint().setStrokeJoin(Paint.Join.ROUND);

            mapView.getOverlays().add(insertIdx++, secondaryRouteCasing);
            mapView.getOverlays().add(insertIdx++, secondaryRouteLine);
        }

        // 2. Segmen Prioritas (Posisi sekarang -> Singgah / Tujuan Utama) — warna penuh
        if (primaryPoints != null && primaryPoints.size() >= 2) {
            activeRouteCasing = new Polyline();
            activeRouteCasing.setPoints(primaryPoints);
            activeRouteCasing.getOutlinePaint().setColor(Color.parseColor("#1E1B4B"));
            activeRouteCasing.getOutlinePaint().setStrokeWidth(18f);
            activeRouteCasing.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
            activeRouteCasing.getOutlinePaint().setStrokeJoin(Paint.Join.ROUND);

            activeRouteLine = new Polyline();
            activeRouteLine.setPoints(primaryPoints);
            activeRouteLine.getOutlinePaint().setColor(Color.parseColor("#4338CA"));
            activeRouteLine.getOutlinePaint().setStrokeWidth(11f);
            activeRouteLine.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
            activeRouteLine.getOutlinePaint().setStrokeJoin(Paint.Join.ROUND);

            mapView.getOverlays().add(insertIdx++, activeRouteCasing);
            mapView.getOverlays().add(insertIdx, activeRouteLine);
        }
        mapView.invalidate();
    }

    public void drawCatchUpRoute(List<GeoPoint> points) {
        clearCatchUpRoute();
        if (points == null || points.size() < 2) return;
        catchUpRouteLine = new Polyline();
        catchUpRouteLine.setPoints(points);
        Paint p = catchUpRouteLine.getOutlinePaint();
        p.setColor(Color.parseColor("#B45309"));
        p.setStrokeWidth(10f);
        p.setPathEffect(new DashPathEffect(new float[]{24f, 14f}, 0f));
        mapView.getOverlays().add(Math.min(2, mapView.getOverlays().size()), catchUpRouteLine);
        mapView.invalidate();
    }

    public void clearCatchUpRoute() {
        if (catchUpRouteLine != null) {
            mapView.getOverlays().remove(catchUpRouteLine);
            catchUpRouteLine = null;
            mapView.invalidate();
        }
    }
}
