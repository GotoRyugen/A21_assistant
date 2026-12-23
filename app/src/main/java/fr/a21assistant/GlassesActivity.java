package fr.a21assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Lunettes : les options des lunettes HeyCyan depuis A21, sans leur appli d'origine.
 * Relier, lire l'état (batterie, versions, médias en attente), mettre à l'heure,
 * prendre une photo, démarrer et arrêter une vidéo ou un enregistrement audio.
 *
 * Chaque commande part d'un bouton touché par l'utilisateur. Les photos, vidéos et sons
 * restent dans les lunettes : A21 ne les récupère pas encore.
 */
public class GlassesActivity extends Activity implements GlassesLink.Listener {
    private static final int PERMISSION_REQUEST = 22;

    private GlassesLink link;
    private String address = "";
    private String name = "";

    private TextView state;
    private TextView details;
    private TextView journal;
    private Button linkButton;
    private Button refreshButton;
    private Button timeButton;
    private Button photoButton;
    private Button videoButton;
    private Button audioButton;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        link = GlassesLink.get(this);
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
        TextView title = Ui.bold(this, "Lunettes", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        LinearLayout linkCard = Ui.card(this);
        linkCard.addView(Ui.bold(this, "Liaison", 18, Ui.TEXT));
        state = Ui.text(this, "", 14, Ui.MUTED);
        state.setPadding(0, dp(6), 0, 0);
        linkCard.addView(state);
        linkButton = Ui.button(this, "Relier les lunettes", true);
        linkButton.setOnClickListener(v -> toggleLink());
        linkCard.addView(linkButton, Ui.matchWrap(this, 12));
        Button choose = Ui.button(this, "Choisir d'autres lunettes", false);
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
        timeButton = Ui.button(this, "Mettre les lunettes à l'heure", false);
        timeButton.setOnClickListener(v -> link.syncTime());
        stateCard.addView(timeButton, Ui.matchWrap(this, 8));
        page.addView(stateCard, Ui.matchWrap(this, 14));

        LinearLayout commands = Ui.card(this);
        commands.addView(Ui.bold(this, "Commandes", 18, Ui.TEXT));
        photoButton = Ui.button(this, "Prendre une photo", true);
        photoButton.setOnClickListener(v -> link.takePhoto());
        commands.addView(photoButton, Ui.matchWrap(this, 12));
        videoButton = Ui.button(this, "Démarrer une vidéo", false);
        videoButton.setOnClickListener(v -> link.video(!link.videoOn));
        commands.addView(videoButton, Ui.matchWrap(this, 8));
        audioButton = Ui.button(this, "Démarrer un enregistrement audio", false);
        audioButton.setOnClickListener(v -> link.audio(!link.audioOn));
        commands.addView(audioButton, Ui.matchWrap(this, 8));
        TextView note = Ui.text(this, "Les photos, vidéos et sons restent dans les lunettes : A21 ne les récupère pas encore. "
                + "Le voyant des lunettes s'allume quand elles filment ou enregistrent.", 12, Ui.MUTED);
        note.setPadding(0, dp(12), 0, 0);
        commands.addView(note);
        page.addView(commands, Ui.matchWrap(this, 14));

        LinearLayout journalCard = Ui.card(this);
        journalCard.addView(Ui.bold(this, "Ce que disent les lunettes", 18, Ui.TEXT));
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
        address = p.getString("glasses_address", "");
        name = p.getString("glasses_name", "");
        link.setListener(this);
        render();
    }

    @Override protected void onPause() {
        link.setListener(null);
        super.onPause();
    }

    @Override public void onGlassesChanged() {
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
            state.setText("Sans l'autorisation « Appareils à proximité », A21 ne peut pas relier les lunettes.");
            state.setTextColor(Ui.WARN);
        }
    }

    private void render() {
        boolean chosen = !address.isEmpty();
        String label = name.isEmpty() ? address : name;
        if (!chosen) {
            state.setText("Aucunes lunettes choisies. Passe par « Choisir d'autres lunettes », touche tes lunettes, "
                    + "puis « Ce sont mes lunettes ».");
            state.setTextColor(Ui.WARN);
        } else if (link.linked) {
            state.setText("Reliées : " + label + ".");
            state.setTextColor(Ui.OK);
        } else if (link.connecting) {
            state.setText("Connexion à " + label + "…");
            state.setTextColor(Ui.ACCENT);
        } else if (link.waiting) {
            state.setText("En attente de " + label + " : A21 réessaie de lui-même. Lunettes éteintes, trop loin, "
                    + "ou tenues par une autre appli.");
            state.setTextColor(Ui.ACCENT);
        } else {
            state.setText("Pas reliées. Lunettes choisies : " + label + ".");
            state.setTextColor(Ui.MUTED);
        }
        enable(linkButton, chosen);
        linkButton.setText(link.linked ? "Couper la liaison"
                : link.waiting && !link.connecting ? "Ne plus attendre les lunettes"
                : link.connecting ? "Annuler" : "Relier les lunettes");
        enable(refreshButton, link.linked);
        enable(timeButton, link.linked);
        enable(photoButton, link.linked);
        enable(videoButton, link.linked);
        enable(audioButton, link.linked);
        videoButton.setText(link.videoOn ? "Arrêter la vidéo" : "Démarrer une vidéo");
        audioButton.setText(link.audioOn ? "Arrêter l'enregistrement audio" : "Démarrer un enregistrement audio");
        details.setText(link.summary());
        journal.setText(link.journalText());
    }

    private static void enable(Button button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.45f);
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
