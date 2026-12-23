package fr.a21assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import fr.a21assistant.devices.GloryFitProCommands;

/**
 * Montre : état et commandes de la montre GloryFit Pro choisie dans « Chercher mes appareils ».
 *
 * Relier, lire l'état (batterie, logiciel, pas du jour), mettre à l'heure, faire sonner la montre,
 * lui envoyer un texte, voir ses mesures de santé (écran HealthActivity). Chaque commande part d'un bouton : A21 n'envoie rien de lui-même, sauf
 * la lecture de l'état à la liaison. Le travail est fait par WatchLink ; cet écran l'affiche.
 */
public class WatchActivity extends Activity implements WatchLink.Listener {
    private static final int PERMISSION_REQUEST = 23;
    private static final String DEFAULT_TEXT = "Bonjour, ici A21 Assistant.";

    private WatchLink link;
    private String address = "";
    private String name = "";

    private TextView state;
    private TextView details;
    private TextView journal;
    private EditText message;
    private TextView healthDetails;
    private Button linkButton;
    private Button refreshButton;
    private Button timeButton;
    private Button ringButton;
    private Button sendButton;
    private Button healthButton;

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
        TextView title = Ui.bold(this, "Montre", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        LinearLayout linkCard = Ui.card(this);
        linkCard.addView(Ui.bold(this, "Liaison", 18, Ui.TEXT));
        state = Ui.text(this, "", 14, Ui.MUTED);
        state.setPadding(0, dp(6), 0, 0);
        linkCard.addView(state);
        linkButton = Ui.button(this, "Relier la montre", true);
        linkButton.setOnClickListener(v -> toggleLink());
        linkCard.addView(linkButton, Ui.matchWrap(this, 12));
        Button choose = Ui.button(this, "Choisir une autre montre", false);
        choose.setOnClickListener(v -> startActivity(new Intent(this, DevicesActivity.class)));
        linkCard.addView(choose, Ui.matchWrap(this, 8));
        page.addView(linkCard, Ui.matchWrap(this, 18));

        LinearLayout stateCard = Ui.card(this);
        stateCard.addView(Ui.bold(this, "État", 18, Ui.TEXT));
        details = Ui.text(this, "", 14, Ui.TEXT);
        details.setPadding(0, dp(6), 0, 0);
        stateCard.addView(details);
        refreshButton = Ui.button(this, "Actualiser l'état", false);
        refreshButton.setOnClickListener(v -> link.refresh());
        stateCard.addView(refreshButton, Ui.matchWrap(this, 12));
        timeButton = Ui.button(this, "Mettre la montre à l'heure", false);
        timeButton.setOnClickListener(v -> link.syncTime());
        stateCard.addView(timeButton, Ui.matchWrap(this, 8));
        page.addView(stateCard, Ui.matchWrap(this, 14));

        LinearLayout commands = Ui.card(this);
        commands.addView(Ui.bold(this, "Commandes", 18, Ui.TEXT));
        ringButton = Ui.button(this, "Faire sonner la montre", false);
        ringButton.setOnClickListener(v -> link.ring());
        commands.addView(ringButton, Ui.matchWrap(this, 12));
        message = new EditText(this);
        message.setHint("Texte à afficher sur la montre");
        message.setHintTextColor(Ui.MUTED);
        message.setTextColor(Ui.TEXT);
        message.setTextSize(16);
        message.setSingleLine(false);
        message.setMaxLines(3);
        message.setFilters(new InputFilter[]{new InputFilter.LengthFilter(GloryFitProCommands.BODY_MAX)});
        message.setBackground(Ui.outlined(this, Ui.SURFACE, Ui.BORDER, 16));
        message.setPadding(dp(14), dp(10), dp(14), dp(10));
        message.setText(DEFAULT_TEXT);
        commands.addView(message, Ui.matchWrap(this, 12));
        sendButton = Ui.button(this, "Envoyer ce texte à la montre", true);
        sendButton.setOnClickListener(v -> link.notifyText("A21 Assistant", message.getText().toString()));
        commands.addView(sendButton, Ui.matchWrap(this, 8));
        TextView note = Ui.text(this, "Le texte arrive sur la montre comme une notification, 120 caractères au plus. "
                + "La sonnerie s'arrête seule au bout de cinq secondes.", 12, Ui.MUTED);
        note.setPadding(0, dp(12), 0, 0);
        commands.addView(note);
        page.addView(commands, Ui.matchWrap(this, 14));

        LinearLayout health = Ui.card(this);
        health.addView(Ui.bold(this, "Santé", 18, Ui.TEXT));
        healthDetails = Ui.text(this, "", 14, Ui.TEXT);
        healthDetails.setPadding(0, dp(6), 0, 0);
        health.addView(healthDetails);
        healthButton = Ui.button(this, "Voir mes mesures", true);
        healthButton.setOnClickListener(v -> startActivity(new Intent(this, HealthActivity.class)));
        health.addView(healthButton, Ui.matchWrap(this, 12));
        TextView healthNote = Ui.text(this, "Fréquence cardiaque en direct, courbe, détail minute par minute, sommeil. "
                + "A21 lit ce que la montre a enregistré ; rien n'est envoyé ailleurs.", 12, Ui.MUTED);
        healthNote.setPadding(0, dp(12), 0, 0);
        health.addView(healthNote);
        page.addView(health, Ui.matchWrap(this, 14));

        LinearLayout journalCard = Ui.card(this);
        journalCard.addView(Ui.bold(this, "Ce que dit la montre", 18, Ui.TEXT));
        journal = Ui.text(this, "", 12, Ui.MUTED);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setPadding(0, dp(6), 0, 0);
        journal.setTextIsSelectable(true);
        journalCard.addView(journal);
        page.addView(journalCard, Ui.matchWrap(this, 14));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        SharedPreferences p = getSharedPreferences(DevicesActivity.PREFS, MODE_PRIVATE);
        address = p.getString("watch_address", "");
        name = p.getString("watch_name", "");
        link.setListener(this);
        render();
    }

    @Override protected void onPause() {
        link.setListener(null);
        super.onPause();
    }

    @Override public void onWatchChanged() {
        render();
    }

    private void toggleLink() {
        if (link.linked || link.connecting || link.waiting) {
            link.disconnect();
            return;
        }
        if (address.isEmpty()) return;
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
        if (code != PERMISSION_REQUEST) return;
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            link.connect(address);
        } else {
            state.setText("Sans l'autorisation « Appareils à proximité », A21 ne peut pas relier la montre.");
            state.setTextColor(Ui.WARN);
        }
    }

    private void render() {
        boolean chosen = !address.isEmpty();
        String label = name.isEmpty() ? address : name;
        if (!chosen) {
            state.setText("Aucune montre choisie. Passe par « Choisir une autre montre », touche ta montre, "
                    + "puis « C'est ma montre ».");
            state.setTextColor(Ui.WARN);
        } else if (link.linked) {
            state.setText("Reliée : " + label + ".");
            state.setTextColor(Ui.OK);
        } else if (link.waiting) {
            state.setText("En attente de " + label + " : A21 la reliera dès qu'elle sera allumée et à portée."
                    + (link.lastProblem.isEmpty() ? "" : "\n" + link.lastProblem));
            state.setTextColor(Ui.ACCENT);
        } else if (link.connecting) {
            state.setText("Connexion à " + label + "…");
            state.setTextColor(Ui.ACCENT);
        } else if (!link.lastProblem.isEmpty()) {
            state.setText(link.lastProblem);
            state.setTextColor(Ui.WARN);
        } else {
            state.setText("Pas reliée. Montre choisie : " + label + ".");
            state.setTextColor(Ui.MUTED);
        }
        enable(linkButton, chosen);
        linkButton.setText(link.linked ? "Couper la liaison"
                : link.waiting ? "Ne plus attendre la montre"
                : link.connecting ? "Annuler" : "Relier la montre");
        enable(refreshButton, link.linked);
        enable(timeButton, link.linked);
        enable(ringButton, link.linked);
        enable(sendButton, link.linked);
        ringButton.setText(link.ringing ? "Arrêter la sonnerie" : "Faire sonner la montre");
        details.setText(link.summary());
        healthDetails.setText(link.healthSummary());
        journal.setText(link.journalText());
    }

    private static void enable(Button button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.45f);
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
