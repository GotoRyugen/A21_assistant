package fr.a21assistant.engine;

/** Résultat d'exécution d'une action. */
public final class ActionResult {
    public final boolean success;
    /** Texte affiché à l'écran. */
    public final String display;
    /** Texte prononcé (souvent plus court). */
    public final String spoken;

    private ActionResult(boolean success, String display, String spoken) {
        this.success = success;
        this.display = display;
        this.spoken = spoken == null ? display : spoken;
    }

    public static ActionResult ok(String display) { return new ActionResult(true, display, display); }
    public static ActionResult ok(String display, String spoken) { return new ActionResult(true, display, spoken); }
    public static ActionResult failed(String display) { return new ActionResult(false, display, display); }
}
