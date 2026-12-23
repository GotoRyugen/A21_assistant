package fr.a21assistant;

import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * L'onglet Seraya : le même panneau que l'onglet Seraya de la fenêtre Echos du PC, par le pont.
 *
 * Cinq volets — Dialogue (la boîte de dialogue : tout ce qu'on lui dit et tout ce qu'elle dit, par la voix, le
 * fil ou ses réponses), Réponses (en entier), Journal, Objectifs, Procédures — et en bas la ligne où lui écrire. Le propriétaire a choisi « tout piloter » : d'ici on peut aussi réécrire ses objectifs
 * et ses procédures, forcer un cycle et régler quand Windows sonne pour elle. Tout passe par /api/seraya ;
 * ce que le pont ne laisse pas passer reste grisé, avec la raison.
 */
public class SerayaActivity extends BridgeScreen {
    private static final String[] PANES = {"Dialogue", "Réponses", "Journal", "Objectifs", "Procédures"};
    private static final String[] NOTIFY = {"important", "tout", "rien"};
    private static final int TEXT_MAX = 8_000;

    private final SimpleDateFormat stamp = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
    private LinearLayout page;
    private LinearLayout talk;
    private String talkShown = "";
    private JSONObject board;
    private int pane;
    private boolean busy;
    private boolean objectivesDirty;
    private boolean procedureDirty;
    private boolean filling;
    private String chosen = "";

    private TextView stateLine;
    private TextView note;
    private Button cycleButton;
    private LinearLayout paneTabs;
    private LinearLayout notifyTabs;
    private final View[] panes = new View[5];
    private LinearLayout answers;
    private TextView journal;
    private EditText objectives;
    private TextView objectivesNote;
    private LinearLayout procedureList;
    private EditText procedureName;
    private EditText procedureText;
    private TextView procedureNote;
    private EditText input;
    private Button deposit;

    @Override int tab() { return Tabs.SERAYA; }

    @Override void buildBody(LinearLayout page) {
        this.page = page;
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(14), 0, 0);
        TextView name = Ui.bold(this, "SERAYA", 12, Ui.ROSE);
        head.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cycleButton = small("Cycle maintenant");
        cycleButton.setTextColor(Ui.ROSE);
        cycleButton.setOnClickListener(v -> cycle());
        head.addView(cycleButton);
        Button reload = small("Relire");
        reload.setOnClickListener(v -> {
            objectivesDirty = false;
            procedureDirty = false;
            load();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        head.addView(reload, lp);
        page.addView(head);

        stateLine = Ui.text(this, "", 12, Ui.MUTED);
        stateLine.setPadding(dp(4), dp(6), dp(4), 0);
        page.addView(stateLine);

        int[] rose = {Ui.ROSE};
        paneTabs = Ui.segments(this, PANES, rose, 0, this::showPane);
        page.addView(paneTabs, Ui.matchWrap(this, 12));

        note = Ui.text(this, "", 12, Ui.MUTED);
        note.setPadding(dp(4), dp(8), dp(4), 0);
        page.addView(note);

        LinearLayout notify = Ui.card(this);
        notify.addView(Ui.bold(this, "Notifications Windows", 14, Ui.TEXT));
        TextView why = Ui.text(this, "Quand le PC sonne pour Seraya. Tout reste lisible ici et dans son onglet du PC, quel que soit le choix. "
                + "« important » : seulement quand elle attend une réponse de toi.", 12, Ui.MUTED);
        why.setPadding(0, dp(4), 0, 0);
        notify.addView(why);
        int[] quiet = {Ui.MUTED};
        notifyTabs = Ui.segments(this, NOTIFY, quiet, -1, this::setNotifications);
        notify.addView(notifyTabs, Ui.matchWrap(this, 10));

        // Le dialogue est le dernier élément de la page : sa dernière parole touche la ligne où l'on écrit.
        // Le réglage des notifications vit sous le journal, là où on règle plutôt qu'on ne parle.
        LinearLayout journalAndNotify = new LinearLayout(this);
        journalAndNotify.setOrientation(LinearLayout.VERTICAL);
        journalAndNotify.addView(journalPane());
        journalAndNotify.addView(notify, Ui.matchWrap(this, 14));
        panes[0] = dialoguePane();
        panes[1] = answersPane();
        panes[2] = journalAndNotify;
        panes[3] = objectivesPane();
        panes[4] = proceduresPane();
        for (View p : panes) page.addView(p, Ui.matchWrap(this, 10));
        showPane(0);
    }

    @Override View buildBottom() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(12));
        input = Ui.field(this, "Demande à Seraya…", 4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2_000)});
        bar.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        deposit = Ui.round(this, "➤", Ui.ROSE, Ui.ON_ACCENT, 46);
        deposit.setContentDescription("Déposer la demande pour Seraya");
        deposit.setOnClickListener(v -> deposit());
        ((LinearLayout.LayoutParams) deposit.getLayoutParams()).leftMargin = dp(8);
        bar.addView(deposit);
        return bar;
    }

    @Override void onLink() {
        render();
        if (link == Link.LINKED && serayaRead) load();
    }

    @Override void onPoll() {
        if (serayaRead && !busy) load();
    }

    // ------------------------------------------------------------------ les volets

    private View dialoguePane() {
        talk = new LinearLayout(this);
        talk.setOrientation(LinearLayout.VERTICAL);
        return talk;
    }

    /**
     * La boîte de dialogue : tout ce qu'on dit à Seraya et tout ce qu'elle dit, dans l'ordre, la plus récente en bas.
     * Refaite seulement quand une parole de plus est arrivée.
     */
    private void paintDialogue() {
        JSONArray list = board.optJSONArray("dialogue");
        if (list == null) {
            talk.removeAllViews();
            talk.addView(plain("Echos tourne encore sur l'ancien code : la boîte de dialogue s'affichera ici dans la minute, ou après un redémarrage d'Echos."));
            talkShown = "";
            return;
        }
        int n = list.length();
        JSONObject last = n == 0 ? null : list.optJSONObject(n - 1);
        String print = n + ":" + (last == null ? "" : String.valueOf(last.optDouble("ts", 0)));
        if (print.equals(talkShown)) return;
        talkShown = print;
        talk.removeAllViews();
        if (n == 0) {
            talk.addView(plain("Rien encore. Écris-lui en bas : ta demande et sa réponse s'afficheront ici."));
            return;
        }
        JSONObject before = null;
        for (int i = 0; i < n; i++) {
            JSONObject x = list.optJSONObject(i);
            if (x == null) continue;
            boolean mine = "vous".equals(x.optString("qui"));
            String when = x.optDouble("ts", 0) > 0 ? stamp.format(new Date((long) (x.optDouble("ts", 0) * 1000))) : "";
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(12), dp(8), dp(12), dp(10));
            if (mine) box.setBackground(Ui.rounded(this, Ui.SURFACE2, 12));
            box.addView(Ui.bold(this, (mine ? "VOUS" : "SERAYA") + (when.isEmpty() ? "" : "   " + when), 11, mine ? Ui.MUTED : Ui.ROSE));
            String title = x.optString("titre", "").trim();
            String stem = x.optString("stem", "");
            boolean follows = before != null && "vous".equals(before.optString("qui")) && !stem.isEmpty() && stem.equals(before.optString("stem"));
            if (!mine && !title.isEmpty() && !follows) {
                TextView head = Ui.bold(this, title, 14, Ui.TEXT);
                head.setPadding(0, dp(3), 0, 0);
                box.addView(head);
            }
            TextView text = Ui.text(this, clip(x.optString("texte", "").trim()), 14, Ui.TEXT);
            text.setPadding(0, dp(3), 0, 0);
            text.setTextIsSelectable(true);
            box.addView(text);
            talk.addView(box, Ui.matchWrap(this, i == 0 ? 0 : 6));
            before = x;
        }
        if (pane == 0) toBottom();
    }

    private void toBottom() {
        if (page.getParent() instanceof android.widget.ScrollView) {
            final android.widget.ScrollView scroll = (android.widget.ScrollView) page.getParent();
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private View answersPane() {
        answers = new LinearLayout(this);
        answers.setOrientation(LinearLayout.VERTICAL);
        return answers;
    }

    private View journalPane() {
        LinearLayout card = Ui.card(this);
        journal = Ui.text(this, "", 12, Ui.TEXT);
        journal.setTypeface(android.graphics.Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        card.addView(journal);
        return card;
    }

    private View objectivesPane() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "Ce qu'elle vise : « - » une ligne par objectif, « - [x] » quand c'est fait.", 12, Ui.MUTED));
        objectives = Ui.field(this, "", 40);
        objectives.setMinLines(6);
        objectives.setGravity(Gravity.TOP);
        objectives.addTextChangedListener(new Dirty(() -> objectivesDirty = true));
        card.addView(objectives, Ui.matchWrap(this, 10));
        Button save = Ui.button(this, "Enregistrer ses objectifs", true);
        save.setOnClickListener(v -> saveObjectives());
        card.addView(save, Ui.matchWrap(this, 8));
        objectivesNote = Ui.text(this, "", 12, Ui.MUTED);
        objectivesNote.setPadding(0, dp(8), 0, 0);
        card.addView(objectivesNote);
        return card;
    }

    private View proceduresPane() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "Ses procédures : touche un nom pour la lire ou la réécrire. ● écrite · ○ apprise.", 12, Ui.MUTED));
        procedureList = new LinearLayout(this);
        procedureList.setOrientation(LinearLayout.VERTICAL);
        card.addView(procedureList, Ui.matchWrap(this, 8));
        Button fresh = Ui.button(this, "Nouvelle procédure", false);
        fresh.setOnClickListener(v -> newProcedure());
        card.addView(fresh, Ui.matchWrap(this, 8));
        procedureName = Ui.field(this, "nom-de-la-procedure", 1);
        procedureName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        card.addView(procedureName, Ui.matchWrap(this, 12));
        procedureText = Ui.field(this, "", 60);
        procedureText.setMinLines(8);
        procedureText.setGravity(Gravity.TOP);
        procedureText.setTextSize(13);
        procedureText.setTypeface(android.graphics.Typeface.MONOSPACE);
        procedureText.addTextChangedListener(new Dirty(() -> procedureDirty = true));
        card.addView(procedureText, Ui.matchWrap(this, 8));
        Button save = Ui.button(this, "Enregistrer la procédure", true);
        save.setOnClickListener(v -> saveProcedure());
        card.addView(save, Ui.matchWrap(this, 8));
        procedureNote = Ui.text(this, "", 12, Ui.MUTED);
        procedureNote.setPadding(0, dp(8), 0, 0);
        card.addView(procedureNote);
        return card;
    }

    private void showPane(int index) {
        pane = index;
        Ui.select(paneTabs, index);
        for (int i = 0; i < panes.length; i++) panes[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
        if (index == 0) toBottom();
    }

    // ------------------------------------------------------------------ lecture

    private void load() {
        client.get(SERAYA, (code, body) -> {
            if (code == 200 && body.has("etat")) {
                board = body;
                paint();
            } else if (code == 403) {
                serayaRead = false;
                render();
            } else {
                say(code == 0 ? "Le PC n'est plus joignable." : "Seraya : " + body.optString("error", "code " + code), Ui.WARN);
                failed(code);
            }
        });
    }

    private void paint() {
        JSONObject e = board.optJSONObject("etat");
        if (e == null) e = new JSONObject();
        JSONArray waiting = board.optJSONArray("en_attente");
        JSONArray skills = board.optJSONArray("competences");
        int nWaiting = waiting == null ? 0 : waiting.length();
        stateLine.setText("cycle " + age(e.optDouble("dernier_cycle", 0)) + " · " + e.optInt("taches") + " tâches, "
                + e.optInt("verifiees") + " vérifiées · " + nWaiting + " en attente · " + (skills == null ? 0 : skills.length())
                + " compétences · moteur " + (e.optBoolean("moteur") ? "allumé" : "éteint"));
        stateLine.setTextColor(nWaiting > 0 ? Ui.WARN : Ui.MUTED);

        paintDialogue();
        paintAnswers();
        StringBuilder j = new StringBuilder(clip(board.optString("texte", "").trim()));
        j.append(nWaiting == 0 ? "\n\nEn attente : rien." : "\n\nEn attente (" + nWaiting + ") :");
        for (int i = 0; i < nWaiting; i++) {
            String n = waiting.optString(i);
            j.append("\n  · ").append((n.length() > 19 ? n.substring(16, n.length() - 3) : n).replace('-', ' '));
        }
        JSONArray reflexes = board.optJSONArray("reflexes_appris");
        if (reflexes != null && reflexes.length() > 0) {
            j.append("\n\nRéflexes appris (").append(reflexes.length()).append(") :");
            for (int i = 0; i < reflexes.length(); i++) {
                JSONObject r = reflexes.optJSONObject(i);
                if (r != null) j.append("\n  · « ").append(r.optString("texte_type")).append(" » → ").append(r.optString("outil", "?"));
            }
        }
        journal.setText(j.toString());

        if (!objectivesDirty) {
            filling = true;
            objectives.setText(board.optString("objectifs", ""));
            filling = false;
        }
        paintProcedures();
        String mode = board.optString("notifications", "");
        int at = -1;
        for (int i = 0; i < NOTIFY.length; i++) if (NOTIFY[i].equals(mode)) at = i;
        Ui.select(notifyTabs, at);
        render();
    }

    private void paintAnswers() {
        answers.removeAllViews();
        JSONArray list = board.optJSONArray("reponses");
        if (list == null) {
            answers.addView(plain("Echos tourne encore sur l'ancien code : ses réponses s'afficheront ici après un redémarrage d'Echos sur le PC."));
            return;
        }
        if (list.length() == 0) {
            answers.addView(plain("Aucune réponse pour l'instant. Ce qu'elle vérifie arrive ici, en entier."));
            return;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r == null) continue;
            LinearLayout card = Ui.card(this);
            boolean awaits = r.optBoolean("attend");
            String when = r.optDouble("ts", 0) > 0 ? stamp.format(new Date((long) (r.optDouble("ts", 0) * 1000))) : "";
            card.addView(Ui.bold(this, (when.isEmpty() ? "" : when + " · ") + r.optString("titre", r.optString("stem")), 13,
                    awaits ? Ui.WARN : Ui.ROSE));
            if (awaits) {
                TextView flag = Ui.text(this, "Elle attend ta réponse", 12, Ui.WARN);
                flag.setPadding(0, dp(2), 0, 0);
                card.addView(flag);
            }
            TextView text = Ui.text(this, clip(r.optString("texte", "").trim()), 14, Ui.TEXT);
            text.setPadding(0, dp(8), 0, 0);
            text.setTextIsSelectable(true);
            card.addView(text);
            answers.addView(card, Ui.matchWrap(this, i == 0 ? 0 : 8));
        }
    }

    private void paintProcedures() {
        procedureList.removeAllViews();
        JSONArray skills = board.optJSONArray("competences");
        if (skills == null) return;
        for (int i = 0; i < skills.length(); i++) {
            final JSONObject s = skills.optJSONObject(i);
            if (s == null) continue;
            final String name = s.optString("nom", "?");
            TextView row = Ui.chip(this, (s.optBoolean("ecrite") ? "● " : "○ ") + name, v -> {
                if (procedureDirty && !name.equals(chosen)) {
                    sayProcedure("Des modifications ne sont pas enregistrées : Enregistrer, ou Relire pour les abandonner.", Ui.WARN);
                    return;
                }
                openProcedure(s);
            });
            if (name.equals(chosen)) row.setTextColor(Ui.ROSE);
            LinearLayout.LayoutParams lp = Ui.matchWrap(this, 6);
            procedureList.addView(row, lp);
        }
    }

    private void openProcedure(JSONObject s) {
        chosen = s.optString("nom", "");
        filling = true;
        procedureName.setText(chosen);
        procedureText.setText(s.optString("texte", ""));
        filling = false;
        procedureDirty = false;
        String d = s.optString("description", "");
        sayProcedure(s.optInt("etapes") + " étape(s)" + (d.isEmpty() ? "" : " · " + d), Ui.MUTED);
        paintProcedures();
    }

    private void newProcedure() {
        if (procedureDirty) {
            sayProcedure("Des modifications ne sont pas enregistrées : Enregistrer d'abord, ou Relire.", Ui.WARN);
            return;
        }
        chosen = "";
        filling = true;
        procedureName.setText("ma-nouvelle-procedure");
        procedureText.setText(board == null ? "" : board.optString("gabarit", ""));
        filling = false;
        procedureDirty = true;
        sayProcedure("Un gabarit : remplace chaque ligne ; garde « mots », « agent », les étapes numérotées et « vérification ».", Ui.MUTED);
        paintProcedures();
    }

    // ------------------------------------------------------------------ écriture

    private void post(JSONObject body, int timeoutSeconds, Done done) {
        if (link != Link.LINKED || !serayaWrite) return;
        client.post(SERAYA, body, timeoutSeconds, (code, reply) -> {
            boolean ok = code == 200 && reply.optBoolean("ok", true);
            String text = ok ? reply.optString("text", "fait")
                    : code == 0 ? "Le PC n'est plus joignable." : reply.optString("error", reply.optString("text", "code " + code));
            done.done(ok, text);
            if (!ok) failed(code);
        });
    }

    private interface Done {
        void done(boolean ok, String text);
    }

    private void deposit() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || busy) return;
        busy = true;
        render();
        post(body("demande", text), 30, (ok, said) -> {
            busy = false;
            if (ok) input.setText("");
            say(ok ? said + ". Sa réponse arrivera ici, dans Dialogue." : "Dépôt refusé : " + said, ok ? Ui.OK : Ui.WARN);
            render();
            if (ok) {
                showPane(0);
                load();                                  // ta demande s'affiche tout de suite ; sa réponse au prochain cycle
                main.postDelayed(this::load, 12_000);
            }
        });
    }

    private void cycle() {
        if (busy) return;
        busy = true;
        say("Un cycle maintenant : les demandes en attente, et une initiative. Jusqu'à quatre minutes.", Ui.MUTED);
        render();
        post(body("cycle", true), 250, (ok, said) -> {
            busy = false;
            say(clip(said), ok ? Ui.OK : Ui.WARN);
            render();
            load();
        });
    }

    private void saveObjectives() {
        String text = objectives.getText().toString();
        if (text.trim().isEmpty()) {
            objectivesNote.setText("Vide : rien enregistré. « Relire » retrouve le texte.");
            objectivesNote.setTextColor(Ui.WARN);
            return;
        }
        objectivesNote.setText("Enregistrement…");
        objectivesNote.setTextColor(Ui.MUTED);
        post(body("objectifs", text), 30, (ok, said) -> {
            if (ok) objectivesDirty = false;
            objectivesNote.setText(said);
            objectivesNote.setTextColor(ok ? Ui.OK : Ui.WARN);
        });
    }

    private void saveProcedure() {
        final String name = procedureName.getText().toString().trim();
        String text = procedureText.getText().toString();
        if (name.isEmpty()) {
            sayProcedure("Un nom d'abord.", Ui.WARN);
            return;
        }
        if (text.trim().isEmpty()) {
            sayProcedure("Vide : rien enregistré.", Ui.WARN);
            return;
        }
        sayProcedure("Enregistrement…", Ui.MUTED);
        JSONObject body = body("competence", name);
        try {
            body.put("texte", text);
        } catch (Exception ignored) {
            // Une clé et une chaîne : put ne peut pas échouer.
        }
        post(body, 30, (ok, said) -> {
            if (ok) {
                procedureDirty = false;
                chosen = name;
                load();
            }
            sayProcedure(said, ok ? Ui.OK : Ui.WARN);
        });
    }

    private void setNotifications(int index) {
        if (index < 0 || index >= NOTIFY.length) return;
        post(body("notifications", NOTIFY[index]), 20, (ok, said) -> {
            if (ok) Ui.select(notifyTabs, index);
            say(said, ok ? Ui.OK : Ui.WARN);
        });
    }

    // ------------------------------------------------------------------ écran

    private void render() {
        boolean linked = link == Link.LINKED;
        boolean read = linked && serayaRead;
        boolean write = linked && serayaWrite;
        enable(deposit, write && !busy);
        enable(input, write);
        enable(cycleButton, write && !busy);
        cycleButton.setText(busy ? "En cours…" : "Cycle maintenant");
        enable(notifyTabs, write);
        if (!linked) {
            stateLine.setText("Seraya s'affiche ici une fois le PC relié.");
            stateLine.setTextColor(Ui.MUTED);
        } else if (!read) {
            stateLine.setText("Le pont ouvert sur le PC est encore l'ancien : il ne laisse pas passer Seraya. "
                    + "Redémarre Echos sur le PC (le pont s'ouvrira avec lui), ou relance Appairer.cmd.");
            stateLine.setTextColor(Ui.WARN);
        } else if (board == null) {
            stateLine.setText("Lecture de Seraya…");
            stateLine.setTextColor(Ui.MUTED);
        }
    }

    private void say(String text, int color) {
        note.setText(text);
        note.setTextColor(color);
    }

    private void sayProcedure(String text, int color) {
        procedureNote.setText(text);
        procedureNote.setTextColor(color);
    }

    private TextView plain(String text) {
        TextView t = Ui.text(this, text, 13, Ui.MUTED);
        t.setPadding(dp(4), dp(6), dp(4), 0);
        return t;
    }

    private Button small(String label) {
        Button b = Ui.button(this, label, false);
        b.setTextSize(13);
        b.setMinHeight(dp(36));
        b.setMinimumHeight(dp(36));
        b.setPadding(dp(12), dp(4), dp(12), dp(4));
        return b;
    }

    private static String age(double ts) {
        if (ts <= 0) return "jamais";
        long d = Math.max(0, System.currentTimeMillis() / 1000 - (long) ts);
        if (d < 90) return "il y a " + d + " s";
        if (d < 5400) return "il y a " + d / 60 + " min";
        return "il y a " + d / 3600 + " h";
    }

    private static String clip(String text) {
        return text.length() <= TEXT_MAX ? text : text.substring(0, TEXT_MAX) + "…";
    }

    /** Note qu'un champ a été modifié à la main (pas quand c'est l'écran lui-même qui le remplit). */
    private final class Dirty implements TextWatcher {
        private final Runnable mark;

        Dirty(Runnable mark) { this.mark = mark; }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }

        @Override public void afterTextChanged(Editable s) {
            if (!filling) mark.run();
        }
    }
}
