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

/**
 * Thème et petits composants de l'interface (sans bibliothèque externe).
 *
 * La palette est celle de la fenêtre Echos du PC (echos/verre_hud.py) : même fond nuit, mêmes cartes,
 * même accent violet, et le rose de Seraya. Les deux écrans se ressemblent, du téléphone à l'ordinateur.
 */
final class Ui {
    static final int BG = 0xFF0A0912;          // FOND : la page
    static final int SURFACE = 0xFF16142A;     // FOND2 : le verre des cartes
    static final int SURFACE2 = 0xFF1E1B36;    // FOND3 : les creux (saisie, pistes)
    static final int BORDER = 0xFF2C2648;      // BORD
    static final int ACCENT = 0xFFA58CFF;      // l'accent d'Echos
    static final int ACCENT_DARK = 0xFF4A3D8F; // le bord d'une carte mise en avant
    static final int ON_ACCENT = 0xFF15102A;   // le texte posé sur l'accent
    static final int TEXT = 0xFFEFEDF8;
    static final int MUTED = 0xFF9A94B8;       // SOURD
    static final int DIM = 0xFF635D80;         // MUET
    static final int OK = 0xFF54D6A0;
    static final int WARN = 0xFFF0B347;        // ATTENTION
    static final int DANGER = 0xFFFF6B85;      // ROUGE
    static final int ROSE = 0xFFFF8FC0;        // Seraya
    static final int BLUE = 0xFFA8D8FF;        // la voix, l'écoute

    interface OnSegment {
        void pick(int index);
    }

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
        b.setTextColor(primary ? ON_ACCENT : TEXT);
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

    /**
     * Contrôle à segments, comme celui de la fenêtre Echos : une piste, autant de cases que de libellés, la case
     * courante remplie de sa teinte. {@code tints} : une teinte par case (la dernière vaut pour les suivantes).
     */
    static LinearLayout segments(Context c, String[] labels, int[] tints, int selected, OnSegment listener) {
        LinearLayout row = new LinearLayout(c);
        row.setBackground(outlined(c, SURFACE, BORDER, 20));
        row.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView t = text(c, labels[i], labels.length > 4 ? 12 : 14, MUTED);   // cinq cases et plus : plus petit, pour tenir
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(c, 2), dp(c, 8), dp(c, 2), dp(c, 8));
            t.setTag(tints[Math.min(i, tints.length - 1)]);
            t.setOnClickListener(v -> listener.pick(index));
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        select(row, selected);
        return row;
    }

    /** Change la case courante d'un contrôle à segments ; {@code selected} négatif : aucune. */
    static void select(LinearLayout row, int selected) {
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView t = (TextView) row.getChildAt(i);
            boolean on = i == selected;
            t.setBackground(on ? rounded(t.getContext(), (Integer) t.getTag(), 17) : null);
            t.setTextColor(on ? ON_ACCENT : MUTED);
            t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    /** Champ de saisie dans un creux, comme la saisie en pilule de la fenêtre Echos. */
    static android.widget.EditText field(Context c, String hint, int maxLines) {
        android.widget.EditText e = new android.widget.EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setMaxLines(maxLines);
        e.setBackground(outlined(c, SURFACE2, BORDER, 16));
        e.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        return e;
    }

    /**
     * Tuile cliquable, de même largeur que ses voisines de rangée : un titre et, dessous, une ligne d'état.
     * Rend la ligne d'état, que l'écran met à jour.
     */
    static TextView tile(Context c, LinearLayout row, String title, boolean last, View.OnClickListener l) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), outlined(c, SURFACE, BORDER, 14), null));
        box.setPadding(dp(c, 12), dp(c, 8), dp(c, 8), dp(c, 9));
        box.setOnClickListener(l);
        box.addView(bold(c, title, 14, TEXT));
        TextView state = text(c, "", 12, MUTED);
        state.setSingleLine(true);
        box.addView(state);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = last ? 0 : dp(c, 8);
        row.addView(box, lp);
        return state;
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
