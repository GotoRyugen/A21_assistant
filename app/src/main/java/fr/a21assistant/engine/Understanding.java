package fr.a21assistant.engine;

/** Ce qu'un interpréteur a compris d'une phrase. */
public final class Understanding {
    public enum Kind {
        /** Une action du catalogue a été reconnue. */
        ACTION,
        /** L'interpréteur a besoin d'une précision. */
        CLARIFICATION,
        /** Réponse conversationnelle, aucune action. */
        REPONSE,
        /** Rien de reconnu. */
        INCONNU
    }

    public final Kind kind;
    public final ActionRequest request;
    public final String text;
    public final String interpreter;

    private Understanding(Kind kind, ActionRequest request, String text, String interpreter) {
        this.kind = kind;
        this.request = request;
        this.text = text;
        this.interpreter = interpreter;
    }

    public static Understanding action(ActionRequest r) { return new Understanding(Kind.ACTION, r, null, r.interpreter); }
    public static Understanding clarification(String q, String by) { return new Understanding(Kind.CLARIFICATION, null, q, by); }
    public static Understanding reponse(String t, String by) { return new Understanding(Kind.REPONSE, null, t, by); }
    public static Understanding inconnu(String by) { return new Understanding(Kind.INCONNU, null, null, by); }
}
