package fr.a21assistant.engine;

import java.util.LinkedHashMap;
import java.util.Map;

/** Compare une compréhension au résultat attendu, après validation des paramètres. */
final class CorpusCheck {
    /** @return null si correct, sinon l'explication de l'écart. */
    static String check(ComprehensionCorpus.Case c, Understanding u, ActionRegistry reg) {
        if (c.expectsNothing()) {
            return u.kind == Understanding.Kind.ACTION ? "aucune action attendue, obtenu " + u.request : null;
        }
        if (u.kind != Understanding.Kind.ACTION) return "attendu " + c.action + ", obtenu " + u.kind;
        if (!u.request.actionId.equals(c.action)) return "attendu " + c.action + ", obtenu " + u.request.actionId;
        ActionSpec spec = reg.spec(c.action);
        Map<String, String> got = new LinkedHashMap<>();
        for (ParamSpec p : spec.params) {
            try {
                String v = p.validate(u.request.params.get(p.name));
                if (v != null) got.put(p.name, v);
            } catch (ValidationException e) {
                if (c.params.containsKey(p.name)) return "paramètre " + p.name + " invalide : " + e.getMessage();
            }
        }
        for (Map.Entry<String, String> e : c.params.entrySet()) {
            String g = got.get(e.getKey());
            if (g == null || !Text.normalize(g).trim().equals(Text.normalize(e.getValue()).trim())) {
                return "paramètre " + e.getKey() + " attendu « " + e.getValue() + " », obtenu « " + g + " »";
            }
        }
        return null;
    }

    private CorpusCheck() { }
}
