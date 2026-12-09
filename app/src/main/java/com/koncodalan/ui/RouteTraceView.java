package com.koncodalan.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import org.osmdroid.util.GeoPoint;

/**
 * Layar 18 — Visualisasi Jejak Rute (Route Trace) ala Strava di dalam Kartu Story 9:16.
 * Menggambar garis rute indigo bercahaya (#818CF8 + glow #59818CF8), titik berangkat hijau (#10B981),
 * dan titik tujuan emas (#F59E0B). Jika titik GPS nyata tidak tersedia (riwayat lama),
 * menampilkan siluet jalur touring melengkung yang proporsional.
 */
public class RouteTraceView extends View {

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path routePath = new Path();

    private final List<GeoPoint> routePoints = new ArrayList<>();
    private float density = 1f;

    public RouteTraceView(Context context) {
        super(context);
        init(context);
    }

    public RouteTraceView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RouteTraceView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setColor(Color.parseColor("#59818CF8"));
        glowPaint.setStrokeWidth(11f * density);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);

        routePaint.setStyle(Paint.Style.STROKE);
        routePaint.setColor(Color.parseColor("#818CF8"));
        routePaint.setStrokeWidth(4.5f * density);
        routePaint.setStrokeCap(Paint.Cap.ROUND);
        routePaint.setStrokeJoin(Paint.Join.ROUND);

        startFillPaint.setStyle(Paint.Style.FILL);
        startFillPaint.setColor(Color.parseColor("#10B981"));

        endFillPaint.setStyle(Paint.Style.FILL);
        endFillPaint.setColor(Color.parseColor("#F59E0B"));

        dotStrokePaint.setStyle(Paint.Style.STROKE);
        dotStrokePaint.setColor(Color.WHITE);
        dotStrokePaint.setStrokeWidth(2.4f * density);
    }

    public void setRoutePoints(@Nullable List<GeoPoint> points) {
        routePoints.clear();
        if (points != null && points.size() >= 2) {
            // Downsample maks 64 titik agar rendering PNG tetap halus & ringan
            int step = Math.max(1, points.size() / 64);
            for (int i = 0; i < points.size(); i += step) {
                routePoints.add(points.get(i));
            }
            GeoPoint last = points.get(points.size() - 1);
            if (routePoints.get(routePoints.size() - 1) != last) {
                routePoints.add(last);
            }
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padX = 24f * density;
        float padTop = 22f * density;
        float padBottom = 34f * density; // ruang untuk caption timeline di kiri bawah
        float drawW = Math.max(1f, w - padX * 2f);
        float drawH = Math.max(1f, h - padTop - padBottom);

        routePath.reset();
        float startX;
        float startY;
        float endX;
        float endY;

        if (routePoints.size() >= 2) {
            double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
            double minLng = Double.MAX_VALUE, maxLng = -Double.MAX_VALUE;
            for (GeoPoint p : routePoints) {
                if (p.getLatitude() < minLat) minLat = p.getLatitude();
                if (p.getLatitude() > maxLat) maxLat = p.getLatitude();
                if (p.getLongitude() < minLng) minLng = p.getLongitude();
                if (p.getLongitude() > maxLng) maxLng = p.getLongitude();
            }
            double spanLat = Math.max(0.0005, maxLat - minLat);
            double spanLng = Math.max(0.0005, maxLng - minLng);
            double scale = Math.min(drawW / spanLng, drawH / spanLat);
            float offsetX = padX + (float) ((drawW - spanLng * scale) * 0.5);
            float offsetY = padTop + (float) ((drawH - spanLat * scale) * 0.5);

            GeoPoint first = routePoints.get(0);
            startX = offsetX + (float) ((first.getLongitude() - minLng) * scale);
            startY = offsetY + (float) ((maxLat - first.getLatitude()) * scale);
            routePath.moveTo(startX, startY);

            float prevX = startX;
            float prevY = startY;
            for (int i = 1; i < routePoints.size(); i++) {
                GeoPoint p = routePoints.get(i);
                float x = offsetX + (float) ((p.getLongitude() - minLng) * scale);
                float y = offsetY + (float) ((maxLat - p.getLatitude()) * scale);
                routePath.quadTo(prevX, prevY, (prevX + x) * 0.5f, (prevY + y) * 0.5f);
                prevX = x;
                prevY = y;
            }
            endX = prevX;
            endY = prevY;
            routePath.lineTo(endX, endY);
        } else {
            // Siluet touring melengkung elegan (skala dari SVG konsep Layar 18: 300x175)
            float sx = drawW / 246f;
            float sy = drawH / 117f;
            startX = padX;
            startY = padTop + 117f * sy;
            endX = padX + 246f * sx;
            endY = padTop;

            routePath.moveTo(startX, startY);
            routePath.cubicTo(
                    padX + 40f * sx, padTop + 112f * sy,
                    padX + 54f * sx, padTop + 67f * sy,
                    padX + 100f * sx, padTop + 72f * sy);
            routePath.cubicTo(
                    padX + 144f * sx, padTop + 77f * sy,
                    padX + 157f * sx, padTop + 24f * sy,
                    padX + 196f * sx, padTop + 34f * sy);
            routePath.cubicTo(
                    padX + 226f * sx, padTop + 42f * sy,
                    padX + 232f * sx, padTop + 6f * sy,
                    endX, endY);
        }

        canvas.drawPath(routePath, glowPaint);
        canvas.drawPath(routePath, routePaint);

        float dotR = 6.5f * density;
        canvas.drawCircle(startX, startY, dotR, startFillPaint);
        canvas.drawCircle(startX, startY, dotR, dotStrokePaint);

        canvas.drawCircle(endX, endY, dotR, endFillPaint);
        canvas.drawCircle(endX, endY, dotR, dotStrokePaint);
    }
}
