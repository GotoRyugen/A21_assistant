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
import fr.a21assistant.engine.LanguageModel;
import fr.a21assistant.engine.MemoryStore;
import fr.a21assistant.engine.ModelInterpreter;
import fr.a21assistant.engine.RuleInterpreter;
import fr.a21assistant.engine.StandardActions;

/**
 * Noyau partagé par les écrans : moteur, mémoire, modèle embarqué, réglages.
 * Aucun serveur : la compréhension se fait par les règles puis par Qwen dans le téléphone.
 */
final class A21Core {
    private static A21Core instance;

    final Context app;
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final SharedPreferences prefs;
    final SharedPreferences relayPrefs;
    final AssistantEngine engine;
    final LocalModelManager localModel;
    private final RuleInterpreter rules;
    private volatile LanguageModel model;
    volatile PyObject memoryBridge;
    volatile MemoryStore memoryStore;
    volatile String memoryInfo = "Mémoire : démarrage…";

    static synchronized A21Core get(Context c) {
        if (instance == null) instance = new A21Core(c.getApplicationContext());
        return instance;
    }

    private A21Core(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("a21_model", Context.MODE_PRIVATE);
        relayPrefs = app.getSharedPreferences("a21_relay", Context.MODE_PRIVATE);
        ActionRegistry registry = new ActionRegistry();
        rules = StandardActions.install(registry, new AndroidDeviceControls(app),
                () -> {
                    MemoryStore m = memoryStore;
                    if (m == null) throw new IllegalStateException("la mémoire démarre encore, réessaie dans un instant");
                    return m;
                },
                this::statusText);
        engine = new AssistantEngine(registry, rules, policy(), System::currentTimeMillis, new EngineJournal(300));
        localModel = new LocalModelManager(app, this, prefs);
        worker.execute(this::initializeMemory);
        localModel.loadInstalled();   // réglage automatique : le modèle installé se charge seul
    }

    /** Branche (ou débranche avec null) le modèle embarqué dans le moteur. */
    void useLocalModel(LanguageModel m) {
        model = m;
        reloadSettings();
    }

    void reloadSettings() {
        LanguageModel m = model;
        IntentInterpreter i = m == null ? rules
                : new CompositeInterpreter(rules, new ModelInterpreter(m, prefs.getBoolean("conversation", true)));
        engine.setInterpreter(i);
        engine.setPolicy(policy());
    }

    boolean modelActive() { return model != null; }

    boolean relayEnabled() { return relayPrefs.getBoolean("enabled", false); }

    private ConfirmationPolicy policy() {
        return prefs.getBoolean("strict", false) ? ConfirmationPolicy.strict() : ConfirmationPolicy.standard();
    }

    /** Pour l'en-tête : « Qwen 2.5 · hors ligne » ou « Commandes locales ». */
    String brainLabel() {
        switch (localModel.state()) {
            case PRET: return localModel.installedLabel() + " · hors ligne";
            case CHARGEMENT: return "Chargement du modèle…";
            case TELECHARGEMENT: return "Installation du modèle " + Math.max(0, localModel.percent()) + " %";
            default: return "Commandes locales";
        }
    }

    String statusText() {
        return "A21 est prêt, sans serveur.\nCompréhension : " + engine.interpreter().name()
                + "\nConfirmation : " + (prefs.getBoolean("strict", false) ? "stricte" : "standard")
                + "\n" + memoryInfo
                + "\nRelais ChatGPT : " + (relayEnabled() ? "activé" : "désactivé")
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
