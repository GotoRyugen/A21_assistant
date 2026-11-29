package fr.a21assistant.engine;

import java.util.Map;

/**
 * Implémentation concrète d'une action. Elle reçoit des paramètres déjà validés
 * par {@link ParamSpec}. Elle ne décide jamais elle-même s'il faut confirmer.
 */
public interface ActionHandler {
    /** Phrase claire décrivant ce qui va être fait, ex. « ouvrir les réglages Wi-Fi ». */
    String describe(Map<String, String> params);

    /** Exécute l'action. Une exception est traduite en échec par le moteur. */
    ActionResult execute(Map<String, String> params) throws Exception;
}
