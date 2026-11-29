package fr.a21assistant;

import android.content.Context;
import android.content.SharedPreferences;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fr.a21assistant.engine.ActionRegistry;
import fr.a21assistant.engine.AssistantEngine;
import fr.a21assistant.engine.CompositeInterpreter;
import fr.a21assistant.engine.ConfirmationPolicy;
import fr.a21assistant.engine.EngineJournal;
import fr.a21assistant.engine.IntentInterpreter;
import fr.a21assistant.engine.MemoryStore;
import fr.a21assistant.engine.ModelInterpreter;
import fr.a21assistant.engine.OpenAiCompatibleModel;
import fr.a21assistant.engine.RuleInterpreter;
import fr.a21assistant.engine.StandardActions;

/** Noyau partagé par les écrans : moteur, mémoire, réglages. Un seul par application. */
final class A21Core {
    static final String DEFAULT_MODEL = "qwen2.5:3b-instruct";
    private static A21Core instance;

    final Context app;
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final SharedPreferences modelPrefs;
    final SharedPreferences relayPrefs;
    final AssistantEngine engine;
    private final RuleInterpreter rules;
    volatile PyObject memoryBridge;
    volatile MemoryStore memoryStore;
    volatile String memoryInfo = "Mémoire : démarrage…";

    static synchronized A21Core get(Context c) {
        if (instance == null) instance = new A21Core(c.getApplicationContext());
        return instance;
    }

    private A21Core(Context app) {
        this.app = app;
        modelPrefs = app.getSharedPreferences("a21_model", Context.MODE_PRIVATE);
        relayPrefs = app.getSharedPreferences("a21_relay", Context.MODE_PRIVATE);
        ActionRegistry registry = new ActionRegistry();
        rules = StandardActions.install(registry, new AndroidDeviceControls(app),
                () -> {
                    MemoryStore m = memoryStore;
                    if (m == null) throw new IllegalStateException("la mémoire démarre encore, réessaie dans un instant");
                    return m;
                },
                this::statusText);
        engine = new AssistantEngine(registry, buildInterpreter(), policy(), System::currentTimeMillis,
                new EngineJournal(300));
        worker.execute(this::initializeMemory);
    }

    /** Relit les réglages (après un réglage automatique ou manuel). */
    void reloadSettings() {
        engine.setInterpreter(buildInterpreter());
        engine.setPolicy(policy());
    }

    boolean modelEnabled() { return modelPrefs.getBoolean("enabled", false); }
    boolean autoMode() { return modelPrefs.getBoolean("auto", true); }

    private IntentInterpreter buildInterpreter() {
        if (!modelEnabled()) return rules;
        try {
            OpenAiCompatibleModel model = new OpenAiCompatibleModel(
                    modelPrefs.getString("url", ""),
                    modelPrefs.getString("model", DEFAULT_MODEL),
                    modelPrefs.getString("key", ""),
                    60_000,
                    modelPrefs.getBoolean("json_mode", true));
            return new CompositeInterpreter(rules, new ModelInterpreter(model, modelPrefs.getBoolean("conversation", true)));
        } catch (IllegalArgumentException e) {
            return rules;
        }
    }

    private ConfirmationPolicy policy() {
        return modelPrefs.getBoolean("strict", false) ? ConfirmationPolicy.strict() : ConfirmationPolicy.standard();
    }

    /** Description courte pour l'en-tête : « Qwen2.5 3b · Ollama » ou « Commandes locales ». */
    String brainLabel() {
        if (!modelEnabled()) return "Commandes locales";
        String host = modelPrefs.getString("url", "").replaceAll("^https?://", "").replaceAll("[:/].*$", "");
        return modelPrefs.getString("model", DEFAULT_MODEL) + " · " + modelPrefs.getString("kind", "serveur") + " (" + host + ")";
    }

    String statusText() {
        return "A21 est prêt.\nCompréhension : " + engine.interpreter().name()
                + "\nConfirmation : " + (modelPrefs.getBoolean("strict", false) ? "stricte" : "standard")
                + "\n" + memoryInfo
                + "\nActions disponibles : " + engine.registry().all().size() + ".";
    }

    private void initializeMemory() {
        try {
            if (!Python.isStarted()) Python.start(new AndroidPlatform(app));
            PyObject bridge = Python.getInstance().getModule("a21_memory_bridge");
            String result = bridge.callAttr("initialize", app.getFilesDir().getAbsolutePath() + "/memoryaicm").toString();
            memoryBridge = bridge;
            memoryStore = new PythonMemoryStore(bridge);
            memoryInfo = "Mémoire : active, " + facts(result);
        } catch (Exception e) {
            memoryStore = null;
            memoryInfo = "Mémoire indisponible : " + e.getMessage();
        }
    }

    /** À appeler depuis le thread de travail. */
    String refreshMemoryInfo() {
        PyObject bridge = memoryBridge;
        if (bridge == null) return memoryInfo;
        try {
            memoryInfo = "Mémoire : active, " + facts(bridge.callAttr("status").toString());
        } catch (Exception e) {
            memoryInfo = "Erreur mémoire : " + e.getMessage();
        }
        return memoryInfo;
    }

    private static String facts(String json) {
        try {
            return new JSONObject(json).optInt("facts_active", 0) + " souvenir(s).";
        } catch (Exception e) {
            return "prête.";
        }
    }
}
