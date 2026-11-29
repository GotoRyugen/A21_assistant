package fr.a21assistant.engine;

/**
 * Abstraction minimale d'un modèle de langage. Qwen, Llama, Mistral, un modèle
 * distant plus puissant… ne sont que des implémentations de cette interface.
 */
public interface LanguageModel {
    /** Nom lisible (ex. « qwen2.5:3b-instruct »). */
    String name();

    /**
     * Complète une conversation système + utilisateur.
     * @param jsonOnly demande au serveur de forcer une sortie JSON si possible.
     */
    String complete(String system, String user, boolean jsonOnly) throws Exception;
}
