package fr.a21assistant.engine;

/** Réponse du moteur à une demande, à afficher et/ou prononcer. */
public final class EngineResponse {
    public enum Status {
        /** L'action a été exécutée. */
        EXECUTEE,
        /** L'action est préparée et attend un « oui ». */
        CONFIRMATION_DEMANDEE,
        /** Il manque une information ; une question est posée. */
        PRECISION_DEMANDEE,
        /** L'utilisateur a refusé ou annulé. */
        ANNULEE,
        /** Demande refusée par le moteur (action inconnue, non autorisée, expirée…). */
        REJETEE,
        /** L'action a été tentée mais a échoué. */
        ECHEC,
        /** Rien de reconnu. */
        NON_COMPRISE,
        /** Réponse conversationnelle sans action. */
        REPONSE
    }

    public final Status status;
    public final String display;
    public final String spoken;
    /** Action concernée (préparée, exécutée…) ou null. */
    public final PreparedAction action;

    EngineResponse(Status status, String display, String spoken, PreparedAction action) {
        this.status = status;
        this.display = display;
        this.spoken = spoken == null ? display : spoken;
        this.action = action;
    }

    @Override public String toString() {
        return status + ": " + display;
    }
}
