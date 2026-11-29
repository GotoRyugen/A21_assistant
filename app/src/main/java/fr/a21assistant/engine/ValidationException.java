package fr.a21assistant.engine;

/** Paramètre absent ou invalide. Le message est une question/explication lisible par l'utilisateur. */
public class ValidationException extends Exception {
    private final String paramName;

    public ValidationException(String paramName, String message) {
        super(message);
        this.paramName = paramName;
    }

    /** Nom du paramètre en cause, ou null si l'erreur ne porte pas sur un paramètre précis. */
    public String paramName() {
        return paramName;
    }
}
