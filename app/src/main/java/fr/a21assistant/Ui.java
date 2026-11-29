package fr.a21assistant;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Thème et petits composants de l'interface (sans bibliothèque externe). */
final class Ui {
    static final int BG = 0xFF0B1220;
    static final int SURFACE = 0xFF151F32;
    static final int SURFACE2 = 0xFF1E2A42;
    static final int BORDER = 0xFF2A3854;
    static final int ACCENT = 0xFF2DD4BF;
    static final int ACCENT_DARK = 0xFF115E59;
    static final int TEXT = 0xFFF1F5F9;
    static final int MUTED = 0xFF94A3B8;
    static final int OK = 0xFF34D399;
    static final int WARN = 0xFFFBBF24;
    static final int DANGER = 0xFFF87171;

    private Ui() { }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static GradientDrawable outlined(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable d = rounded(c, fill, radiusDp);
        d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView bold(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Bouton plein (accent) ou discret (contour). */
    static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? BG : TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable shape = primary ? rounded(c, ACCENT, 14) : outlined(c, SURFACE2, BORDER, 14);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        b.setMinHeight(dp(c, 46));
        b.setStateListAnimator(null);
        return b;
    }

    /** Bouton rond (micro, envoyer). */
    static Button round(Context c, String label, int fill, int textColor, int sizeDp) {
        Button b = new Button(c);
        b.setText(label);
        b.setTextSize(sizeDp >= 56 ? 24 : 18);
        b.setTextColor(textColor);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, 0, 0, 0);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), d, null));
        b.setStateListAnimator(null);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return b;
    }

    /** Pastille cliquable (suggestions). */
    static TextView chip(Context c, String label, View.OnClickListener l) {
        TextView t = text(c, label, 14, TEXT);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), outlined(c, SURFACE, BORDER, 18), null));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }

    /** Petit badge coloré (risque, état). */
    static TextView badge(Context c, String label, int color) {
        TextView t = bold(c, label, 12, color);
        t.setBackground(outlined(c, (color & 0x00FFFFFF) | 0x22000000, color, 10));
        t.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
        return t;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(outlined(c, SURFACE, BORDER, 18));
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        return l;
    }

    static LinearLayout.LayoutParams matchWrap(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }
}
