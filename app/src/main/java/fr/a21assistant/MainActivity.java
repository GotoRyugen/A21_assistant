package fr.a21assistant;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import fr.a21assistant.devices.LinkStatus;
import fr.a21assistant.engine.ActionRequest;
import fr.a21assistant.engine.ActionSpec;
import fr.a21assistant.engine.EngineResponse;
import fr.a21assistant.engine.Origin;
import fr.a21assistant.engine.PreparedAction;
import fr.a21assistant.engine.RiskLevel;
import fr.a21assistant.engine.StandardActions;

/**
 * Écran de conversation. Toute demande passe par le moteur partagé ({@link A21Core}) :
 * comprendre → préparer → confirmer → exécuter. Les confirmations s'affichent
 * comme des cartes dans la conversation.
 */
public class MainActivity extends Activity {
    private static final int SPEECH_REQUEST = 100;
    private static final String UTTERANCE_CONFIRM = "a21-confirm";
    private static final long RELAY_POLL_MS = 30_000L;

    private A21Core core;
    private TextToSpeech tts;
    private final Handler main = new Handler(Looper.getMainLooper());

    private LinearLayout messages;
    private ScrollView scroll;
    private TextView brain;
    private View brainDot;
    private TextView banner;
    private EditText input;

    /** Cartes de confirmation affichées : id de l'action préparée → carte. */
    private final Map<String, ActionCard> cards = new HashMap<>();
    private String pendingCardId;
    private final Map<String, RelayTicket> relayTickets = Collections.synchronizedMap(new HashMap<>());
    private boolean visible;

    private static final class RelayTicket {
        final A21RelayClient client;
        final String commandId;
        RelayTicket(A21RelayClient client, String commandId) { this.client = client; this.commandId = commandId; }
    }

    private static final class ActionCard {
        LinearLayout root;
        LinearLayout buttons;
        TextView state;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        core = A21Core.get(this);
        // La montre et les lunettes choisies se relient dès l'ouverture, sans passer par leurs écrans.
        DeviceAutoLink.start(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        tts = new TextToSpeech(this, r -> { if (r == TextToSpeech.SUCCESS) tts.setLanguage(Locale.FRANCE); });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onError(String id) { }
            @Override public void onDone(String id) {
                // Après « Tu confirmes ? », le micro se rouvre pour répondre oui ou non.
                if (UTTERANCE_CONFIRM.equals(id)) main.post(() -> { if (pendingCardId != null && visible) startVoiceInput(); });
            }
        });

        setContentView(buildLayout());
        addAssistant("Bonjour ! Parle-moi ou écris ta demande. Je te montre toujours ce que j'ai compris, "
                + "et je demande ton accord avant toute action sensible.");
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        WatchLink.get(this).setListener(this::refreshTabs);
        GlassesLink.get(this).setListener(this::refreshTabs);
        refreshTabs();
        // A21 est à l'écran : c'est le moment où Android accepte de démarrer le service qui
        // gardera la montre et les lunettes reliées une fois l'appli quittée.
        LinkService.start(this);
        core.reloadSettings();
        refreshBrain();
        core.localModel.setListener(this::onModelChange);
        offerModelIfNeeded();
        main.removeCallbacks(relayLoop);
        main.post(relayLoop);
    }

    @Override protected void onPause() {
        visible = false;
        WatchLink.get(this).setListener(null);
        GlassesLink.get(this).setListener(null);
        core.localModel.setListener(null);
        main.removeCallbacks(relayLoop);
        super.onPause();
    }

    // ------------------------------------------------------------------ modèle embarqué (automatique)

    private LocalModelManager.State announced;
    private boolean offeredThisLaunch;

    private void onModelChange(LocalModelManager.State s, String msg, int pct) {
        refreshBrain();
        switch (s) {
            case TELECHARGEMENT:
            case CHARGEMENT:
                showBanner(msg);
                break;
            case PRET:
            case ERREUR:
            case NON_PRIS_EN_CHARGE:
                hideBanner();
                if (announced != s) addSystem(msg);
                break;
            default:
                hideBanner();
                if (announced == LocalModelManager.State.TELECHARGEMENT) addSystem(msg);
        }
        announced = s;
    }

    /** Premier lancement : proposer d'installer Qwen dans le téléphone, taille choisie selon la mémoire. */
    private void offerModelIfNeeded() {
        LocalModelManager lm = core.localModel;
        if (offeredThisLaunch || lm.installedFile() != null || lm.state() != LocalModelManager.State.ABSENT
                || core.prefs.getBoolean("offer_dismissed", false)) return;
        offeredThisLaunch = true;
        LocalModelManager.Entry e = lm.recommended();
        LinearLayout card = Ui.card(this);
        card.setBackground(Ui.outlined(this, Ui.SURFACE, Ui.ACCENT_DARK, 18));
        card.addView(Ui.bold(this, "Comprendre les demandes libres, sans Internet", 17, Ui.TEXT));
        TextView body = Ui.text(this, "Je peux installer " + e.label + " directement dans le téléphone ("
                + e.size + ", licence " + e.license + ", choisi selon sa mémoire). Téléchargement unique, ensuite tout reste hors ligne : "
                + "aucun serveur, rien ne sort du téléphone."
                + (lm.onMeteredNetwork() ? "\n\n⚠ Tu es sur les données mobiles : mieux vaut attendre le Wi-Fi." : ""), 14, Ui.MUTED);
        body.setPadding(0, dp(6), 0, 0);
        card.addView(body);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(12), 0, 0);
        Button later = Ui.button(this, "Plus tard", false);
        Button install = Ui.button(this, "Installer", true);
        row.addView(later, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ip.leftMargin = dp(10);
        row.addView(install, ip);
        card.addView(row);
        later.setOnClickListener(v -> {
            core.prefs.edit().putBoolean("offer_dismissed", true).apply();
            messages.removeView(card);
            addSystem("D'accord. Tu pourras l'installer plus tard dans Réglages › Intelligence.");
        });
        install.setOnClickListener(v -> {
            messages.removeView(card);
            core.localModel.download(e);
        });
        messages.addView(card, Ui.matchWrap(this, 12));
        scrollToEnd();
    }

    // ------------------------------------------------------------------ moteur

    private void submit(String text, Origin origin) {
        addUser(text);
        TextView thinking = addAssistant("…");
        core.worker.execute(() -> {
            EngineResponse r = core.engine.handle(text, origin);
            main.post(() -> {
                messages.removeView(thinking);
                render(r);
            });
        });
    }

    private void render(EngineResponse r) {
        PreparedAction a = r.action;
        // Toute réponse qui ne concerne pas la carte en attente la clôt (le moteur l'a déjà oubliée).
        if (pendingCardId != null && (a == null || !a.id.equals(pendingCardId))) {
            closeCard(pendingCardId, "Remplacée par une nouvelle demande", Ui.MUTED);
        }
        switch (r.status) {
            case CONFIRMATION_DEMANDEE:
                addActionCard(a);
                speak(r.spoken, UTTERANCE_CONFIRM);
                break;
            case EXECUTEE:
                if (a != null && cards.containsKey(a.id)) closeCard(a.id, "✔ Fait", Ui.OK);
                addAssistant(r.display);
                if (a != null && !cards.containsKey(a.id)) addCaption("Compris : " + a.understoodBy());
                speak(r.spoken, "a21-response");
                break;
            case ANNULEE:
                if (a != null) closeCard(a.id, "✖ Annulée", Ui.MUTED);
                addAssistant(r.display);
                speak(r.spoken, "a21-response");
                break;
            case REJETEE:
            case ECHEC:
                if (a != null) closeCard(a.id, r.status == EngineResponse.Status.ECHEC ? "⚠ Échec" : "⏱ Non exécutée", Ui.DANGER);
                addAssistant(r.display);
                speak(r.spoken, "a21-response");
                break;
            default:
                addAssistant(r.display);
                speak(r.spoken, "a21-response");
        }
        if (a != null) reportToRelayIfNeeded(a.id, r);
    }

    private void confirm(String id) {
        core.worker.execute(() -> {
            EngineResponse r = core.engine.confirm(id);
            main.post(() -> render(r.action == null ? withId(r, id) : r));
        });
    }

    private void cancel(String id) {
        core.worker.execute(() -> {
            EngineResponse r = core.engine.cancel(id);
            main.post(() -> {
                if (r.action == null) closeCard(id, "✖ Annulée", Ui.MUTED);
                render(r);
            });
        });
    }

    /** Une confirmation tardive renvoie une réponse sans action : on clôt quand même la bonne carte. */
    private EngineResponse withId(EngineResponse r, String id) {
        if (cards.containsKey(id)) closeCard(id, "⏱ Délai dépassé", Ui.DANGER);
        return r;
    }

    private void speak(String text, String id) {
        if (tts != null && text != null && !text.isEmpty()) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
    }

    // ------------------------------------------------------------------ interface

    private TextView watchState;
    private TextView healthState;
    private TextView glassesState;

    /** Les trois tuiles de l'accueil : où en sont la montre et les lunettes, et la dernière fréquence cardiaque reçue. */
    private void refreshTabs() {
        if (watchState == null || healthState == null || glassesState == null) return;
        android.content.SharedPreferences p = getSharedPreferences(DevicesActivity.PREFS, MODE_PRIVATE);
        WatchLink w = WatchLink.get(this);
        boolean hasWatch = !p.getString("watch_address", "").isEmpty();
        watchState.setText(hasWatch ? LinkStatus.state(false, w.linked, w.waiting, w.connecting, w.battery) : "à choisir");
        watchState.setTextColor(hasWatch && w.linked ? Ui.OK : Ui.MUTED);
        boolean fresh = w.linked && w.liveHeart > 0 && System.currentTimeMillis() - w.liveHeartAt < 5 * 60_000L;
        healthState.setText(fresh ? w.liveHeart + " bpm" : "cœur, pas");      // une tuile étroite : « cœur, pas, sommeil » y était coupé
        healthState.setTextColor(fresh ? Ui.ROSE : Ui.MUTED);
        GlassesLink g = GlassesLink.get(this);
        boolean hasGlasses = !p.getString("glasses_address", "").isEmpty();
        glassesState.setText(hasGlasses ? LinkStatus.state(true, g.linked, g.waiting, g.connecting, g.battery) : "à choisir");
        glassesState.setTextColor(hasGlasses && g.linked ? Ui.OK : Ui.MUTED);
    }

    private View buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // En-tête
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(18), dp(12), dp(10));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.bold(this, "A21", 26, Ui.TEXT));
        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        brainDot = new View(this);
        status.addView(brainDot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        brain = Ui.text(this, "", 13, Ui.MUTED);
        brain.setPadding(dp(6), 0, 0, 0);
        brain.setSingleLine(true);
        status.addView(brain);
        titles.addView(status);
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button settings = Ui.round(this, "⚙", Ui.SURFACE2, Ui.TEXT, 44);
        settings.setContentDescription("Réglages");
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings);
        root.addView(header);

        // Les trois onglets d'A21, les mêmes sur chaque écran : A21 (ici), Echos et Seraya (le PC).
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(16), 0, dp(16), 0);
        tabs.addView(Tabs.bar(this, Tabs.A21), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(tabs);
        // La montre et les lunettes vivent dans l'onglet A21 : trois tuiles, chacune avec son état, qui ouvrent
        // leur écran. La recherche d'appareils et les réglages de liaison restent dans Réglages › Appareils.
        LinearLayout devices = new LinearLayout(this);
        devices.setPadding(dp(16), dp(10), dp(16), dp(8));
        watchState = Ui.tile(this, devices, "Montre", false, v -> startActivity(new Intent(this, WatchActivity.class)));
        healthState = Ui.tile(this, devices, "Mesures", false, v -> startActivity(new Intent(this, HealthActivity.class)));
        glassesState = Ui.tile(this, devices, "Lunettes", true, v -> startActivity(new Intent(this, GlassesActivity.class)));
        root.addView(devices);

        // Bandeau de progression (réglage automatique)
        banner = Ui.text(this, "", 13, Ui.ACCENT);
        banner.setBackground(Ui.outlined(this, 0xFF1D1838, Ui.ACCENT_DARK, 12));
        banner.setPadding(dp(14), dp(10), dp(14), dp(10));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = Ui.matchWrap(this, 0);
        blp.leftMargin = dp(16);
        blp.rightMargin = dp(16);
        root.addView(banner, blp);

        // Conversation
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(16), dp(8), dp(16), dp(12));
        scroll.addView(messages);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Suggestions
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(dp(16), dp(4), dp(8), dp(8));
        String[][] suggestions = {
                {"Aide", "aide"}, {"Wi-Fi", "ouvre le Wi-Fi"}, {"Minuteur 5 min", "mets un minuteur de 5 minutes"},
                {"Réveil 7h", "réveille-moi à 7h"}, {"Mes souvenirs", "que sais-tu"}, {"État", "est-ce que tu es prêt"}};
        for (String[] s : suggestions) chips.addView(Ui.chip(this, s[0], v -> submit(s[1], Origin.TEXTE_LOCAL)));
        chipsScroll.addView(chips);
        root.addView(chipsScroll);

        // Barre de saisie
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(6), dp(12), dp(14));
        input = new EditText(this);
        input.setHint("Écris une demande…");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.outlined(this, Ui.SURFACE, Ui.BORDER, 24));
        input.setPadding(dp(18), dp(12), dp(18), dp(12));
        bar.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button send = Ui.round(this, "➤", Ui.SURFACE2, Ui.ACCENT, 46);
        send.setContentDescription("Envoyer");
        LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) send.getLayoutParams();
        slp.leftMargin = dp(8);
        bar.addView(send, slp);
        Button mic = Ui.round(this, "🎙", Ui.ACCENT, Ui.BG, 60);
        mic.setContentDescription("Parler à A21");
        LinearLayout.LayoutParams mlp = (LinearLayout.LayoutParams) mic.getLayoutParams();
        mlp.leftMargin = dp(8);
        bar.addView(mic, mlp);
        root.addView(bar);

        Runnable sendText = () -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            input.setText("");
            submit(t, Origin.TEXTE_LOCAL);
        };
        send.setOnClickListener(v -> sendText.run());
        input.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEND) { sendText.run(); return true; }
            return false;
        });
        mic.setOnClickListener(v -> startVoiceInput());
        return root;
    }

    private void refreshBrain() {
        boolean model = core.modelActive();
        brain.setText(core.brainLabel() + (core.prefs.getBoolean("strict", false) ? " · stricte" : ""));
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(model ? Ui.OK : Ui.WARN);
        brainDot.setBackground(dot);
    }

    private void showBanner(String text) {
        banner.setText(text);
        banner.setVisibility(View.VISIBLE);
    }

    private void hideBanner() { banner.setVisibility(View.GONE); }

    private TextView bubble(String text, boolean user) {
        TextView t = Ui.text(this, text, 16, user ? Ui.BG : Ui.TEXT);
        t.setTextIsSelectable(!user);
        t.setBackground(user ? Ui.rounded(this, Ui.ACCENT, 18) : Ui.rounded(this, Ui.SURFACE, 18));
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.gravity = user ? Gravity.END : Gravity.START;
        messages.addView(t, lp);
        scrollToEnd();
        return t;
    }

    private TextView addUser(String text) { return bubble(text, true); }

    private TextView addAssistant(String text) { return bubble(text, false); }

    private void addCaption(String text) {
        TextView t = Ui.text(this, text, 12, Ui.MUTED);
        t.setPadding(dp(6), dp(4), 0, 0);
        messages.addView(t);
        scrollToEnd();
    }

    private void addSystem(String text) {
        TextView t = Ui.text(this, text, 13, Ui.MUTED);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(12), dp(12), dp(4));
        messages.addView(t, Ui.matchWrap(this, 4));
        scrollToEnd();
    }

    private void addActionCard(PreparedAction a) {
        ActionCard card = new ActionCard();
        card.root = Ui.card(this);
        card.root.setBackground(Ui.outlined(this, Ui.SURFACE, riskColor(a.spec.risk), 18));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.bold(this, a.origin == Origin.RELAIS_DISTANT ? "Demande distante" : "À confirmer", 13, Ui.MUTED),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(Ui.badge(this, riskLabel(a.spec.risk), riskColor(a.spec.risk)));
        card.root.addView(top);

        TextView summary = Ui.bold(this, capitalize(a.summary), 18, Ui.TEXT);
        summary.setPadding(0, dp(8), 0, dp(4));
        card.root.addView(summary);
        card.root.addView(Ui.text(this, "Compris : " + a.understoodBy(), 12, Ui.MUTED));

        card.buttons = new LinearLayout(this);
        card.buttons.setPadding(0, dp(12), 0, 0);
        Button no = Ui.button(this, "Annuler", false);
        Button yes = Ui.button(this, "Confirmer", true);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        card.buttons.addView(no, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        half2.leftMargin = dp(10);
        card.buttons.addView(yes, half2);
        card.root.addView(card.buttons);

        card.state = Ui.bold(this, "", 14, Ui.MUTED);
        card.state.setPadding(0, dp(10), 0, 0);
        card.state.setVisibility(View.GONE);
        card.root.addView(card.state);
        card.root.addView(Ui.text(this, "Tu peux aussi répondre « oui » ou « non » à voix haute.", 12, Ui.MUTED));

        yes.setOnClickListener(v -> { yes.setEnabled(false); no.setEnabled(false); confirm(a.id); });
        no.setOnClickListener(v -> cancel(a.id));

        messages.addView(card.root, Ui.matchWrap(this, 12));
        cards.put(a.id, card);
        pendingCardId = a.id;
        scrollToEnd();

        long delay = Math.max(0, a.expiresAt - System.currentTimeMillis()) + 500;
        main.postDelayed(() -> {
            if (a.id.equals(pendingCardId) && core.engine.pending() == null) closeCard(a.id, "⏱ Délai dépassé, rien n'a été fait", Ui.DANGER);
        }, delay);
    }

    private void closeCard(String id, String label, int color) {
        ActionCard c = cards.get(id);
        if (c == null) return;
        if (id.equals(pendingCardId)) pendingCardId = null;
        if (c.state.getVisibility() == View.VISIBLE) return;
        c.buttons.setVisibility(View.GONE);
        c.state.setText(label);
        c.state.setTextColor(color);
        c.state.setVisibility(View.VISIBLE);
        RelayTicket t = relayTickets.remove(id);
        if (t != null && !label.startsWith("✔")) {
            core.worker.execute(() -> reportRemoteResult(t.client, t.commandId, "rejected", label));
        }
    }

    private static String riskLabel(RiskLevel r) {
        switch (r) {
            case LECTURE: return "Lecture";
            case OUVERTURE: return "Ouverture";
            case MODIFICATION: return "Modification";
            case SUPPRESSION: return "Suppression";
            default: return "Communication";
        }
    }

    private static int riskColor(RiskLevel r) {
        switch (r) {
            case LECTURE:
            case OUVERTURE: return Ui.ACCENT;
            case MODIFICATION: return Ui.WARN;
            default: return Ui.DANGER;
        }
    }

    private static String capitalize(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void scrollToEnd() { scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }

    private int dp(float v) { return Ui.dp(this, v); }

    // ------------------------------------------------------------------ relais distant (automatique)

    private final Runnable relayLoop = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            if (core.relayEnabled() && pendingCardId == null) pollRelay(false);
            main.postDelayed(this, RELAY_POLL_MS);
        }
    };

    /** Interroge le relais (seulement s'il est activé dans les Réglages). Silencieux s'il n'y a rien. */
    void pollRelay(boolean verbose) {
        String endpoint = core.relayPrefs.getString("url", "");
        String secret = core.relayPrefs.getString("device_token", "");
        if (endpoint.isEmpty() || secret.isEmpty()) return;
        core.worker.execute(() -> {
            A21RelayClient client;
            JSONObject command;
            try {
                client = new A21RelayClient(endpoint, secret);
                command = client.poll().optJSONObject("command");
            } catch (Exception e) {
                if (verbose) main.post(() -> addSystem("Relais indisponible : " + e.getMessage()));
                return;
            }
            if (command == null) {
                if (verbose) main.post(() -> addSystem("Relais joignable : aucune commande en attente."));
                return;
            }
            RemoteCommandPolicy.ValidatedCommand validated;
            try {
                validated = RemoteCommandPolicy.validate(command.toString(), System.currentTimeMillis());
            } catch (Exception e) {
                String id = command.optString("id", "");
                if (id.length() == 36) reportRemoteResult(client, id, "rejected", "Commande refusée : " + e.getMessage());
                main.post(() -> addSystem("Commande du relais refusée : " + e.getMessage()));
                return;
            }
            ActionRequest request = RelayCommandMapper.toRequest(validated.action);
            if (request == null) {
                List<String> titles = new ArrayList<>();
                for (ActionSpec s : core.engine.registry().all()) titles.add(s.title);
                reportRemoteResult(client, validated.id, "completed", "Actions : " + String.join(", ", titles) + ".");
                main.post(() -> addSystem("Liste des capacités envoyée au relais."));
                return;
            }
            EngineResponse r = core.engine.submit(request, Origin.RELAIS_DISTANT, validated.expiresAt);
            if (r.action != null && r.status == EngineResponse.Status.CONFIRMATION_DEMANDEE) {
                relayTickets.put(r.action.id, new RelayTicket(client, validated.id));
            } else {
                reportRemoteResult(client, validated.id, relayStatus(r), r.display);
            }
            main.post(() -> {
                addSystem("Demande reçue du relais ChatGPT.");
                render(r);
            });
        });
    }

    private void reportToRelayIfNeeded(String preparedId, EngineResponse r) {
        if (r.status == EngineResponse.Status.CONFIRMATION_DEMANDEE) return;
        RelayTicket t = relayTickets.remove(preparedId);
        if (t != null) core.worker.execute(() -> reportRemoteResult(t.client, t.commandId, relayStatus(r), r.display));
    }

    private static String relayStatus(EngineResponse r) {
        switch (r.status) {
            case EXECUTEE: return "completed";
            case ECHEC: return "failed";
            default: return "rejected";
        }
    }

    private void reportRemoteResult(A21RelayClient client, String id, String result, String message) {
        try {
            String m = message == null ? "" : message;
            client.sendResult(id, result, m.length() > 900 ? m.substring(0, 900) : m);
        } catch (Exception e) {
            main.post(() -> addSystem("Action traitée ici, mais résultat non transmis au relais."));
        }
    }

    // ------------------------------------------------------------------ voix

    private void startVoiceInput() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, pendingCardId != null ? "Oui ou non ?" : "Dis ta demande");
        try {
            startActivityForResult(intent, SPEECH_REQUEST);
        } catch (Exception e) {
            addSystem("Reconnaissance vocale indisponible sur cet appareil.");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SPEECH_REQUEST && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) submit(results.get(0), Origin.VOIX_LOCALE);
        }
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
