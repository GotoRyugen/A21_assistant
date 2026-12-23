package fr.a21assistant.devices;

/**
 * La ligne d'état d'un appareil, telle que la notification de liaison l'affiche :
 * « Montre reliée, 95 % », « Lunettes en attente ».
 */
public final class LinkStatus {
    private LinkStatus() {
    }

    /**
     * @param name     « Montre », « Lunettes »
     * @param plural   accord de « reliée » : true pour les lunettes
     * @param battery  pour cent, ou une valeur négative si elle n'est pas encore lue
     */
    public static String line(String name, boolean plural, boolean linked, boolean waiting,
                              boolean connecting, int battery) {
        return name + (!linked && !waiting && connecting ? " : " : " ") + state(plural, linked, waiting, connecting, battery);
    }

    /** L'état seul, sans le nom : « reliée, 95 % », « en attente », « connexion… », « non reliées ». */
    public static String state(boolean plural, boolean linked, boolean waiting, boolean connecting, int battery) {
        String e = plural ? "es" : "e";
        if (linked) return "reli\u00e9" + e + (battery >= 0 && battery <= 100 ? ", " + battery + " %" : "");
        if (waiting) return "en attente";
        if (connecting) return "connexion\u2026";
        return "non reli\u00e9" + e;
    }

    /** Les lignes non vides, séparées par un point médian. */
    public static String join(String first, String second) {
        boolean a = first != null && !first.isEmpty();
        boolean b = second != null && !second.isEmpty();
        if (a && b) return first + " \u00b7 " + second;
        return a ? first : b ? second : "";
    }
}
