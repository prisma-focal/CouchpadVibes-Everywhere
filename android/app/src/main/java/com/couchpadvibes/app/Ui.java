package com.couchpadvibes.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

/** Colours and tiny view helpers (the UI is built in code). */
final class Ui {
    static final int BG = 0xFF14121C;
    static final int SURFACE = 0xFF211E2D;
    static final int SURFACE2 = 0xFF2D2940;
    static final int SURFACE3 = 0xFF3A3552;
    static final int FG = 0xFFEDEAF7;
    static final int DIM = 0xFF9C97B3;
    static final int ACCENT = 0xFF7C5CFF;
    static final int ACCENT_DIM = 0xFF4B3A99;
    static final int GOOD = 0xFF3DD68C;
    static final int WARN = 0xFFFFB454;
    static final int BAD = 0xFFFF6B6B;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    static GradientDrawable outline(int fill, int stroke, float radiusPx, int strokePx) {
        GradientDrawable d = round(fill, radiusPx);
        d.setStroke(strokePx, stroke);
        return d;
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static TextView bold(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** A pill-shaped tappable label. */
    static TextView chip(Context c, CharSequence label) {
        TextView t = text(c, label, 14, FG);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(c, 44));
        t.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        t.setBackground(round(SURFACE2, dp(c, 10)));
        t.setClickable(true);
        return t;
    }

    static TextView primaryButton(Context c, CharSequence label) {
        TextView t = bold(c, label, 16, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        t.setBackground(round(ACCENT, dp(c, 14)));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }
}
