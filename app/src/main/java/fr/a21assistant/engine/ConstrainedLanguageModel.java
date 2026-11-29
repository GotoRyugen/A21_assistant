package fr.a21assistant.engine;

/**
 * Modèle capable de suivre une grammaire GBNF : sa sortie est alors forcément
 * un JSON valide du catalogue. Indispensable pour un petit modèle embarqué.
 */
public interface ConstrainedLanguageModel extends LanguageModel {
    String complete(String system, String user, String gbnfGrammar) throws Exception;
}
