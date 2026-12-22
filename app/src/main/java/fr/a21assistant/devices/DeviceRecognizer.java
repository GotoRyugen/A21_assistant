package fr.a21assistant.devices;

import java.util.Locale;

/**
 * Reconnaît le genre d'un appareil Bluetooth d'après ce qu'il annonce.
 * Java pur (rien d'Android) : testé sur une JVM normale.
 *
 * Ce n'est qu'une supposition affichée à l'écran : c'est toujours l'utilisateur
 * qui désigne sa montre et ses lunettes.
 */
public final class DeviceRecognizer {
    /** Service 16 bits des montres pilotées par Da Fit (protocole Moyoung). */
    public static final int MOYOUNG_SERVICE = 0xFEEA;

    /** Débuts de noms connus : « ZL54CJ » (Da Fit) et « BT12 » (GloryFit Pro), les montres d'origine du projet. */
    private static final String[] WATCH_NAMES = {"ZL54", "BT12"};
    /** Les lunettes HeyCyan d'origine du projet s'annoncent « M02S_xxxx ». */
    private static final String[] GLASSES_NAMES = {"M02S"};

    private DeviceRecognizer() { }

    public static DeviceKind kind(String name, int[] services16) {
        if (services16 != null) {
            for (int s : services16) if (s == MOYOUNG_SERVICE) return DeviceKind.WATCH;
        }
        String n = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
        for (String p : GLASSES_NAMES) if (n.startsWith(p)) return DeviceKind.GLASSES;
        for (String p : WATCH_NAMES) if (n.startsWith(p)) return DeviceKind.WATCH;
        return DeviceKind.OTHER;
    }

    /**
     * Réduit un UUID Bluetooth à ses 16 bits quand il est bâti sur l'UUID de base
     * (0000xxxx-0000-1000-8000-00805f9b34fb) ; -1 sinon.
     */
    public static int short16(long mostSigBits, long leastSigBits) {
        if (leastSigBits != 0x800000805F9B34FBL) return -1;
        if ((mostSigBits & 0xFFFF0000FFFFFFFFL) != 0x0000000000001000L) return -1;
        return (int) ((mostSigBits >>> 32) & 0xFFFF);
    }

    /** « 0xFEEA » pour un UUID court, l'UUID complet sinon. */
    public static String label(java.util.UUID uuid) {
        int s = short16(uuid.getMostSignificantBits(), uuid.getLeastSignificantBits());
        return s < 0 ? uuid.toString() : String.format(Locale.ROOT, "0x%04X", s);
    }
}
