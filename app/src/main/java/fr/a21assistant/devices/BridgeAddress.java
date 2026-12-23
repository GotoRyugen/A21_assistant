package fr.a21assistant.devices;

import java.util.Locale;

/**
 * L'adresse du pont d'Echos « par internet » : celle que Tailscale donne au PC sur le réseau privé du
 * propriétaire (https://mon-pc.mon-reseau.ts.net). Par le câble, l'adresse est toujours celle du
 * téléphone lui-même (127.0.0.1) et ne se règle pas.
 *
 * Seul https est accepté : le jeton part dans l'en-tête de chaque requête, il ne voyage pas en clair.
 */
public final class BridgeAddress {
    public static final String LOCAL = "http://127.0.0.1:8791";

    private BridgeAddress() {
    }

    /**
     * Rend l'adresse sous sa forme unique (« https://hôte » ou « https://hôte:port »), une chaîne vide si rien
     * n'a été tapé, ou null si ce qui a été tapé n'est pas acceptable.
     */
    public static String normalize(String typed) {
        String s = typed == null ? "" : typed.trim();
        if (s.isEmpty()) return "";
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://")) return null;                 // jamais en clair hors du téléphone
        if (lower.startsWith("https://")) s = s.substring(8);
        else if (lower.contains("://")) return null;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.isEmpty() || s.length() > 253) return null;
        String host = s;
        String port = "";
        int colon = s.lastIndexOf(':');
        if (colon >= 0) {
            host = s.substring(0, colon);
            port = s.substring(colon + 1);
            if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535) return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        // Un nom d'hôte, rien d'autre : ni chemin, ni identifiants, ni paramètres.
        if (!host.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*")) return null;
        if (host.equals("localhost") || host.equals("127.0.0.1")) return null;   // le câble a déjà son adresse
        return "https://" + host + (port.isEmpty() || port.equals("443") ? "" : ":" + port);
    }

    /** Vrai si cette adresse est celle du téléphone lui-même (le câble). */
    public static boolean isLocal(String base) {
        return LOCAL.equals(base);
    }
}
