package fr.a21assistant;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import fr.a21assistant.devices.LinkStatus;

/**
 * L'onglet Appareils : la montre et les lunettes, où en est chacune, et le chemin vers leurs écrans.
 * Les écrans eux-mêmes ne changent pas (WatchActivity, HealthActivity, GlassesActivity, DevicesActivity).
 */
public class DevicesHubActivity extends Activity {
    private TextView watchState;
    private TextView glassesState;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout header = new LinearLayout(this);
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        header.addView(Tabs.bar(this, Tabs.DEVICES), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(4), dp(16), dp(28));

        LinearLayout watch = Ui.card(this);
        watch.addView(Ui.bold(this, "Montre", 18, Ui.TEXT));
        watchState = Ui.text(this, "", 13, Ui.MUTED);
        watchState.setPadding(0, dp(4), 0, 0);
        watch.addView(watchState);
        watch.addView(open("État et commandes", WatchActivity.class, true), Ui.matchWrap(this, 12));
        watch.addView(open("Mesures : cœur, pas, sommeil", HealthActivity.class, false), Ui.matchWrap(this, 8));
        page.addView(watch);

        LinearLayout glasses = Ui.card(this);
        glasses.addView(Ui.bold(this, "Lunettes", 18, Ui.TEXT));
        glassesState = Ui.text(this, "", 13, Ui.MUTED);
        glassesState.setPadding(0, dp(4), 0, 0);
        glasses.addView(glassesState);
        glasses.addView(open("État et commandes", GlassesActivity.class, true), Ui.matchWrap(this, 12));
        page.addView(glasses, Ui.matchWrap(this, 14));

        LinearLayout link = Ui.card(this);
        link.addView(Ui.bold(this, "Liaison", 18, Ui.TEXT));
        link.addView(open("Chercher mes appareils", DevicesActivity.class, false), Ui.matchWrap(this, 12));
        Switch auto = toggle("Relier automatiquement", "À l'ouverture d'A21, et à chaque fois que la liaison tombe",
                DeviceAutoLink.enabled(this));
        auto.setOnCheckedChangeListener((b, on) -> DeviceAutoLink.setEnabled(this, on));
        link.addView(auto, Ui.matchWrap(this, 10));
        Switch keep = toggle("Garder la liaison quand A21 est fermée", "Une notification permanente l'indique : Android l'exige",
                LinkService.enabled(this));
        keep.setOnCheckedChangeListener((b, on) -> LinkService.setEnabled(this, on));
        link.addView(keep, Ui.matchWrap(this, 6));
        page.addView(link, Ui.matchWrap(this, 14));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        WatchLink.get(this).setListener(this::refresh);
        GlassesLink.get(this).setListener(this::refresh);
        refresh();
        LinkService.start(this);
    }

    @Override protected void onPause() {
        WatchLink.get(this).setListener(null);
        GlassesLink.get(this).setListener(null);
        super.onPause();
    }

    private void refresh() {
        SharedPreferences p = getSharedPreferences(DevicesActivity.PREFS, MODE_PRIVATE);
        WatchLink w = WatchLink.get(this);
        boolean hasWatch = !p.getString("watch_address", "").isEmpty();
        watchState.setText(hasWatch ? LinkStatus.line("Montre", false, w.linked, w.waiting, w.connecting, w.battery)
                : "Aucune montre choisie : « Chercher mes appareils ».");
        watchState.setTextColor(hasWatch && w.linked ? Ui.OK : Ui.MUTED);
        GlassesLink g = GlassesLink.get(this);
        boolean hasGlasses = !p.getString("glasses_address", "").isEmpty();
        glassesState.setText(hasGlasses ? LinkStatus.line("Lunettes", true, g.linked, g.waiting, g.connecting, g.battery)
                : "Aucunes lunettes choisies : « Chercher mes appareils ».");
        glassesState.setTextColor(hasGlasses && g.linked ? Ui.OK : Ui.MUTED);
    }

    private Button open(String label, Class<?> screen, boolean primary) {
        Button b = Ui.button(this, label, primary);
        b.setOnClickListener(v -> startActivity(new Intent(this, screen)));
        return b;
    }

    private Switch toggle(String title, String subtitle, boolean checked) {
        Switch s = new Switch(this);
        s.setText(title + "\n" + subtitle);
        s.setTextColor(Ui.TEXT);
        s.setTextSize(14);
        s.setChecked(checked);
        s.setPadding(0, dp(4), 0, dp(4));
        return s;
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
