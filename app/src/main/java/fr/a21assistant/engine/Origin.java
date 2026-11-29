package fr.a21assistant.engine;

/** D'où vient la demande. Une demande distante est toujours traitée plus prudemment. */
public enum Origin {
    VOIX_LOCALE,
    TEXTE_LOCAL,
    RELAIS_DISTANT
}
