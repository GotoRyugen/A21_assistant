package fr.a21assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fr.a21assistant.engine.ActionRegistry;
import fr.a21assistant.engine.ActionRequest;
import fr.a21assistant.engine.ActionSpec;
import fr.a21assistant.engine.AssistantEngine;
import fr.a21assistant.engine.CompositeInterpreter;
import fr.a21assistant.engine.ConfirmationPolicy;
import fr.a21assistant.engine.EngineJournal;
import fr.a21assistant.engine.EngineResponse;
import fr.a21assistant.engine.IntentInterpreter;
import fr.a21assistant.engine.MemoryStore;
import fr.a21assistant.engine.ModelInterpreter;
import fr.a21assistant.engine.OpenAiCompatibleModel;
import fr.a21assistant.engine.Origin;
import fr.a21assistant.engine.PreparedAction;
import fr.a21assistant.engine.RuleInterpreter;
import fr.a21assistant.engine.StandardActions;

/**
 * Interface d'A21. Toute demande (voix, texte, relais) passe par le même
 * {@link AssistantEngine} : comprendre → préparer → confirmer → exécuter.
 */
public class MainActivity extends Activity {
    private static final int SPEECH_REQUEST = 100;
    private static final String UTTERANCE_CONFIRM = "a21-confirm";
    private static final String DEFAULT_MODEL = "qwen2.5:3b-instruct";

    private TextView status;
    private TextView understanding;
    private TextView memoryStatus;
    private TextView engineLabel;
    private TextToSpeech tts;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile PyObject memoryBridge;
    private volatile MemoryStore memoryStore;
    private SharedPreferences relayPrefs;
    private SharedPreferences modelPrefs;

    private AssistantEngine engine;
    private RuleInterpreter rules;
    private AlertDialog confirmDialog;
    private String confirmDialogId;
    /** Actions issues du relais en attente de confirmation : id préparé → commande du relais. */
    private final Map<String, RelayTicket> relayTickets = Collections.synchronizedMap(new HashMap<>());

    private static final class RelayTicket {
        final A21RelayClient client;
        final String commandId;
        RelayTicket(A21RelayClient client, String commandId) {
            this.client = client;
            this.commandId = commandId;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        relayPrefs = getSharedPreferences("a21_relay", MODE_PRIVATE);
        modelPrefs = getSharedPreferences("a21_model", MODE_PRIVATE);
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) tts.setLanguage(Locale.FRANCE);
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onError(String id) { }
            @Override public void onDone(String id) {
                // Après « Tu confirmes ? », on réouvre le micro pour que l'utilisateur réponde oui/non.
                if (UTTERANCE_CONFIRM.equals(id)) runOnUiThread(() -> {
                    if (confirmDialog != null && confirmDialog.isShowing()) startVoiceInput();
                });
            }
        });

        buildEngine();
        setContentView(buildLayout());
        worker.execute(this::initializeMemory);
    }

    // ------------------------------------------------------------------ moteur

    private void buildEngine() {
        ActionRegistry registry = new ActionRegistry();
        rules = StandardActions.install(registry, new AndroidDeviceControls(this),
                () -> {
                    MemoryStore m = memoryStore;
                    if (m == null) throw new IllegalStateException("la mémoire démarre encore, réessaie dans un instant");
                    return m;
                },
                this::statusText);
        engine = new AssistantEngine(registry, buildInterpreter(), policy(), System::currentTimeMillis,
                new EngineJournal(300));
    }

    private IntentInterpreter buildInterpreter() {
        if (!modelPrefs.getBoolean("enabled", false)) return rules;
        try {
            OpenAiCompatibleModel model = new OpenAiCompatibleModel(
                    modelPrefs.getString("url", ""),
                    modelPrefs.getString("model", DEFAULT_MODEL),
                    modelPrefs.getString("key", ""),
                    60_000,
                    modelPrefs.getBoolean("json_mode", true));
            return new CompositeInterpreter(rules,
                    new ModelInterpreter(model, modelPrefs.getBoolean("conversation", true)));
        } catch (IllegalArgumentException e) {
            return rules;
        }
    }

    private ConfirmationPolicy policy() {
        return modelPrefs.getBoolean("strict", false) ? ConfirmationPolicy.strict() : ConfirmationPolicy.standard();
    }

    private String statusText() {
        return "A21 est prêt.\nCompréhension : " + engine.interpreter().name()
                + "\nConfirmation : " + (modelPrefs.getBoolean("strict", false) ? "stricte" : "standard")
                + "\nMémoire : " + (memoryStore != null ? "active" : "pas encore prête")
                + "\nActions disponibles : " + engine.registry().all().size() + ".";
    }

    /** Envoie une phrase au moteur (thread de travail), puis affiche la réponse. */
    private void submitUtterance(String text, Origin origin) {
        status.setText("« " + text + " »\nAnalyse…");
        worker.execute(() -> {
            EngineResponse r = engine.handle(text, origin);
            runOnUiThread(() -> render(r));
        });
    }

    private void render(EngineResponse r) {
        PreparedAction a = r.action;
        if (a != null) {
            understanding.setText("Compris : " + a.understoodBy() + "\nPréparé : " + a.summary
                    + "\nRisque : " + a.spec.risk.name().toLowerCase(Locale.FRANCE)
                    + (a.confirmationRequired ? " — confirmation demandée" : ""));
        } else {
            understanding.setText("");
        }
        status.setText(r.display);

        if (confirmDialog != null && confirmDialog.isShowing()
                && (r.status != EngineResponse.Status.CONFIRMATION_DEMANDEE || a == null || !a.id.equals(confirmDialogId))) {
            confirmDialogId = null; // fermeture sans annulation : la réponse vient d'ailleurs (voix)
            confirmDialog.dismiss();
        }

        if (r.status == EngineResponse.Status.CONFIRMATION_DEMANDEE && a != null) {
            showConfirmation(a);
            speak(r.spoken, UTTERANCE_CONFIRM);
        } else {
            speak(r.spoken, "a21-response");
        }
        if (a != null) reportToRelayIfNeeded(a.id, r);
        if (a != null && (a.spec.id.equals(StandardActions.MEMORISER) || a.spec.id.equals(StandardActions.OUBLIER))) {
            refreshMemoryStatus();
        }
    }

    private void showConfirmation(PreparedAction a) {
        String origin = a.origin == Origin.RELAIS_DISTANT ? "Demande reçue par le relais distant.\n\n" : "";
        confirmDialogId = a.id;
        confirmDialog = new AlertDialog.Builder(this)
                .setTitle("Confirmer l'action ?")
                .setMessage(origin + "J'ai compris : " + a.understoodBy() + "\n\nJe vais " + a.summary
                        + ".\n\nRien ne sera fait sans ton accord. Tu peux aussi répondre « oui » ou « non » à voix haute.")
                .setPositiveButton("Confirmer", (d, w) -> {
                    String id = a.id;
                    confirmDialogId = null;
                    worker.execute(() -> {
                        EngineResponse r = engine.confirm(id);
                        runOnUiThread(() -> render(r));
                    });
                })
                .setNegativeButton("Annuler", (d, w) -> cancelPending(a.id))
                .setOnCancelListener(d -> cancelPending(a.id))
                .show();
    }

    private void cancelPending(String id) {
        if (id == null || !id.equals(confirmDialogId)) return;
        confirmDialogId = null;
        worker.execute(() -> {
            EngineResponse r = engine.cancel(id);
            runOnUiThread(() -> render(r));
        });
    }

    private void speak(String text, String utteranceId) {
        if (tts != null && text != null && !text.isEmpty()) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
        }
    }

    // ------------------------------------------------------------------ interface

    private ScrollView buildLayout() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(36, 60, 36, 36);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("🤖 A21 Assistant");
        title.setTextSize(28);
        title.setTextColor(0xFF55D6BE);
        layout.addView(title);

        engineLabel = new TextView(this);
        engineLabel.setTextSize(14);
        engineLabel.setTextColor(0xFFFFFFFF);
        engineLabel.setPadding(0, 18, 0, 24);
        layout.addView(engineLabel);
        updateEngineLabel();

        Button voice = new Button(this);
        voice.setText("🎙 Parler à A21");
        voice.setOnClickListener(v -> startVoiceInput());
        layout.addView(voice);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        EditText input = new EditText(this);
        input.setHint("Écrire une demande…");
        input.setHintTextColor(0xFF9CA3AF);
        input.setTextColor(0xFFFFFFFF);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        row.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button send = new Button(this);
        send.setText("Envoyer");
        Runnable sendText = () -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            input.setText("");
            submitUtterance(t, Origin.TEXTE_LOCAL);
        };
        send.setOnClickListener(v -> sendText.run());
        input.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEND) { sendText.run(); return true; }
            return false;
        });
        row.addView(send);
        layout.addView(row);

        status = new TextView(this);
        status.setText("Prêt. Parle ou écris une demande. Dis « aide » pour la liste des actions.");
        status.setTextColor(0xFF55D6BE);
        status.setTextSize(16);
        status.setPadding(0, 28, 0, 0);
        layout.addView(status);

        understanding = new TextView(this);
        understanding.setTextColor(0xFFCBD5E1);
        understanding.setTextSize(13);
        understanding.setPadding(0, 12, 0, 12);
        layout.addView(understanding);

        addButton(layout, "Configurer le modèle IA", v -> configureModel());
        addButton(layout, "Journal du moteur", v -> showJournal());
        addButton(layout, "Configurer le relais ChatGPT", v -> configureRelay());
        addButton(layout, "Vérifier les commandes du relais", v -> pollRelay());
        addButton(layout, "Configurer l'accessibilité",
                v -> startActivity(new Intent("android.settings.ACCESSIBILITY_SETTINGS")));
        addButton(layout, "Vérifier la mémoire", v -> refreshMemoryStatus());

        memoryStatus = new TextView(this);
        memoryStatus.setText("Initialisation de la mémoire locale...");
        memoryStatus.setTextColor(0xFFFFFFFF);
        memoryStatus.setTextSize(14);
        memoryStatus.setPadding(0, 18, 0, 0);
        layout.addView(memoryStatus);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF101827);
        scroll.addView(layout);
        return scroll;
    }

    private void addButton(LinearLayout layout, String label, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(l);
        layout.addView(b);
    }

    private void updateEngineLabel() {
        engineLabel.setText("Compréhension : " + engine.interpreter().name()
                + (modelPrefs.getBoolean("strict", false) ? " · confirmation stricte" : ""));
    }

    private void showJournal() {
        List<EngineJournal.Entry> entries = engine.journal().entries();
        StringBuilder sb = new StringBuilder();
        for (int i = entries.size() - 1; i >= 0 && i >= entries.size() - 60; i--) {
            sb.append(entries.get(i)).append('\n');
        }
        TextView text = new TextView(this);
        text.setText(sb.length() == 0 ? "Journal vide." : sb.toString());
        text.setTextSize(12);
        text.setPadding(32, 16, 32, 16);
        text.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this)
                .setTitle("Journal (local, plus récent en haut)")
                .setView(scroll)
                .setPositiveButton("Fermer", null)
                .setNeutralButton("Vider", (d, w) -> engine.journal().clear())
                .show();
    }

    private void configureModel() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(32, 8, 32, 0);
        CheckBox enabled = new CheckBox(this);
        enabled.setText("Utiliser un modèle IA pour les demandes libres");
        enabled.setChecked(modelPrefs.getBoolean("enabled", false));
        f.addView(enabled);
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("http://192.168.1.20:11434/v1");
        url.setText(modelPrefs.getString("url", ""));
        f.addView(url);
        EditText model = new EditText(this);
        model.setSingleLine(true);
        model.setHint(DEFAULT_MODEL);
        model.setText(modelPrefs.getString("model", DEFAULT_MODEL));
        f.addView(model);
        EditText key = new EditText(this);
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setHint("Clé (facultative, vide pour Ollama local)");
        key.setText(modelPrefs.getString("key", ""));
        f.addView(key);
        CheckBox jsonMode = new CheckBox(this);
        jsonMode.setText("Forcer la sortie JSON (décocher si le serveur la refuse)");
        jsonMode.setChecked(modelPrefs.getBoolean("json_mode", true));
        f.addView(jsonMode);
        CheckBox conversation = new CheckBox(this);
        conversation.setText("Autoriser les réponses libres (sans action)");
        conversation.setChecked(modelPrefs.getBoolean("conversation", true));
        f.addView(conversation);
        CheckBox strict = new CheckBox(this);
        strict.setText("Confirmation stricte : demander mon accord pour tout sauf la lecture");
        strict.setChecked(modelPrefs.getBoolean("strict", false));
        f.addView(strict);

        new AlertDialog.Builder(this)
                .setTitle("Modèle de compréhension")
                .setMessage("Tout serveur compatible OpenAI convient : Ollama ou LM Studio sur le PC (Qwen…), "
                        + "llama.cpp, ou un service distant HTTPS. Changer de modèle ne change pas les actions "
                        + "ni les règles de confirmation. HTTP n'est accepté que sur le réseau local.")
                .setView(f)
                .setNegativeButton("Annuler", null)
                .setNeutralButton("Tester", (d, w) -> {
                    save(enabled, url, model, key, jsonMode, conversation, strict);
                    submitUtterance("j'ai besoin de me concentrer pendant vingt minutes", Origin.TEXTE_LOCAL);
                })
                .setPositiveButton("Enregistrer", (d, w) -> save(enabled, url, model, key, jsonMode, conversation, strict))
                .show();
    }

    private void save(CheckBox enabled, EditText url, EditText model, EditText key,
                      CheckBox jsonMode, CheckBox conversation, CheckBox strict) {
        String u = url.getText().toString().trim();
        String m = model.getText().toString().trim();
        boolean on = enabled.isChecked();
        if (on) {
            try {
                new OpenAiCompatibleModel(u, m.isEmpty() ? DEFAULT_MODEL : m, "", 1000, true);
            } catch (IllegalArgumentException e) {
                status.setText("Modèle non enregistré : " + e.getMessage());
                return;
            }
        }
        modelPrefs.edit()
                .putBoolean("enabled", on)
                .putString("url", u)
                .putString("model", m.isEmpty() ? DEFAULT_MODEL : m)
                .putString("key", key.getText().toString().trim())
                .putBoolean("json_mode", jsonMode.isChecked())
                .putBoolean("conversation", conversation.isChecked())
                .putBoolean("strict", strict.isChecked())
                .apply();
        engine.setInterpreter(buildInterpreter());
        engine.setPolicy(policy());
        updateEngineLabel();
        status.setText("Compréhension : " + engine.interpreter().name() + ".");
    }

    // ------------------------------------------------------------------ relais distant

    private void configureRelay() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(32, 8, 32, 0);
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("https://adresse-du-relais");
        url.setText(relayPrefs.getString("url", ""));
        fields.addView(url);
        EditText token = new EditText(this);
        token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint("Jeton secret de l'appareil");
        token.setText(relayPrefs.getString("device_token", ""));
        fields.addView(token);
        new AlertDialog.Builder(this)
                .setTitle("Connexion au relais A21")
                .setMessage("Ces informations seront conservées dans le stockage privé de l'application. Utilise uniquement une adresse HTTPS.")
                .setView(fields)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer", (dialog, which) -> {
                    String endpoint = url.getText().toString().trim();
                    String secret = token.getText().toString().trim();
                    if (!endpoint.startsWith("https://") || secret.isEmpty()) {
                        status.setText("Adresse HTTPS et jeton obligatoires.");
                        return;
                    }
                    relayPrefs.edit().putString("url", endpoint)
                            .putString("device_token", secret).apply();
                    status.setText("Configuration du relais enregistrée sur ce téléphone.");
                }).show();
    }

    private void pollRelay() {
        String endpoint = relayPrefs.getString("url", "");
        String secret = relayPrefs.getString("device_token", "");
        if (endpoint.isEmpty() || secret.isEmpty()) {
            status.setText("Configure d'abord le relais A21.");
            configureRelay();
            return;
        }
        status.setText("Vérification du relais…");
        worker.execute(() -> {
            A21RelayClient client;
            JSONObject command;
            try {
                client = new A21RelayClient(endpoint, secret);
                command = client.poll().optJSONObject("command");
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Relais indisponible : " + e.getMessage()));
                return;
            }
            if (command == null) {
                runOnUiThread(() -> status.setText("Relais joignable : aucune commande en attente."));
                return;
            }
            RemoteCommandPolicy.ValidatedCommand validated;
            try {
                validated = RemoteCommandPolicy.validate(command.toString(), System.currentTimeMillis());
            } catch (Exception e) {
                String id = command.optString("id", "");
                if (id.length() == 36) reportRemoteResult(client, id, "rejected", "Commande refusée : " + e.getMessage());
                runOnUiThread(() -> status.setText("Commande du relais refusée : " + e.getMessage()));
                return;
            }
            ActionRequest request = RelayCommandMapper.toRequest(validated.action);
            if (request == null) {
                List<String> titles = new ArrayList<>();
                for (ActionSpec s : engine.registry().all()) titles.add(s.title);
                reportRemoteResult(client, validated.id, "completed", "Actions : " + String.join(", ", titles) + ".");
                runOnUiThread(() -> status.setText("Liste des capacités envoyée au relais."));
                return;
            }
            EngineResponse r = engine.submit(request, Origin.RELAIS_DISTANT, validated.expiresAt);
            if (r.action != null && r.status == EngineResponse.Status.CONFIRMATION_DEMANDEE) {
                relayTickets.put(r.action.id, new RelayTicket(client, validated.id));
            } else {
                reportRemoteResult(client, validated.id, relayStatus(r), r.display);
            }
            runOnUiThread(() -> render(r));
        });
    }

    private void reportToRelayIfNeeded(String preparedId, EngineResponse r) {
        if (r.status == EngineResponse.Status.CONFIRMATION_DEMANDEE) return;
        RelayTicket t = relayTickets.remove(preparedId);
        if (t != null) worker.execute(() -> reportRemoteResult(t.client, t.commandId, relayStatus(r), r.display));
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
            runOnUiThread(() -> status.setText("Action traitée localement, mais résultat non transmis au relais."));
        }
    }

    // ------------------------------------------------------------------ mémoire

    private void initializeMemory() {
        try {
            if (!Python.isStarted()) {
                Python.start(new AndroidPlatform(getApplicationContext()));
            }
            PyObject bridge = Python.getInstance().getModule("a21_memory_bridge");
            String home = getFilesDir().getAbsolutePath() + "/memoryaicm";
            String result = bridge.callAttr("initialize", home).toString();
            memoryBridge = bridge;
            memoryStore = new PythonMemoryStore(bridge);
            runOnUiThread(() -> memoryStatus.setText("Mémoire locale active. " + statusSummary(result)));
        } catch (Exception e) {
            memoryStore = null;
            runOnUiThread(() -> memoryStatus.setText("Mémoire indisponible : " + e.getMessage()));
        }
    }

    private String statusSummary(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            return obj.optInt("facts_active", 0) + " souvenir(s) actif(s).";
        } catch (Exception e) {
            return "Prête.";
        }
    }

    private void refreshMemoryStatus() {
        worker.execute(() -> {
            try {
                PyObject bridge = memoryBridge;
                if (bridge == null) {
                    runOnUiThread(() -> memoryStatus.setText("La mémoire n'est pas encore prête."));
                    return;
                }
                String summary = statusSummary(bridge.callAttr("status").toString());
                runOnUiThread(() -> memoryStatus.setText("Mémoire locale active. " + summary));
            } catch (Exception e) {
                runOnUiThread(() -> memoryStatus.setText("Erreur mémoire : " + e.getMessage()));
            }
        });
    }

    // ------------------------------------------------------------------ voix

    private void startVoiceInput() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT,
                confirmDialog != null && confirmDialog.isShowing() ? "Oui ou non ?" : "Dis ta demande");
        try {
            startActivityForResult(intent, SPEECH_REQUEST);
        } catch (Exception e) {
            status.setText("Reconnaissance vocale indisponible sur cet appareil.");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SPEECH_REQUEST && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) submitUtterance(results.get(0), Origin.VOIX_LOCALE);
        }
    }

    @Override protected void onDestroy() {
        worker.execute(() -> {
            try {
                PyObject bridge = memoryBridge;
                if (bridge != null) bridge.callAttr("close");
            } catch (Exception ignored) { }
        });
        worker.shutdown();
        if (confirmDialog != null) confirmDialog.dismiss();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
