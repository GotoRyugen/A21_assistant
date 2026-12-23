package fr.a21assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Courbe de la fréquence cardiaque : un point par mesure, le temps en abscisse, les battements
 * par minute en ordonnée. Dessinée à la main, sans bibliothèque.
 *
 * Deux mesures séparées de plus de vingt minutes ne sont pas reliées : la montre n'était pas
 * portée, ou ne mesurait pas, et un trait laisserait croire le contraire.
 */
final class HeartChartView extends View {
    private static final long GAP_SECONDS = 20 * 60;

    private final List<long[]> points = new ArrayList<>();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.FRANCE);
    private final float density;

    HeartChartView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        line.setColor(Ui.ACCENT);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2f * density);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        dot.setColor(Ui.ACCENT);
        grid.setColor(Ui.BORDER);
        grid.setStrokeWidth(density);
        label.setColor(Ui.MUTED);
        label.setTextSize(11f * density);
    }

    /** {@code values} : paires (instant en secondes, déjà recalé sur le téléphone ; battements par minute). */
    void setPoints(List<long[]> values) {
        points.clear();
        if (values != null) points.addAll(values);
        setContentDescription(describe());
        invalidate();
    }

    private String describe() {
        if (points.isEmpty()) return "Courbe de fréquence cardiaque : aucune mesure.";
        long low = Long.MAX_VALUE;
        long high = 0;
        for (long[] p : points) {
            low = Math.min(low, p[1]);
            high = Math.max(high, p[1]);
        }
        return "Courbe de fréquence cardiaque : " + points.size() + " mesures, de " + low + " à " + high
                + " battements par minute, entre " + clock.format(new Date(points.get(0)[0] * 1000)) + " et "
                + clock.format(new Date(points.get(points.size() - 1)[0] * 1000)) + ".";
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (int) (170 * density));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = 34 * density;
        float right = getWidth() - 8 * density;
        float top = 10 * density;
        float bottom = getHeight() - 22 * density;
        if (points.isEmpty() || right <= left || bottom <= top) {
            label.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Pas encore de fréquence cardiaque à tracer", getWidth() / 2f, getHeight() / 2f, label);
            return;
        }
        long firstTime = points.get(0)[0];
        long lastTime = points.get(points.size() - 1)[0];
        long low = Long.MAX_VALUE;
        long high = 0;
        for (long[] p : points) {
            low = Math.min(low, p[1]);
            high = Math.max(high, p[1]);
        }
        // Échelle arrondie à la dizaine, avec au moins vingt battements de hauteur.
        long floor = Math.max(0, (low / 10) * 10 - 10);
        long ceiling = ((high + 9) / 10) * 10 + 10;
        if (ceiling - floor < 20) ceiling = floor + 20;
        long span = Math.max(60, lastTime - firstTime);

        label.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= 2; i++) {
            long value = floor + (ceiling - floor) * i / 2;
            float y = bottom - (bottom - top) * i / 2f;
            canvas.drawLine(left, y, right, y, grid);
            canvas.drawText(String.valueOf(value), left - 6 * density, y + 4 * density, label);
        }
        label.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(clock.format(new Date(firstTime * 1000)), left, getHeight() - 6 * density, label);
        label.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(clock.format(new Date(lastTime * 1000)), right, getHeight() - 6 * density, label);

        Path path = new Path();
        long previous = Long.MIN_VALUE;
        for (long[] p : points) {
            float x = left + (right - left) * (p[0] - firstTime) / (float) span;
            float y = bottom - (bottom - top) * (p[1] - floor) / (float) (ceiling - floor);
            if (previous == Long.MIN_VALUE || p[0] - previous > GAP_SECONDS) path.moveTo(x, y);
            else path.lineTo(x, y);
            canvas.drawCircle(x, y, 2.5f * density, dot);
            previous = p[0];
        }
        canvas.drawPath(path, line);
    }
}
