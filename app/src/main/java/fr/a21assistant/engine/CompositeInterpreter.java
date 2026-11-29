package fr.a21assistant.engine;

/**
 * Règles d'abord (instantané, hors ligne, certain), modèle ensuite pour tout le reste.
 * Si le modèle est injoignable, l'assistant continue de fonctionner avec les règles.
 */
public final class CompositeInterpreter implements IntentInterpreter {
    private final IntentInterpreter rules;
    private final IntentInterpreter model;

    public CompositeInterpreter(IntentInterpreter rules, IntentInterpreter model) {
        this.rules = rules;
        this.model = model;
    }

    @Override public String name() {
        return model == null ? rules.name() : rules.name() + " + " + model.name();
    }

    @Override public Understanding interpret(String utterance, ActionRegistry catalogue) throws Exception {
        Understanding r = rules.interpret(utterance, catalogue);
        if (r.kind == Understanding.Kind.ACTION || model == null) return r;
        try {
            return model.interpret(utterance, catalogue);
        } catch (Exception e) {
            return Understanding.clarification("Le modèle IA est injoignable (" + e.getMessage()
                    + "). Les commandes simples restent disponibles : dis « aide ».", rules.name());
        }
    }
}
