package fr.a21assistant;

import fr.a21assistant.engine.ActionRequest;
import fr.a21assistant.engine.StandardActions;

/** Traduit le contrat du relais (enveloppe v1) en demande du moteur : un seul chemin d'exécution. */
final class RelayCommandMapper {
    private RelayCommandMapper() { }

    /** @return la demande, ou null pour LIST_CAPABILITIES (réponse directe, sans action). */
    static ActionRequest toRequest(RemoteCommandPolicy.Action action) {
        switch (action) {
            case STATUS: return relay(StandardActions.ETAT);
            case OPEN_WIFI: return relay(StandardActions.OUVRIR_REGLAGE, "reglage", "wifi");
            case OPEN_BLUETOOTH: return relay(StandardActions.OUVRIR_REGLAGE, "reglage", "bluetooth");
            case OPEN_BATTERY: return relay(StandardActions.OUVRIR_REGLAGE, "reglage", "batterie");
            case OPEN_APPLICATIONS: return relay(StandardActions.OUVRIR_REGLAGE, "reglage", "applications");
            case OPEN_SETTINGS: return relay(StandardActions.OUVRIR_REGLAGE, "reglage", "parametres");
            case LIST_CAPABILITIES:
            default:
                return null;
        }
    }

    private static ActionRequest relay(String id, String... kv) {
        ActionRequest r = ActionRequest.rule(id, kv);
        return new ActionRequest(r.actionId, r.params, 1.0, "relais");
    }
}
