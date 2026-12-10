package com.koncodalan.ui;

import android.graphics.Color;
import androidx.annotation.DrawableRes;
import com.koncodalan.R;
import java.util.Locale;

/** Ikon & warna kategori POI (SPBU, Masjid, Rest Area, Bengkel, Umum) yang dipakai lintas layar. */
public final class PoiCategoryStyle {

    private PoiCategoryStyle() {}

    private static String norm(String category) {
        return category != null ? category.trim().toUpperCase(Locale.US) : "";
    }

    @DrawableRes
    public static int iconRes(String category) {
        switch (norm(category)) {
            case "SPBU": return R.drawable.ic_gas;
            case "MASJID": return R.drawable.ic_mosque;
            case "REST_AREA": return R.drawable.ic_rest;
            case "BENGKEL": return R.drawable.ic_wrench;
            default: return R.drawable.ic_map;
        }
    }

    public static int color(String category) {
        switch (norm(category)) {
            case "SPBU": return Color.parseColor("#B45309");
            case "MASJID": return Color.parseColor("#059669");
            case "REST_AREA": return Color.parseColor("#3730A3");
            case "BENGKEL": return Color.parseColor("#7C3AED");
            default: return Color.parseColor("#3730A3");
        }
    }
}
