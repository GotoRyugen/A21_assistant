package fr.a21assistant.engine;

/**
 * Niveau de risque d'une action. Il est déclaré par l'action elle-même,
 * jamais par l'interpréteur (règles ou modèle IA) : un modèle ne peut donc pas
 * « baisser » le risque d'une demande pour éviter la confirmation.
 */
public enum RiskLevel {
    /** Lit ou affiche une information, ne change rien. */
    LECTURE,
    /** Ouvre un écran ou une application ; l'utilisateur garde la main. */
    OUVERTURE,
    /** Modifie des données locales (souvenir, alarme…). */
    MODIFICATION,
    /** Efface des données. */
    SUPPRESSION,
    /** Contacte l'extérieur (appel, message…). */
    COMMUNICATION
}
