package fr.a21assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

import fr.a21assistant.engine.EngineJournal;
import fr.a21assistant.engine.OpenAiCompatibleModel;

/** Réglages : tout est automatique par défaut ; la saisie manuelle reste disponible dans « Avancé ». */
public class SettingsActivity extends Activity {
    private A21Core core;
    private TextView modelStatus;
    private TextView progress;
    private Button searchButton;
    private TextView memoryText;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        core = A21Core.get(this);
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
        TextView title = Ui.bold(this, "Réglages", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        page.addView(modelSection(), Ui.matchWrap(this, 18));
        page.addView(safetySection(), Ui.matchWrap(this, 14));
        page.addView(relaySection(), Ui.matchWrap(this, 14));
        page.addView(otherSection(), Ui.matchWrap(this, 14));

        TextView version = Ui.text(this, "A21 Assistant 0.6.0 · moteur indépendant du modèle", 12, Ui.MUTED);
        version.setGravity(Gravity.CENTER);
        page.addView(version, Ui.matchWrap(this, 20));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshModelStatus();
    }

    // ------------------------------------------------------------------ modèle

    private View modelSection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Intelligence", 18, Ui.TEXT));
        modelStatus = Ui.text(this, "", 14, Ui.MUTED);
        modelStatus.setPadding(0, dp(6), 0, 0);
        card.addView(modelStatus);

        Switch auto = toggle("Réglage automatique",
                "Trouve le modèle IA sur ton Wi-Fi (Ollama, LM Studio…) et le règle seul", core.autoMode());
        auto.setOnCheckedChangeListener((b, on) -> core.modelPrefs.edit().putBoolean("auto", on).apply());
        card.addView(auto, Ui.matchWrap(this, 12));

        searchButton = Ui.button(this, "Rechercher le modèle maintenant", true);
        searchButton.setOnClickListener(v -> runAutoConfig());
        card.addView(searchButton, Ui.matchWrap(this, 12));

        progress = Ui.text(this, "", 13, Ui.ACCENT);
        progress.setPadding(0, dp(8), 0, 0);
        progress.setVisibility(View.GONE);
        card.addView(progress);

        Button rulesOnly = Ui.button(this, "Utiliser seulement les commandes locales", false);
        rulesOnly.setOnClickListener(v -> {
            core.modelPrefs.edit().putBoolean("enabled", false).putBoolean("auto", false).apply();
            auto.setChecked(false);
            core.reloadSettings();
            refreshModelStatus();
        });
        card.addView(rulesOnly, Ui.matchWrap(this, 8));

        Button advanced = Ui.button(this, "Avancé : saisir l'adresse à la main", false);
        advanced.setOnClickListener(v -> manualModel(auto));
        card.addView(advanced, Ui.matchWrap(this, 8));

        card.addView(note("Le PC doit être sur le même Wi-Fi, avec Ollama lancé (OLLAMA_HOST=0.0.0.0) "
                + "et le port 11434 autorisé dans le pare-feu. Changer de modèle ne change ni les actions "
                + "ni les confirmations."));
        return card;
    }

    private void refreshModelStatus() {
        if (core.modelEnabled()) {
            modelStatus.setText("Actif : " + core.brainLabel()
                    + (core.modelPrefs.getLong("auto_at", 0) > 0 ? "\nRéglé automatiquement." : ""));
            modelStatus.setTextColor(Ui.OK);
        } else {
            modelStatus.setText("Aucun modèle IA : seules les commandes explicites sont comprises.");
            modelStatus.setTextColor(Ui.WARN);
        }
    }

    private void runAutoConfig() {
        searchButton.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        progress.setText("Recherche…");
        AutoConfig.run(this, core, new AutoConfig.Listener() {
            @Override public void onProgress(String m) { progress.setText(m); }
            @Override public void onDone(boolean ok, String m) {
                searchButton.setEnabled(true);
                progress.setText(m);
                progress.setTextColor(ok ? Ui.OK : Ui.WARN);
                refreshModelStatus();
            }
        });
    }

    private void manualModel(Switch auto) {
        LinearLayout f = form();
        EditText url = field(f, "http://192.168.1.20:11434/v1", core.modelPrefs.getString("url", ""), false);
        EditText model = field(f, A21Core.DEFAULT_MODEL, core.modelPrefs.getString("model", A21Core.DEFAULT_MODEL), false);
        EditText key = field(f, "Clé (facultative, vide pour Ollama)", core.modelPrefs.getString("key", ""), true);
        CheckBox json = new CheckBox(this);
        json.setText("Forcer la sortie JSON (décocher si le serveur la refuse)");
        json.setChecked(core.modelPrefs.getBoolean("json_mode", true));
        f.addView(json);
        new AlertDialog.Builder(this)
                .setTitle("Modèle manuel")
                .setMessage("Désactive le réglage automatique. HTTP accepté seulement sur le réseau local.")
                .setView(f)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer", (d, w) -> {
                    String u = url.getText().toString().trim();
                    String m = model.getText().toString().trim();
                    if (m.isEmpty()) m = A21Core.DEFAULT_MODEL;
                    try {
                        new OpenAiCompatibleModel(u, m, "", 1000, true);
                    } catch (IllegalArgumentException e) {
                        modelStatus.setText("Non enregistré : " + e.getMessage());
                        modelStatus.setTextColor(Ui.DANGER);
                        return;
                    }
                    core.modelPrefs.edit().putBoolean("enabled", true).putBoolean("auto", false)
                            .putString("url", u).putString("model", m).putString("kind", "manuel")
                            .putString("key", key.getText().toString().trim())
                            .putBoolean("json_mode", json.isChecked()).putLong("auto_at", 0).apply();
                    auto.setChecked(false);
                    core.reloadSettings();
                    refreshModelStatus();
                }).show();
    }

    // ------------------------------------------------------------------ sécurité

    private View safetySection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Sécurité", 18, Ui.TEXT));
        Switch strict = toggle("Confirmation stricte", "Demander mon accord pour tout, sauf la simple lecture",
                core.modelPrefs.getBoolean("strict", false));
        strict.setOnCheckedChangeListener((b, on) -> {
            core.modelPrefs.edit().putBoolean("strict", on).apply();
            core.reloadSettings();
        });
        card.addView(strict, Ui.matchWrap(this, 10));
        Switch chat = toggle("Réponses libres", "Le modèle peut répondre à une question sans faire d'action",
                core.modelPrefs.getBoolean("conversation", true));
        chat.setOnCheckedChangeListener((b, on) -> {
            core.modelPrefs.edit().putBoolean("conversation", on).apply();
            core.reloadSettings();
        });
        card.addView(chat, Ui.matchWrap(this, 10));
        card.addView(note("Suppressions et appels sont toujours confirmés. Une demande non confirmée expire après 60 secondes."));
        return card;
    }

    // ------------------------------------------------------------------ relais

    private View relaySection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Relais ChatGPT", 18, Ui.TEXT));
        boolean configured = !core.relayPrefs.getString("url", "").isEmpty();
        TextView st = Ui.text(this, configured ? "Configuré : " + core.relayPrefs.getString("url", "") : "Non configuré.",
                14, configured ? Ui.OK : Ui.MUTED);
        st.setPadding(0, dp(6), 0, 0);
        card.addView(st);
        Switch autoPoll = toggle("Vérification automatique", "Regarde toutes les 30 s si une demande attend (appli ouverte)",
                core.relayPrefs.getBoolean("auto_poll", true));
        autoPoll.setOnCheckedChangeListener((b, on) -> core.relayPrefs.edit().putBoolean("auto_poll", on).apply());
        card.addView(autoPoll, Ui.matchWrap(this, 10));
        Button edit = Ui.button(this, configured ? "Modifier le relais" : "Configurer le relais", false);
        edit.setOnClickListener(v -> {
            LinearLayout f = form();
            EditText url = field(f, "https://adresse-du-relais", core.relayPrefs.getString("url", ""), false);
            EditText token = field(f, "Jeton secret de l'appareil", core.relayPrefs.getString("device_token", ""), true);
            new AlertDialog.Builder(this)
                    .setTitle("Relais A21")
                    .setMessage("Conservé dans le stockage privé de l'application. HTTPS obligatoire.")
                    .setView(f)
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Enregistrer", (d, w) -> {
                        String u = url.getText().toString().trim();
                        String t = token.getText().toString().trim();
                        if (!u.startsWith("https://") || t.isEmpty()) {
                            st.setText("Adresse HTTPS et jeton obligatoires.");
                            st.setTextColor(Ui.DANGER);
                            return;
                        }
                        core.relayPrefs.edit().putString("url", u).putString("device_token", t).apply();
                        st.setText("Configuré : " + u);
                        st.setTextColor(Ui.OK);
                    }).show();
        });
        card.addView(edit, Ui.matchWrap(this, 10));
        card.addView(note("Toute demande venant du relais est affichée et attend ton accord."));
        return card;
    }

    // ------------------------------------------------------------------ divers

    private View otherSection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Mémoire et contrôle", 18, Ui.TEXT));
        memoryText = Ui.text(this, core.memoryInfo, 14, Ui.MUTED);
        memoryText.setPadding(0, dp(6), 0, 0);
        card.addView(memoryText);
        Button mem = Ui.button(this, "Actualiser la mémoire", false);
        mem.setOnClickListener(v -> core.worker.execute(() -> {
            String info = core.refreshMemoryInfo();
            runOnUiThread(() -> memoryText.setText(info));
        }));
        card.addView(mem, Ui.matchWrap(this, 10));
        Button journal = Ui.button(this, "Journal du moteur", false);
        journal.setOnClickListener(v -> showJournal());
        card.addView(journal, Ui.matchWrap(this, 8));
        Button access = Ui.button(this, "Réglages d'accessibilité Android", false);
        access.setOnClickListener(v -> startActivity(new Intent("android.settings.ACCESSIBILITY_SETTINGS")));
        card.addView(access, Ui.matchWrap(this, 8));
        return card;
    }

    private void showJournal() {
        List<EngineJournal.Entry> entries = core.engine.journal().entries();
        StringBuilder sb = new StringBuilder();
        for (int i = entries.size() - 1; i >= 0 && i >= entries.size() - 80; i--) sb.append(entries.get(i)).append('\n');
        TextView text = Ui.text(this, sb.length() == 0 ? "Journal vide." : sb.toString(), 12, Ui.TEXT);
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        text.setPadding(dp(18), dp(10), dp(18), dp(10));
        text.setTextIsSelectable(true);
        ScrollView s = new ScrollView(this);
        s.addView(text);
        new AlertDialog.Builder(this)
                .setTitle("Journal local (récent en haut)")
                .setView(s)
                .setPositiveButton("Fermer", null)
                .setNeutralButton("Vider", (d, w) -> core.engine.journal().clear())
                .show();
    }

    // ------------------------------------------------------------------ composants

    private Switch toggle(String title, String subtitle, boolean checked) {
        Switch s = new Switch(this);
        s.setText(title + "\n" + subtitle);
        s.setTextColor(Ui.TEXT);
        s.setTextSize(14);
        s.setChecked(checked);
        s.setPadding(0, dp(4), 0, dp(4));
        return s;
    }

    private TextView note(String text) {
        TextView t = Ui.text(this, text, 12, Ui.MUTED);
        t.setPadding(0, dp(12), 0, 0);
        return t;
    }

    private LinearLayout form() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        return f;
    }

    private EditText field(LinearLayout f, String hint, String value, boolean secret) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        f.addView(e);
        return e;
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
