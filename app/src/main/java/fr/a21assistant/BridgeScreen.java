package fr.a21assistant;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Ce que les onglets Echos et Seraya ont en commun : l'en-tête et ses onglets, la carte « Liaison avec le PC »
 * (où en est le pont, l'appairage par le code que le PC affiche, l'adresse par internet) et la surveillance de
 * la liaison tant que l'écran est ouvert. Chaque onglet pose ensuite son contenu, et sa saisie en bas.
 */
abstract class BridgeScreen extends Activity {
    protected static final String SERAYA = "/api/seraya";
    private static final long POLL_MS = 25_000;

    protected enum Link { UNKNOWN, UNREACHABLE, ECHOS_SILENT, NOT_PAIRED, LINKED }

    protected final Handler main = new Handler(Looper.getMainLooper());
    protected EchosClient client;
    protected Link link = Link.UNKNOWN;
    protected boolean serayaRead;
    protected boolean serayaWrite;
    private String echosName = "";
    private String problem = "";
    private boolean resumed;
    private boolean detailsOpen;

    private TextView state;
    private LinearLayout details;
    private LinearLayout pairBox;
    private EditText codeField;
    private Button pairButton;
    private Button detailsButton;
    private Button forgetButton;
    private EditText addressField;
    private TextView addressNote;

    /** L'onglet de cet écran : {@link Tabs#ECHOS} ou {@link Tabs#SERAYA}. */
    abstract int tab();

    /** Pose le contenu de l'onglet dans la page défilante, sous la carte de liaison. */
    abstract void buildBody(LinearLayout page);

    /** La saisie fixée en bas de l'écran, ou null. */
    abstract View buildBottom();

    /** La liaison vient de changer (ou d'être revérifiée) : activer, griser, charger. */
    abstract void onLink();

    /** Toutes les vingt-cinq secondes, tant que l'écran est ouvert et le pont relié. */
    abstract void onPoll();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        client = EchosClient.get(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        header.addView(Tabs.bar(this, tab()));
        root.addView(header);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(4), dp(16), dp(20));
        page.addView(linkCard());
        buildBody(page);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View bottom = buildBottom();
        if (bottom != null) root.addView(bottom);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        renderLink();
        check();
        main.postDelayed(poll, POLL_MS);
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            if (link == Link.LINKED) onPoll();
            else check();
            main.postDelayed(this, POLL_MS);
        }
    };

    // ------------------------------------------------------------------ la carte de liaison

    private LinearLayout linkCard() {
        LinearLayout card = Ui.card(this);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        state = Ui.text(this, "", 13, Ui.MUTED);
        top.addView(state, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        detailsButton = Ui.button(this, "Régler", false);
        detailsButton.setTextSize(13);
        detailsButton.setMinHeight(dp(36));
        detailsButton.setMinimumHeight(dp(36));
        detailsButton.setPadding(dp(12), dp(4), dp(12), dp(4));
        detailsButton.setOnClickListener(v -> {
            detailsOpen = !detailsOpen;
            renderLink();
        });
        top.addView(detailsButton);
        card.addView(top);

        details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);

        pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        codeField = Ui.field(this, "Code affiché sur le PC", 1);
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        pairBox.addView(codeField, Ui.matchWrap(this, 12));
        pairButton = Ui.button(this, "Appairer avec ce code", true);
        pairButton.setOnClickListener(v -> pair());
        pairBox.addView(pairButton, Ui.matchWrap(this, 8));
        details.addView(pairBox);

        TextView addressTitle = Ui.bold(this, "Par internet", 14, Ui.TEXT);
        addressTitle.setPadding(0, dp(14), 0, 0);
        details.addView(addressTitle);
        addressField = Ui.field(this, "mon-pc.mon-reseau.ts.net", 1);
        addressField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(260)});
        addressField.setText(client.internetAddress());
        details.addView(addressField, Ui.matchWrap(this, 8));
        Button saveAddress = Ui.button(this, "Enregistrer l'adresse", false);
        saveAddress.setOnClickListener(v -> saveAddress());
        details.addView(saveAddress, Ui.matchWrap(this, 8));
        addressNote = Ui.text(this, "", 12, Ui.MUTED);
        addressNote.setPadding(0, dp(8), 0, 0);
        details.addView(addressNote);

        Button check = Ui.button(this, "Vérifier la liaison", false);
        check.setOnClickListener(v -> check());
        details.addView(check, Ui.matchWrap(this, 12));
        forgetButton = Ui.button(this, "Oublier l'appairage", false);
        forgetButton.setOnClickListener(v -> {
            client.forget();
            link = Link.UNKNOWN;
            check();
        });
        details.addView(forgetButton, Ui.matchWrap(this, 8));
        TextView how = Ui.text(this, "Par le câble : téléphone branché en USB, « Appairer.cmd » ouvert sur le PC. "
                + "Par internet : Tailscale allumé sur le PC et sur ce téléphone ; l'adresse est celle que "
                + "« tailscale serve status » affiche sur le PC. Le code d'appairage s'affiche sur le PC "
                + "(fenêtre Echos, ou Appairer.cmd) : il ne sert qu'une fois.", 12, Ui.DIM);
        how.setPadding(0, dp(12), 0, 0);
        details.addView(how);
        card.addView(details);
        return card;
    }

    private void saveAddress() {
        String typed = addressField.getText().toString();
        if (!client.setInternetAddress(typed)) {
            addressNote.setText("Adresse refusée : il faut un nom en https, sans chemin (exemple : mon-pc.mon-reseau.ts.net).");
            addressNote.setTextColor(Ui.WARN);
            return;
        }
        addressField.setText(client.internetAddress());
        addressNote.setText(client.internetAddress().isEmpty() ? "Adresse effacée : A21 ne passera que par le câble."
                : "Adresse enregistrée. A21 essaie le câble d'abord, puis cette adresse.");
        addressNote.setTextColor(Ui.OK);
        check();
    }

    // ------------------------------------------------------------------ la liaison

    protected void check() {
        client.get("/api/ping", (code, body) -> {
            if (code == 0) {
                set(Link.UNREACHABLE, body.optString("error", ""));
                return;
            }
            if (code != 200) {
                set(Link.ECHOS_SILENT, body.optString("error", "code " + code));
                return;
            }
            echosName = (body.optString("name", "Echos") + " " + body.optString("version", "")).trim();
            if (!client.paired()) {
                set(Link.NOT_PAIRED, "");
                return;
            }
            client.get("/diag", (c2, diag) -> {
                if (c2 == 401) {
                    set(Link.NOT_PAIRED, "Le pont ne reconnaît plus cet appairage : sa clé a changé. Appaire de nouveau.");
                    return;
                }
                if (c2 != 200) {
                    set(c2 == 0 ? Link.UNREACHABLE : Link.ECHOS_SILENT, diag.optString("error", "code " + c2));
                    return;
                }
                serayaRead = contains(diag.optJSONArray("lectures"), SERAYA);
                serayaWrite = contains(diag.optJSONArray("ecritures"), SERAYA);
                set(Link.LINKED, "");
            });
        });
    }

    private void pair() {
        String code = codeField.getText().toString();
        if (code.trim().isEmpty()) return;
        pairButton.setEnabled(false);
        client.pair(code, (c, body) -> {
            pairButton.setEnabled(true);
            codeField.setText("");
            if (c == 200) {
                check();
            } else {
                set(c == 0 ? Link.UNREACHABLE : Link.NOT_PAIRED, c == 0 ? body.optString("error", "")
                        : "Appairage refusé : " + body.optString("error", "code " + c)
                        + ". Le code ne sert qu'une fois et vit cinq minutes : demande-en un neuf sur le PC.");
            }
        });
    }

    /** À appeler quand une requête de l'onglet échoue : 0 (injoignable) ou 401 (clé changée) relancent la vérification. */
    protected void failed(int code) {
        if (code == 0 || code == 401) check();
    }

    private void set(Link next, String why) {
        link = next;
        problem = why == null ? "" : why;
        renderLink();
        onLink();
    }

    private void renderLink() {
        boolean linked = link == Link.LINKED;
        switch (link) {
            case LINKED:
                state.setText("Relié à " + (echosName.isEmpty() ? "Echos" : echosName) + ", par " + client.via() + ".");
                state.setTextColor(Ui.OK);
                break;
            case NOT_PAIRED:
                state.setText(problem.isEmpty() ? "Le pont répond. Il reste à appairer A21, une fois : tape le code affiché sur le PC."
                        : problem);
                state.setTextColor(Ui.ACCENT);
                break;
            case ECHOS_SILENT:
                state.setText("Le pont est ouvert, mais Echos ne répond pas (" + problem + "). Démarre Echos sur le PC.");
                state.setTextColor(Ui.WARN);
                break;
            case UNREACHABLE:
                state.setText("Le PC n'est pas joignable" + (problem.isEmpty() ? "" : " : " + problem)
                        + ". Par le câble : USB branché et pont ouvert. Par internet : Tailscale allumé des deux côtés, et l'adresse réglée ici.");
                state.setTextColor(Ui.WARN);
                break;
            default:
                state.setText("Recherche du PC…");
                state.setTextColor(Ui.MUTED);
        }
        // Relié : la carte se replie sur une ligne. Sinon elle reste ouverte, c'est là que tout se règle.
        boolean open = !linked || detailsOpen;
        details.setVisibility(open ? View.VISIBLE : View.GONE);
        detailsButton.setVisibility(linked ? View.VISIBLE : View.GONE);
        detailsButton.setText(detailsOpen ? "Replier" : "Régler");
        pairBox.setVisibility(link == Link.NOT_PAIRED ? View.VISIBLE : View.GONE);
        forgetButton.setVisibility(client.paired() ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ outils

    protected static boolean contains(JSONArray list, String wanted) {
        if (list == null) return false;
        for (int i = 0; i < list.length(); i++) {
            if (wanted.equals(list.optString(i))) return true;
        }
        return false;
    }

    protected static JSONObject body(String key, Object value) {
        JSONObject o = new JSONObject();
        try {
            o.put(key, value);
        } catch (Exception ignored) {
            // Une clé et une valeur simple : put ne peut pas échouer.
        }
        return o;
    }

    protected static void enable(View view, boolean on) {
        view.setEnabled(on);
        view.setAlpha(on ? 1f : 0.45f);
    }

    protected int dp(float v) { return Ui.dp(this, v); }
}
