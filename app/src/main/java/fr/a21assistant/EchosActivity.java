package fr.a21assistant;

import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * L'onglet Echos : le fil de la conversation du téléphone avec l'Echos du PC, et une saisie.
 *
 * C'est le même Echos que dans la fenêtre du PC, par le pont (session « tinyechos »). Les tours que Seraya signe
 * dans ce fil s'affichent sous son nom, en rose, comme sur le PC. Echos peut répondre et proposer ; confirmer une
 * action reste au clavier du PC : le pont ne laisse pas le téléphone le faire.
 */
public class EchosActivity extends BridgeScreen {
    private static final String CONVERSATION = "/api/conversation?session=tinyechos";
    private static final int TURNS_MAX = 30;
    private static final int TEXT_MAX = 6_000;

    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.FRANCE);
    private LinearLayout page;
    private LinearLayout thread;
    private TextView hint;
    private EditText input;
    private Button send;
    private boolean asking;
    private String shown = "";

    @Override int tab() { return Tabs.ECHOS; }

    @Override void buildBody(LinearLayout page) {
        this.page = page;
        hint = Ui.text(this, "", 13, Ui.MUTED);
        hint.setPadding(dp(4), dp(14), dp(4), 0);
        page.addView(hint);
        thread = new LinearLayout(this);
        thread.setOrientation(LinearLayout.VERTICAL);
        page.addView(thread, Ui.matchWrap(this, 6));
    }

    @Override View buildBottom() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(12));
        input = Ui.field(this, "Écris à Echos…", 4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2_000)});
        bar.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        send = Ui.round(this, "➤", Ui.ACCENT, Ui.ON_ACCENT, 46);
        send.setContentDescription("Envoyer à Echos");
        send.setOnClickListener(v -> ask());
        ((LinearLayout.LayoutParams) send.getLayoutParams()).leftMargin = dp(8);
        bar.addView(send);
        return bar;
    }

    @Override void onLink() {
        render();
        if (link == Link.LINKED) load();
    }

    @Override void onPoll() {
        if (!asking) load();
    }

    private void load() {
        client.get(CONVERSATION, (code, body) -> {
            if (code != 200) {
                failed(code);
                return;
            }
            if (!asking) show(body.optJSONArray("turns"));
        });
    }

    private void ask() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || asking || link != Link.LINKED) return;
        asking = true;
        input.setText("");
        hint.setVisibility(View.GONE);
        addTurn("VOUS", Ui.MUTED, clock.format(new Date()), text, true);
        TextView waiting = Ui.text(this, "Echos réfléchit…", 13, Ui.MUTED);
        waiting.setPadding(dp(4), dp(10), dp(4), 0);
        thread.addView(waiting);
        toBottom();
        render();
        client.post("/api/ask", body("text", text), 300, (code, reply) -> {
            asking = false;
            thread.removeView(waiting);
            if (code == 200) {
                shown = "";
                String said = reply.optString("answer", reply.optString("text", ""));
                addTurn("ECHOS", Ui.ACCENT, clock.format(new Date()), said.isEmpty() ? "(réponse sans texte)" : said, false);
                toBottom();
                load();              // le fil du service fait foi : il remplace ce qui vient d'être affiché
            } else {
                addTurn("PONT", Ui.WARN, clock.format(new Date()), code == 0 ? "Le PC n'est plus joignable."
                        : reply.optString("error", "code " + code), false);
                failed(code);
            }
            render();
        });
    }

    /** Remplace le fil par les derniers tours rendus par le service — seulement s'ils ont changé. */
    private void show(JSONArray turns) {
        int n = turns == null ? 0 : turns.length();
        JSONObject last = n == 0 ? null : turns.optJSONObject(n - 1);
        String print = n + ":" + (last == null ? "" : last.optDouble("ts", 0) + ":" + last.optString("content", "").length());
        if (print.equals(shown)) return;
        boolean grew = !shown.isEmpty();
        shown = print;
        thread.removeAllViews();
        for (int i = Math.max(0, n - TURNS_MAX); i < n; i++) {
            JSONObject t = turns.optJSONObject(i);
            if (t == null) continue;
            String content = t.optString("content", "").trim();
            if (content.isEmpty()) continue;
            String when = t.optDouble("ts", 0) > 0 ? clock.format(new Date((long) (t.optDouble("ts", 0) * 1000))) : "";
            boolean mine = "user".equals(t.optString("role"));
            boolean seraya = "seraya".equals(t.optString("route")) || content.startsWith("Seraya · ");
            if (seraya && content.startsWith("Seraya · ")) content = content.substring(9);
            addTurn(mine ? "VOUS" : seraya ? "SERAYA" : "ECHOS", mine ? Ui.MUTED : seraya ? Ui.ROSE : Ui.ACCENT, when, content, mine);
        }
        render();
        if (grew || n > 0) toBottom();
    }

    private void addTurn(String who, int tint, String when, String content, boolean mine) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(10));
        if (mine) box.setBackground(Ui.rounded(this, Ui.SURFACE2, 12));
        TextView head = Ui.bold(this, when.isEmpty() ? who : who + "   " + when, 11, tint);
        box.addView(head);
        TextView text = Ui.text(this, content.length() <= TEXT_MAX ? content : content.substring(0, TEXT_MAX) + "…", 15, Ui.TEXT);
        text.setPadding(0, dp(3), 0, 0);
        text.setTextIsSelectable(true);
        box.addView(text);
        thread.addView(box, Ui.matchWrap(this, 6));
    }

    private void toBottom() {
        if (page.getParent() instanceof ScrollView) {
            final ScrollView scroll = (ScrollView) page.getParent();
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void render() {
        boolean linked = link == Link.LINKED;
        enable(send, linked && !asking);
        enable(input, linked);
        if (!linked) {
            hint.setText("Le fil avec Echos s'affiche ici une fois le PC relié.");
            hint.setVisibility(View.VISIBLE);
        } else if (thread.getChildCount() == 0) {
            hint.setText("C'est le même Echos que sur le PC. Il peut répondre et proposer ; confirmer une action reste au clavier du PC.");
            hint.setVisibility(View.VISIBLE);
        } else {
            hint.setVisibility(View.GONE);
        }
    }
}
