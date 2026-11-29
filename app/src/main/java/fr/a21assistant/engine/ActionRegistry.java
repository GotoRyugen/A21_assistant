package fr.a21assistant.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catalogue des actions autorisées. Une action absente du catalogue ne peut pas être exécutée. */
public final class ActionRegistry {
    private final Map<String, ActionSpec> specs = new LinkedHashMap<>();
    private final Map<String, ActionHandler> handlers = new LinkedHashMap<>();

    public synchronized ActionRegistry register(ActionSpec spec, ActionHandler handler) {
        if (specs.containsKey(spec.id)) throw new IllegalStateException("Action déjà déclarée : " + spec.id);
        specs.put(spec.id, spec);
        handlers.put(spec.id, handler);
        return this;
    }

    public synchronized ActionSpec spec(String id) { return id == null ? null : specs.get(id); }
    public synchronized ActionHandler handler(String id) { return id == null ? null : handlers.get(id); }

    public synchronized List<ActionSpec> all() {
        return Collections.unmodifiableList(new ArrayList<>(specs.values()));
    }

    /** Catalogue textuel compact, destiné au modèle de langage. */
    public synchronized String describeForModel() {
        StringBuilder sb = new StringBuilder();
        for (ActionSpec s : specs.values()) {
            sb.append("- ").append(s.id).append(" : ").append(s.description).append('\n');
            for (ParamSpec p : s.params) sb.append("    paramètre ").append(p.describeForModel()).append('\n');
            if (!s.examples.isEmpty()) {
                sb.append("    exemples : « ").append(String.join(" », « ", s.examples)).append(" »\n");
            }
        }
        return sb.toString();
    }
}
