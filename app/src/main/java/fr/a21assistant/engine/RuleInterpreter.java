package fr.a21assistant.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Interpréteur déterministe à base de règles. Rapide, hors ligne, prévisible :
 * il traite les commandes explicites ; le reste est laissé au modèle.
 */
public final class RuleInterpreter implements IntentInterpreter {
    /** Une règle reçoit la phrase originale et sa forme normalisée (même longueur). */
    public interface Rule {
        ActionRequest match(String original, String normalized);
    }

    private final List<Rule> rules = new ArrayList<>();

    public RuleInterpreter add(Rule r) {
        rules.add(r);
        return this;
    }

    @Override public String name() { return "règles"; }

    @Override public Understanding interpret(String utterance, ActionRegistry catalogue) {
        String original = utterance.trim();
        String normalized = Text.normalize(original);
        for (Rule r : rules) {
            ActionRequest req = r.match(original, normalized);
            if (req != null && catalogue.spec(req.actionId) != null) return Understanding.action(req);
        }
        return Understanding.inconnu(name());
    }
}
