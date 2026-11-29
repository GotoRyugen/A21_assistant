package fr.a21assistant.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Demande d'action telle que comprise par un interpréteur, avant toute validation. */
public final class ActionRequest {
    public final String actionId;
    public final Map<String, String> params;
    /** Confiance de l'interpréteur, entre 0 et 1. Les règles déterministes valent 1. */
    public final double confidence;
    /** Nom de l'interpréteur (« règles », « modèle:qwen2.5:3b »…). */
    public final String interpreter;

    public ActionRequest(String actionId, Map<String, String> params, double confidence, String interpreter) {
        this.actionId = actionId;
        this.params = Collections.unmodifiableMap(new LinkedHashMap<>(params == null
                ? Collections.<String, String>emptyMap() : params));
        this.confidence = Math.max(0.0, Math.min(1.0, confidence));
        this.interpreter = interpreter;
    }

    public static ActionRequest rule(String actionId, String... keyValues) {
        Map<String, String> p = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) p.put(keyValues[i], keyValues[i + 1]);
        }
        return new ActionRequest(actionId, p, 1.0, "règles");
    }

    public ActionRequest withParam(String name, String value) {
        Map<String, String> p = new LinkedHashMap<>(params);
        p.put(name, value);
        return new ActionRequest(actionId, p, confidence, interpreter);
    }

    @Override public String toString() {
        return actionId + params;
    }
}
