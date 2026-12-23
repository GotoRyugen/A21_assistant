package fr.a21assistant;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import fr.a21assistant.devices.GloryFitProHealth;
import fr.a21assistant.devices.HealthLog;

/**
 * Mesures de la montre : ce qu'A21 a lu et ce que la montre pousse d'elle-même.
 *
 * En direct, chiffres d'ensemble, courbe de la fréquence cardiaque, sommeil, puis le détail
 * minute par minute. Les mesures restent dans la mémoire vive de l'appli : rien n'est écrit sur
 * disque ni envoyé ailleurs. Le travail est fait par WatchLink ; cet écran l'affiche.
 */
public class HealthActivity extends Activity implements WatchLink.Listener {
    /** Lignes de détail affichées au plus : une journée entière ferait 1 440 lignes. */
    private static final int ROWS_MAX = 240;
    private static final int PERMISSION_REQUEST = 24;

    private WatchLink link;
    private String address = "";
    private TextView live;
    private TextView liveNote;
    private TextView totals;
    private TextView sleepView;
    private TextView rows;
    private TextView rowsNote;
    private HeartChartView chart;
    private Button readButton;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        link = WatchLink.get(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(18), dp(16), dp(32));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = Ui.round(this, "←", Ui.SURFACE2, Ui.TEXT, 44);
        back.setContentDescription("Retour");
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Ui.bold(this, "Mesures", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        LinearLayout liveCard = Ui.card(this);
        liveCard.addView(Ui.bold(this, "En direct", 18, Ui.TEXT));
        live = Ui.bold(this, "", 34, Ui.ACCENT);
        live.setPadding(0, dp(4), 0, 0);
        liveCard.addView(live);
        liveNote = Ui.text(this, "", 13, Ui.MUTED);
        liveCard.addView(liveNote);
        page.addView(liveCard, Ui.matchWrap(this, 18));

        LinearLayout totalsCard = Ui.card(this);
        totalsCard.addView(Ui.bold(this, "Ce que la montre a enregistré", 18, Ui.TEXT));
        totals = Ui.text(this, "", 14, Ui.TEXT);
        totals.setPadding(0, dp(6), 0, 0);
        totalsCard.addView(totals);
        readButton = Ui.button(this, "Lire les mesures de la montre", true);
        readButton.setOnClickListener(v -> readOrLink());
        totalsCard.addView(readButton, Ui.matchWrap(this, 12));
        page.addView(totalsCard, Ui.matchWrap(this, 14));

        LinearLayout chartCard = Ui.card(this);
        chartCard.addView(Ui.bold(this, "Fréquence cardiaque", 18, Ui.TEXT));
        chart = new HeartChartView(this);
        chartCard.addView(chart, Ui.matchWrap(this, 8));
        page.addView(chartCard, Ui.matchWrap(this, 14));

        LinearLayout sleepCard = Ui.card(this);
        sleepCard.addView(Ui.bold(this, "Sommeil", 18, Ui.TEXT));
        sleepView = Ui.text(this, "", 14, Ui.TEXT);
        sleepView.setPadding(0, dp(6), 0, 0);
        sleepCard.addView(sleepView);
        page.addView(sleepCard, Ui.matchWrap(this, 14));

        LinearLayout rowsCard = Ui.card(this);
        rowsCard.addView(Ui.bold(this, "Minute par minute", 18, Ui.TEXT));
        rowsNote = Ui.text(this, "", 12, Ui.MUTED);
        rowsNote.setPadding(0, dp(4), 0, 0);
        rowsCard.addView(rowsNote);
        rows = Ui.text(this, "", 13, Ui.TEXT);
        rows.setTypeface(Typeface.MONOSPACE);
        rows.setPadding(0, dp(8), 0, 0);
        rows.setTextIsSelectable(true);
        rowsCard.addView(rows);
        page.addView(rowsCard, Ui.matchWrap(this, 14));

        TextView privacy = Ui.text(this, "Ces mesures restent dans la mémoire vive d'A21 : elles ne sont ni écrites "
                + "sur le téléphone ni envoyées ailleurs, et s'effacent quand l'appli s'arrête. Ce ne sont pas des "
                + "mesures médicales.", 12, Ui.MUTED);
        privacy.setPadding(dp(4), dp(14), dp(4), 0);
        page.addView(privacy);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        address = getSharedPreferences(DevicesActivity.PREFS, MODE_PRIVATE).getString("watch_address", "");
        link.setListener(this);
        render();
        readIfFirstTime();
    }

    /** Première visite avec la montre reliée : on lit sans attendre un appui. */
    private void readIfFirstTime() {
        if (link.linked && link.healthReadAt == 0 && !link.healthReading) link.syncHealth();
    }

    /** Le bouton de la carte : relie la montre si elle ne l'est pas, sinon relit ses mesures. */
    private void readOrLink() {
        if (link.linked) {
            link.syncHealth();
            return;
        }
        if (link.connecting || link.waiting || address.isEmpty()) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN},
                    PERMISSION_REQUEST);
            return;
        }
        link.connect(address);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == PERMISSION_REQUEST
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            link.connect(address);
        }
    }

    @Override protected void onPause() {
        link.setListener(null);
        super.onPause();
    }

    @Override public void onWatchChanged() {
        render();
        readIfFirstTime();
    }

    private void render() {
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.FRANCE);
        SimpleDateFormat day = new SimpleDateFormat("EEEE d MMMM 'à' HH:mm", Locale.FRANCE);
        long skew = link.skewOrZero();

        if (link.liveHeart > 0) {
            live.setText(link.liveHeart + " bpm");
            liveNote.setText("Fréquence cardiaque poussée par la montre à " + clock.format(new Date(link.liveHeartAt)) + ".");
        } else {
            live.setText("—");
            liveNote.setText(link.linked
                    ? "La montre n'a pas encore poussé de fréquence cardiaque. Elle le fait d'elle-même, portée au poignet."
                    : link.waiting ? "En attente de la montre : A21 la reliera dès qu'elle sera allumée et à portée."
                    : link.connecting ? "Connexion à la montre…"
                    : address.isEmpty() ? "Aucune montre choisie. Passe par Réglages › Appareils › « Chercher mes appareils »."
                    : !link.lastProblem.isEmpty() ? link.lastProblem
                    : "La montre n'est pas reliée.");
        }

        HealthLog.Stats stats = link.health.stats();
        StringBuilder sb = new StringBuilder();
        if (stats.count == 0) {
            sb.append(link.healthReading ? "Lecture en cours…"
                    : link.healthReadAt == 0 ? "Rien n'a encore été lu." : "La montre n'a rien enregistré sur la période.");
        } else {
            sb.append("Du ").append(day.format(new Date((stats.first + skew) * 1000)))
                    .append("\nau ").append(day.format(new Date((stats.last + skew) * 1000)))
                    .append(" : ").append(stats.count).append(" minute(s) avec mesure.");
            if (stats.heartMeasures > 0) {
                sb.append("\n\nCœur : de ").append(stats.heartMin).append(" à ").append(stats.heartMax)
                        .append(" bpm, moyenne ").append(stats.heartAverage)
                        .append(" (").append(stats.heartMeasures).append(" mesures)");
            }
            if (stats.spo2Last > 0) {
                sb.append("\nOxygène du sang : ").append(stats.spo2Last).append(" %, minimum ").append(stats.spo2Min).append(" %");
            }
            if (stats.systolicLast > 0) {
                sb.append("\nTension : ").append(stats.systolicLast).append('/').append(stats.diastolicLast);
            }
            if (stats.hrvLast > 0) sb.append("\nVariabilité cardiaque : ").append(stats.hrvLast);
            sb.append("\nPas : ").append(stats.steps);
            if (stats.distanceMeters > 0) sb.append(" · ").append(stats.distanceMeters).append(" m");
            if (stats.calories > 0) sb.append(" · ").append(stats.calories).append(" kcal");
            if (stats.spo2Last < 0) sb.append("\n\nLa montre n'a enregistré ni oxygène du sang ni tension sur cette période.");
            if (link.healthReading) sb.append("\n\nLecture en cours…");
        }
        if (link.clockSkew != Long.MIN_VALUE && link.clockSkew != 0) {
            sb.append("\n\nL'horloge interne de la montre est décalée de ").append(hours(link.clockSkew))
                    .append(" : A21 recale les heures affichées ici.");
        } else if (link.clockSkew == Long.MIN_VALUE && stats.count > 0) {
            sb.append("\n\nL'écart d'horloge de la montre n'est pas encore connu : les heures sont celles de la montre.");
        }
        totals.setText(sb.toString());
        boolean ready = link.linked ? !link.healthReading : !link.connecting && !link.waiting && !address.isEmpty();
        readButton.setEnabled(ready);
        readButton.setAlpha(ready ? 1f : 0.45f);
        readButton.setText(!link.linked
                ? (link.waiting ? "En attente de la montre…" : link.connecting ? "Connexion à la montre…"
                        : "Relier la montre et lire ses mesures")
                : link.healthReading ? "Lecture en cours…"
                : link.healthReadAt == 0 ? "Lire les mesures de la montre" : "Relire les mesures de la montre");

        List<long[]> points = new ArrayList<>();
        for (GloryFitProHealth.Minute m : link.health.all()) {
            int heart = GloryFitProHealth.heartRateOf(m);
            if (heart >= 30 && heart <= 220) points.add(new long[]{m.epoch + skew, heart});
        }
        chart.setPoints(points);

        sleepView.setText(sleepText(skew));

        List<String> lines = link.health.rows(skew, TimeZone.getDefault(), ROWS_MAX);
        if (lines.isEmpty()) {
            rowsNote.setText("Aucune mesure à détailler.");
            rows.setText("");
        } else {
            rowsNote.setText(stats.count > lines.size()
                    ? "Les " + lines.size() + " minutes les plus récentes, sur " + stats.count + "."
                    : "La plus récente d'abord.");
            StringBuilder all = new StringBuilder();
            for (String line : lines) all.append(line).append('\n');
            rows.setText(all.toString().trim());
        }
    }

    private String sleepText(long skew) {
        if (link.sleep == null) return "Pas encore lu.";
        if (link.sleep.isEmpty()) return "La montre n'a enregistré aucun sommeil sur les sept derniers jours.";
        SimpleDateFormat when = new SimpleDateFormat("EEE d/MM HH:mm", Locale.FRANCE);
        StringBuilder sb = new StringBuilder(link.sleepSummary());
        for (GloryFitProHealth.Sleep s : link.sleep) {
            sb.append('\n').append(when.format(new Date((s.epoch + skew) * 1000))).append(" · ")
                    .append(s.stageLabel()).append(" · ").append(s.minutes).append(" min");
        }
        return sb.toString();
    }

    private static String hours(long seconds) {
        long minutes = Math.abs(seconds) / 60;
        String text = (minutes / 60) + " h" + (minutes % 60 == 0 ? "" : " " + (minutes % 60));
        return (seconds < 0 ? "+" : "−") + text;
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
