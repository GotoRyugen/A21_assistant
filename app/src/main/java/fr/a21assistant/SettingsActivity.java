package fr.a21assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

import fr.a21assistant.engine.EngineJournal;

/** Réglages : tout est automatique par défaut ; la saisie manuelle reste disponible dans « Avancé ». */
public class SettingsActivity extends Activity {
    private A21Core core;
    private TextView modelStatus;
    private TextView progress;
    private TextView memoryText;
    private TextView devicesText;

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
        page.addView(devicesSection(), Ui.matchWrap(this, 14));
        page.addView(safetySection(), Ui.matchWrap(this, 14));
        page.addView(relaySection(), Ui.matchWrap(this, 14));
        page.addView(otherSection(), Ui.matchWrap(this, 14));

        TextView version = Ui.text(this, "A21 Assistant 0.18.0 · Qwen 3.5 dans le téléphone, sans serveur", 12, Ui.MUTED);
        version.setGravity(Gravity.CENTER);
        page.addView(version, Ui.matchWrap(this, 20));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        core.localModel.setListener(this::onModelChange);
        if (devicesText != null) devicesText.setText(DevicesActivity.savedSummary(this));
    }

    @Override protected void onPause() {
        core.localModel.setListener(null);
        super.onPause();
    }

    // ------------------------------------------------------------------ modèle embarqué

    private static final int IMPORT_REQUEST = 7;
    private final java.util.List<Button> installButtons = new java.util.ArrayList<>();
    private TextView storageText;
    private Switch sdSwitch;
    private Button moveButton;

    /** Où sont rangés les modèles, place libre, et bouton de déplacement si besoin. */
    private void refreshStorage() {
        LocalModelManager lm = core.localModel;
        boolean sd = lm.hasSdCard();
        sdSwitch.setVisibility(sd ? View.VISIBLE : View.GONE);
        java.io.File installed = lm.installedFile();
        storageText.setText("Nouveaux modèles : " + lm.storageLabel(lm.dir())
                + (installed != null ? "\nModèle installé : " + (lm.isOnSdCard(installed) ? "carte SD" : "mémoire du téléphone")
                        + String.format(java.util.Locale.FRANCE, " (%.1f Go)", installed.length() / 1e9) : "")
                + (sd ? "" : "\nAucune carte SD détectée."));
        boolean misplaced = installed != null && sd && lm.isOnSdCard(installed) != lm.wantsSdCard();
        moveButton.setVisibility(misplaced ? View.VISIBLE : View.GONE);
        if (installed != null) {
            moveButton.setText(lm.isOnSdCard(installed) ? "Déplacer le modèle vers le téléphone"
                    : "Déplacer le modèle vers la carte SD");
        }
    }
    private Button pauseButton;
    private Button toggleButton;

    private View modelSection() {
        LocalModelManager lm = core.localModel;
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Intelligence (dans le téléphone)", 18, Ui.TEXT));
        modelStatus = Ui.text(this, "", 14, Ui.MUTED);
        modelStatus.setPadding(0, dp(6), 0, 0);
        card.addView(modelStatus);
        progress = Ui.text(this, "", 13, Ui.ACCENT);
        progress.setPadding(0, dp(6), 0, 0);
        card.addView(progress);

        LocalModelManager.Entry rec = lm.recommended();
        card.addView(Ui.text(this, String.format(java.util.Locale.FRANCE, "Mémoire du téléphone : %.1f Go.",
                lm.totalRam() / 1e9), 13, Ui.MUTED));
        storageText = Ui.text(this, "", 13, Ui.MUTED);
        storageText.setPadding(0, dp(4), 0, 0);
        card.addView(storageText);
        sdSwitch = toggle("Enregistrer les modèles sur la carte SD",
                "Automatique quand une carte SD est présente : libère la mémoire du téléphone", lm.wantsSdCard());
        sdSwitch.setOnCheckedChangeListener((b, on) -> {
            lm.setWantsSdCard(on);
            refreshStorage();
        });
        card.addView(sdSwitch, Ui.matchWrap(this, 6));
        moveButton = Ui.button(this, "", false);
        moveButton.setOnClickListener(v -> {
            java.io.File f = lm.installedFile();
            if (f != null) lm.moveInstalled(!lm.isOnSdCard(f));
        });
        card.addView(moveButton, Ui.matchWrap(this, 6));
        installButtons.clear();
        for (LocalModelManager.Entry e : LocalModelManager.CATALOGUE) {
            boolean fits = lm.fits(e);
            String label = (e == rec ? "★ " : "") + e.label + "\n" + e.size + " · licence " + e.license
                    + (e == rec ? " · conseillé" : fits ? "" : " · mémoire insuffisante");
            Button b = Ui.button(this, label, e == rec);
            b.setEnabled(fits);
            b.setOnClickListener(v -> confirmDownload(e));
            card.addView(b, Ui.matchWrap(this, 8));
            installButtons.add(b);
        }
        pauseButton = Ui.button(this, "Mettre le téléchargement en pause", false);
        pauseButton.setOnClickListener(v -> lm.cancelDownload());
        card.addView(pauseButton, Ui.matchWrap(this, 8));
        Button importFile = Ui.button(this, "Importer un fichier GGUF du téléphone (sans Internet)", false);
        importFile.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, IMPORT_REQUEST);
        });
        card.addView(importFile, Ui.matchWrap(this, 8));
        toggleButton = Ui.button(this, "", false);
        toggleButton.setOnClickListener(v -> {
            if (lm.state() == LocalModelManager.State.PRET) lm.unload();
            else lm.loadInstalled();
        });
        card.addView(toggleButton, Ui.matchWrap(this, 8));

        card.addView(note("Le modèle tourne entièrement dans le téléphone : aucun serveur, rien n'est envoyé. "
                + "Seul le téléchargement initial utilise Internet (une fois). Le modèle conseillé (★) et le nombre de cœurs "
                + "sont réglés automatiquement selon le téléphone. Changer de modèle ne change ni les actions "
                + "ni les confirmations."));
        return card;
    }

    private void confirmDownload(LocalModelManager.Entry e) {
        String metered = core.localModel.onMeteredNetwork()
                ? "\n\n⚠ Tu es sur les données mobiles : le téléchargement peut être décompté de ton forfait." : "";
        String where = "\n\nEmplacement : " + core.localModel.storageLabel(core.localModel.dir()) + ".";
        new AlertDialog.Builder(this)
                .setTitle("Installer " + e.label + " ?")
                .setMessage("Téléchargement unique de " + e.size + " (licence " + e.license + ") depuis huggingface.co. "
                        + "Ensuite, plus aucune connexion n'est nécessaire. Le modèle précédent reste sur le "
                        + "téléphone tant que tu ne le supprimes pas." + where + metered)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Installer", (d, w) -> core.localModel.download(e))
                .show();
    }

    private void onModelChange(LocalModelManager.State s, String msg, int pct) {
        LocalModelManager lm = core.localModel;
        boolean installed = lm.installedFile() != null;
        switch (s) {
            case PRET:
                modelStatus.setText("Actif : " + lm.installedLabel() + " (" + LocalModelManager.threads() + " cœurs).");
                modelStatus.setTextColor(Ui.OK);
                break;
            case NON_PRIS_EN_CHARGE:
            case ERREUR:
                modelStatus.setText(installed ? "Installé : " + lm.installedLabel() + " (inactif)." : "Aucun modèle installé.");
                modelStatus.setTextColor(Ui.WARN);
                break;
            default:
                modelStatus.setText(installed ? "Installé : " + lm.installedLabel() + "."
                        : "Aucun modèle : seules les commandes explicites sont comprises.");
                modelStatus.setTextColor(installed ? Ui.MUTED : Ui.WARN);
        }
        progress.setText(msg);
        refreshStorage();
        boolean busy = s == LocalModelManager.State.TELECHARGEMENT || s == LocalModelManager.State.CHARGEMENT;
        for (int i = 0; i < installButtons.size(); i++) {
            installButtons.get(i).setEnabled(!busy && lm.fits(LocalModelManager.CATALOGUE[i]));
        }
        pauseButton.setVisibility(s == LocalModelManager.State.TELECHARGEMENT ? View.VISIBLE : View.GONE);
        toggleButton.setVisibility(installed && !busy && s != LocalModelManager.State.NON_PRIS_EN_CHARGE ? View.VISIBLE : View.GONE);
        toggleButton.setText(s == LocalModelManager.State.PRET ? "Désactiver le modèle (commandes locales seules)" : "Réactiver le modèle installé");
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT_REQUEST || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        String name = null;
        try (android.database.Cursor c = getContentResolver().query(data.getData(),
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        core.localModel.importFrom(data.getData(), name);
    }

    // ------------------------------------------------------------------ sécurité

    private View safetySection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Sécurité", 18, Ui.TEXT));
        Switch strict = toggle("Confirmation stricte", "Demander mon accord pour tout, sauf la simple lecture",
                core.prefs.getBoolean("strict", false));
        strict.setOnCheckedChangeListener((b, on) -> {
            core.prefs.edit().putBoolean("strict", on).apply();
            core.reloadSettings();
        });
        card.addView(strict, Ui.matchWrap(this, 10));
        Switch chat = toggle("Réponses libres", "Le modèle peut répondre à une question sans faire d'action",
                core.prefs.getBoolean("conversation", true));
        chat.setOnCheckedChangeListener((b, on) -> {
            core.prefs.edit().putBoolean("conversation", on).apply();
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
        Switch enabled = toggle("Activer le relais", "Désactivé par défaut : aucune connexion tant qu'il est éteint",
                core.relayEnabled());
        enabled.setOnCheckedChangeListener((b, on) -> core.relayPrefs.edit().putBoolean("enabled", on).apply());
        card.addView(enabled, Ui.matchWrap(this, 10));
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
        card.addView(note("Le relais est un serveur externe : il reste éteint sauf si tu l'actives. Une fois activé, il est consulté toutes les 30 s quand A21 est ouvert, et toute demande attend ton accord."));
        return card;
    }

    // ------------------------------------------------------------------ appareils

    private View devicesSection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.bold(this, "Appareils (montre, lunettes)", 18, Ui.TEXT));
        devicesText = Ui.text(this, DevicesActivity.savedSummary(this), 14, Ui.MUTED);
        devicesText.setPadding(0, dp(6), 0, 0);
        card.addView(devicesText);
        Button open = Ui.button(this, "Chercher mes appareils", false);
        open.setOnClickListener(v -> startActivity(new Intent(this, DevicesActivity.class)));
        card.addView(open, Ui.matchWrap(this, 10));
        Button glasses = Ui.button(this, "Mes lunettes : état et commandes", true);
        glasses.setOnClickListener(v -> startActivity(new Intent(this, GlassesActivity.class)));
        card.addView(glasses, Ui.matchWrap(this, 8));
        Button watch = Ui.button(this, "Ma montre : état et commandes", false);
        watch.setOnClickListener(v -> startActivity(new Intent(this, WatchActivity.class)));
        card.addView(watch, Ui.matchWrap(this, 8));
        Button measures = Ui.button(this, "Mes mesures : cœur, pas, sommeil", false);
        measures.setOnClickListener(v -> startActivity(new Intent(this, HealthActivity.class)));
        card.addView(measures, Ui.matchWrap(this, 8));
        Button echos = Ui.button(this, "Echos et Seraya : le pont vers le PC", false);
        echos.setOnClickListener(v -> startActivity(new Intent(this, EchosActivity.class)));
        card.addView(echos, Ui.matchWrap(this, 8));
        Switch auto = toggle("Relier automatiquement",
                "À l'ouverture d'A21, et à chaque fois que la liaison tombe", DeviceAutoLink.enabled(this));
        auto.setOnCheckedChangeListener((b, on) -> DeviceAutoLink.setEnabled(this, on));
        card.addView(auto, Ui.matchWrap(this, 10));
        Switch keep = toggle("Garder la liaison quand A21 est fermée",
                "Une notification permanente l'indique : Android l'exige", LinkService.enabled(this));
        keep.setOnCheckedChangeListener((b, on) -> LinkService.setEnabled(this, on));
        card.addView(keep, Ui.matchWrap(this, 6));
        card.addView(note("A21 se relie lui-même à la montre et aux lunettes, sans leur appli d'origine. "
                + "Lunettes : état, photo, vidéo, audio. Montre : batterie, pas du jour, mesures de santé "
                + "(cœur, SpO₂, sommeil), mise à l'heure, sonnerie, texte affiché."));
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
