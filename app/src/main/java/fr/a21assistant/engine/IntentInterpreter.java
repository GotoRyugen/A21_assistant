package fr.a21assistant.engine;

/**
 * Transforme une phrase en demande structurée. C'est le SEUL point qui dépend
 * d'une technologie de compréhension (règles, Qwen, autre modèle) : changer de
 * modèle ne touche ni au catalogue, ni à la politique de confirmation, ni à l'exécution.
 */
public interface IntentInterpreter {
    String name();

    Understanding interpret(String utterance, ActionRegistry catalogue) throws Exception;
}
