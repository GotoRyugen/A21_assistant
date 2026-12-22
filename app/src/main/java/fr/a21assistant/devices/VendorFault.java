package fr.a21assistant.devices;

/**
 * Dit si une erreur vient du SDK des lunettes lui-même.
 *
 * Ce SDK lit certaines réponses sans vérifier leur longueur : une réponse plus courte que
 * prévu lève une erreur dans son propre code, sur le fil de l'écran, et arrêtait toute l'appli.
 * Une erreur est « du SDK » quand la première ligne de sa trace qui n'appartient pas à
 * Android ou à Java est dans le code du fabricant. Une erreur levée dans le code d'A21,
 * même appelé par le SDK, n'en est pas une : elle doit rester visible.
 */
public final class VendorFault {
    /** Le paquet Java du SDK des lunettes. */
    public static final String VENDOR_PACKAGE = "com.oudmon.";

    private static final String[] PLATFORM = {
            "java.", "javax.", "android.", "dalvik.", "libcore.", "sun.", "kotlin.", "com.android.internal."
    };

    private VendorFault() {
    }

    public static boolean fromVendor(Throwable error) {
        if (error == null) return false;
        StackTraceElement[] trace = error.getStackTrace();
        if (trace == null) return false;
        for (StackTraceElement frame : trace) {
            String owner = frame.getClassName();
            if (isPlatform(owner)) continue;
            return owner.startsWith(VENDOR_PACKAGE);
        }
        return false;
    }

    /** Une ligne courte pour le journal : type de l'erreur, message, endroit dans le SDK. */
    public static String describe(Throwable error) {
        if (error == null) return "erreur inconnue";
        StringBuilder sb = new StringBuilder(error.getClass().getSimpleName());
        if (error.getMessage() != null) sb.append(" : ").append(error.getMessage());
        StackTraceElement[] trace = error.getStackTrace();
        if (trace != null) {
            for (StackTraceElement frame : trace) {
                String owner = frame.getClassName();
                if (!owner.startsWith(VENDOR_PACKAGE)) continue;
                sb.append(" dans ").append(owner.substring(owner.lastIndexOf('.') + 1))
                        .append('.').append(frame.getMethodName());
                break;
            }
        }
        return sb.toString();
    }

    private static boolean isPlatform(String owner) {
        for (String prefix : PLATFORM) {
            if (owner.startsWith(prefix)) return true;
        }
        return false;
    }
}
