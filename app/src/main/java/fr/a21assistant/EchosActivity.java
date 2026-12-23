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
 * Echos et Seraya : A21 parle au PC du propriétaire par le pont local d'Echos.
 *
 * Trois choses : appairer (une fois, avec le code que le PC affiche), demander quelque chose à
 * Echos, lire Seraya et lui déposer une demande. Le pont décide de ce qui passe ; tant que sa
 * liste blanche ne contient pas Seraya, cet écran le dit au lieu d'essayer.
 * Le travail réseau est fait par EchosClient ; cet écran l'affiche.
 */
public class EchosActivity extends Activity {
    private static final String SERAYA = "/api/seraya";
    private static final long POLL_MS = 20_000;
    private static final int TEXT_MAX = 6_000;

    private enum Link { UNKNOWN, UNREACHABLE, ECHOS_SILENT, NOT_PAIRED, LINKED }

    private final Handler main = new Handler(Looper.getMainLooper());
    private EchosClient client;
    private Link link = Link.UNKNOWN;
    private String echosName = "";
    private String problem = "";
    private boolean serayaRead;
    private boolean serayaWrite;
    private boolean asking;
    private boolean depositing;
    private boolean resumed;

    private TextView state;
    private LinearLayout pairBox;
    private EditText codeField;
    private Button pairButton;
    private Button forgetButton;
    private EditText askField;
    private Button askButton;
    private TextView answer;
    private TextView serayaView;
    private EditText serayaField;
    private Button serayaButton;
    private Button serayaRefresh;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        client = EchosClient.get(this);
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
        TextView title = Ui.bold(this, "Echos et Seraya", 24, Ui.TEXT);
        title.setPadding(dp(14), 0, 0, 0);
        header.addView(title);
        page.addView(header);

        // ---- le pont
        LinearLayout bridge = Ui.card(this);
        bridge.addView(Ui.bold(this, "Pont vers le PC", 18, Ui.TEXT));
        state = Ui.text(this, "", 14, Ui.MUTED);
        state.setPadding(0, dp(6), 0, 0);
        bridge.addView(state);
        pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        codeField = field("Code affiché sur le PC");
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        pairBox.addView(codeField, Ui.matchWrap(this, 12));
        pairButton = Ui.button(this, "Appairer avec ce code", true);
        pairButton.setOnClickListener(v -> pair());
        pairBox.addView(pairButton, Ui.matchWrap(this, 8));
        bridge.addView(pairBox);
        Button check = Ui.button(this, "Vérifier la liaison", false);
        check.setOnClickListener(v -> check());
        bridge.addView(check, Ui.matchWrap(this, 8));
        forgetButton = Ui.button(this, "Oublier l'appairage", false);
        forgetButton.setOnClickListener(v -> {
            client.forget();
            link = Link.UNKNOWN;
            check();
        });
        bridge.addView(forgetButton, Ui.matchWrap(this, 8));
        TextView how = Ui.text(this, "Sur le PC : Echos allumée, téléphone branché en USB, puis « Appairer.cmd » "
                + "dans F:\\Echos. La fenêtre pose le câble et affiche un code à six chiffres ; laisse-la ouverte. "
                + "Rien ne passe par le Wi-Fi ni par Internet.", 12, Ui.MUTED);
        how.setPadding(0, dp(12), 0, 0);
        bridge.addView(how);
        page.addView(bridge, Ui.matchWrap(this, 18));

        // ---- Echos
        LinearLayout ask = Ui.card(this);
        ask.addView(Ui.bold(this, "Demander à Echos", 18, Ui.TEXT));
        askField = field("Ta demande pour Echos");
        ask.addView(askField, Ui.matchWrap(this, 10));
        askButton = Ui.button(this, "Envoyer à Echos", true);
        askButton.setOnClickListener(v -> ask());
        ask.addView(askButton, Ui.matchWrap(this, 8));
        answer = Ui.text(this, "", 14, Ui.TEXT);
        answer.setPadding(0, dp(12), 0, 0);
        answer.setTextIsSelectable(true);
        ask.addView(answer);
        TextView limits = Ui.text(this, "Echos peut répondre et proposer. Confirmer une action reste au clavier du PC : "
                + "le pont ne laisse pas le téléphone le faire.", 12, Ui.MUTED);
        limits.setPadding(0, dp(12), 0, 0);
        ask.addView(limits);
        page.addView(ask, Ui.matchWrap(this, 14));

        // ---- Seraya
        LinearLayout seraya = Ui.card(this);
        seraya.addView(Ui.bold(this, "Seraya", 18, Ui.TEXT));
        serayaView = Ui.text(this, "", 14, Ui.TEXT);
        serayaView.setPadding(0, dp(6), 0, 0);
        serayaView.setTextIsSelectable(true);
        seraya.addView(serayaView);
        serayaRefresh = Ui.button(this, "Relire Seraya", false);
        serayaRefresh.setOnClickListener(v -> readSeraya());
        seraya.addView(serayaRefresh, Ui.matchWrap(this, 12));
        serayaField = field("Ta demande pour Seraya");
        seraya.addView(serayaField, Ui.matchWrap(this, 10));
        serayaButton = Ui.button(this, "Déposer la demande", true);
        serayaButton.setOnClickListener(v -> deposit());
        seraya.addView(serayaButton, Ui.matchWrap(this, 8));
        TextView cycle = Ui.text(this, "Seraya répond à son prochain cycle, pas tout de suite : sa réponse apparaît "
                + "dans son journal, ci-dessus, relu toutes les vingt secondes.", 12, Ui.MUTED);
        cycle.setPadding(0, dp(12), 0, 0);
        seraya.addView(cycle);
        page.addView(seraya, Ui.matchWrap(this, 14));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        render();
        check();
        main.postDelayed(poll, POLL_MS);
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    /** Tant que l'écran est ouvert : la liaison est revérifiée, et Seraya relue quand elle passe. */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            if (link == Link.LINKED && serayaRead) readSeraya();
            else if (link != Link.LINKED) check();
            main.postDelayed(this, POLL_MS);
        }
    };

    // ------------------------------------------------------------------ liaison

    private void check() {
        client.get("/api/ping", (code, body) -> {
            if (code == 0) {
                set(Link.UNREACHABLE, "");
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
                    set(Link.NOT_PAIRED, "Le pont ne reconnaît plus cet appairage : il a dû être réinitialisé.");
                    return;
                }
                if (c2 != 200) {
                    set(Link.ECHOS_SILENT, diag.optString("error", "code " + c2));
                    return;
                }
                serayaRead = contains(diag.optJSONArray("lectures"), SERAYA);
                serayaWrite = contains(diag.optJSONArray("ecritures"), SERAYA);
                boolean first = link != Link.LINKED;
                set(Link.LINKED, "");
                if (serayaRead && first) readSeraya();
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
                set(c == 0 ? Link.UNREACHABLE : Link.NOT_PAIRED,
                        c == 0 ? "" : "Appairage refusé : " + body.optString("error", "code " + c)
                                + ". Le code ne sert qu'une fois et vit cinq minutes : Entrée, dans la fenêtre du PC, en donne un neuf.");
            }
        });
    }

    private void set(Link next, String why) {
        link = next;
        problem = why;
        render();
    }

    // ------------------------------------------------------------------ Echos

    private void ask() {
        String text = askField.getText().toString().trim();
        if (text.isEmpty() || asking || link != Link.LINKED) return;
        asking = true;
        answer.setText("Echos réfléchit…");
        answer.setTextColor(Ui.MUTED);
        render();
        JSONObject body = new JSONObject();
        try {
            body.put("text", text);
        } catch (Exception ignored) {
            // Une clé et une chaîne : put ne peut pas échouer.
        }
        client.post("/api/ask", body, 300, (code, reply) -> {
            asking = false;
            if (code == 200) {
                String said = reply.optString("answer", reply.optString("text", ""));
                answer.setText(said.isEmpty() ? "Echos a répondu sans texte." : clip(said));
                answer.setTextColor(Ui.TEXT);
                askField.setText("");
            } else {
                answer.setText(code == 0 ? "Le pont n'est plus joignable." : "Echos : " + reply.optString("error", "code " + code));
                answer.setTextColor(Ui.WARN);
                if (code == 0 || code == 401) check();
            }
            render();
        });
    }

    // ------------------------------------------------------------------ Seraya

    private void readSeraya() {
        if (link != Link.LINKED || !serayaRead) return;
        client.get(SERAYA, (code, body) -> {
            if (code == 200) {
                JSONArray waiting = body.optJSONArray("en_attente");
                int n = waiting == null ? 0 : waiting.length();
                String journal = body.optString("texte", "").trim();
                serayaView.setText((n == 0 ? "Aucune demande en attente." : n + " demande(s) en attente de son prochain cycle.")
                        + "\n\n" + (journal.isEmpty() ? "Son journal est vide." : clip(journal)));
                serayaView.setTextColor(Ui.TEXT);
            } else if (code == 403) {
                serayaRead = false;
                render();
            } else {
                serayaView.setText(code == 0 ? "Le pont n'est plus joignable." : "Seraya : " + body.optString("error", "code " + code));
                serayaView.setTextColor(Ui.WARN);
                if (code == 0 || code == 401) check();
            }
        });
    }

    private void deposit() {
        String text = serayaField.getText().toString().trim();
        if (text.isEmpty() || depositing || link != Link.LINKED || !serayaWrite) return;
        depositing = true;
        render();
        JSONObject body = new JSONObject();
        try {
            body.put("demande", text);
        } catch (Exception ignored) {
            // Une clé et une chaîne : put ne peut pas échouer.
        }
        client.post(SERAYA, body, 30, (code, reply) -> {
            depositing = false;
            if (code == 200) {
                serayaField.setText("");
                serayaView.setText(reply.optString("text", "Demande déposée pour Seraya.") + "\n\n" + serayaView.getText());
                main.postDelayed(this::readSeraya, 5_000);
            } else {
                serayaView.setText((code == 0 ? "Le pont n'est plus joignable." : "Dépôt refusé : " + reply.optString("error", "code " + code))
                        + "\n\n" + serayaView.getText());
                if (code == 0 || code == 401) check();
            }
            render();
        });
    }

    // ------------------------------------------------------------------ écran

    private void render() {
        boolean linked = link == Link.LINKED;
        switch (link) {
            case LINKED:
                state.setText("Relié à " + (echosName.isEmpty() ? "Echos" : echosName) + ", par le câble.");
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
                state.setText("Le pont n'est pas joignable. Il faut le téléphone branché en USB et, sur le PC, "
                        + "la fenêtre « Appairer.cmd » ouverte.");
                state.setTextColor(Ui.WARN);
                break;
            default:
                state.setText("Recherche du pont…");
                state.setTextColor(Ui.MUTED);
        }
        pairBox.setVisibility(link == Link.NOT_PAIRED ? View.VISIBLE : View.GONE);
        forgetButton.setVisibility(client.paired() ? View.VISIBLE : View.GONE);
        enable(askButton, linked && !asking);
        askButton.setText(asking ? "Echos réfléchit…" : "Envoyer à Echos");
        if (!linked && !asking && answer.getText().length() == 0) {
            answer.setText("Disponible une fois le pont relié.");
            answer.setTextColor(Ui.MUTED);
        }
        enable(serayaRefresh, linked && serayaRead);
        enable(serayaButton, linked && serayaWrite && !depositing);
        serayaButton.setText(depositing ? "Dépôt en cours…" : "Déposer la demande");
        if (!linked) {
            serayaView.setText("Disponible une fois le pont relié.");
            serayaView.setTextColor(Ui.MUTED);
        } else if (!serayaRead) {
            serayaView.setText("Le pont de ton PC ne laisse pas encore passer Seraya : sa liste blanche ne contient pas "
                    + SERAYA + ". C'est un réglage du pont, sur le PC, pas de cette appli.");
            serayaView.setTextColor(Ui.WARN);
        } else if (serayaView.getText().length() == 0) {
            serayaView.setText("Lecture de Seraya…");
            serayaView.setTextColor(Ui.MUTED);
        }
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Ui.MUTED);
        e.setTextColor(Ui.TEXT);
        e.setTextSize(16);
        e.setMaxLines(4);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2_000)});
        e.setBackground(Ui.outlined(this, Ui.SURFACE, Ui.BORDER, 16));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        return e;
    }

    private static boolean contains(JSONArray list, String wanted) {
        if (list == null) return false;
        for (int i = 0; i < list.length(); i++) {
            if (wanted.equals(list.optString(i))) return true;
        }
        return false;
    }

    private static String clip(String text) {
        return text.length() <= TEXT_MAX ? text : text.substring(0, TEXT_MAX) + "…";
    }

    private static void enable(Button button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.45f);
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
