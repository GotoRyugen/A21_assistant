package fr.a21assistant.engine;

/**
 * Décide si une action préparée doit être confirmée par l'utilisateur.
 * La décision dépend du risque déclaré par l'action, de l'origine et de la
 * fiabilité de la compréhension — jamais d'un champ fourni par le modèle.
 */
public final class ConfirmationPolicy {
    private final boolean strict;
    private final double modelConfidenceThreshold;

    private ConfirmationPolicy(boolean strict, double threshold) {
        this.strict = strict;
        this.modelConfidenceThreshold = threshold;
    }

    /** Ouvertures et modifications explicites (règles locales) sans confirmation ; le reste confirmé. */
    public static ConfirmationPolicy standard() { return new ConfirmationPolicy(false, 0.85); }

    /** Tout ce qui n'est pas une simple lecture est confirmé. */
    public static ConfirmationPolicy strict() { return new ConfirmationPolicy(true, 1.01); }

    public boolean isStrict() { return strict; }

    public boolean requiresConfirmation(ActionSpec spec, ActionRequest request, Origin origin) {
        if (spec.risk == RiskLevel.LECTURE) return false;
        if (strict) return true;
        if (origin == Origin.RELAIS_DISTANT) return true;
        switch (spec.risk) {
            case SUPPRESSION:
            case COMMUNICATION:
                return true;
            case MODIFICATION:
                // Seule une commande explicite reconnue par les règles locales passe sans confirmation.
                return request.confidence < 1.0;
            case OUVERTURE:
            default:
                return request.confidence < modelConfidenceThreshold;
        }
    }
}
