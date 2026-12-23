package fr.a21assistant.devices;

/**
 * Trame des lunettes HeyCyan : bc | commande | longueur (2 octets, faible en premier) | contrôle (2) | données.
 * Java pur : testé sur une JVM normale.
 *
 * Le SDK du fabricant lit les réponses longues. Il ne sait pas lire une réponse d'un seul octet,
 * que les M02S (logiciel A02S_1.00.37) renvoient à certaines demandes : cette classe la reconnaît.
 */
public final class HeyCyanFrame {
    public static final int START = 0xBC;
    /** Commande « contrôle des lunettes » : photo, vidéo, audio, compte des médias. */
    public static final int GLASSES_CONTROL = 0x41;
    private static final int HEADER = 6;

    private HeyCyanFrame() {
    }

    /**
     * Le code d'une réponse courte à {@code command} : une trame dont les données tiennent sur
     * un octet. Rend cet octet, ou -1 si la trame n'est pas une réponse courte à cette commande.
     */
    public static int shortReply(byte[] frame, int command) {
        if (frame == null || frame.length != HEADER + 1) return -1;
        if ((frame[0] & 0xFF) != START || (frame[1] & 0xFF) != command) return -1;
        int length = (frame[2] & 0xFF) | ((frame[3] & 0xFF) << 8);
        return length == 1 ? frame[HEADER] & 0xFF : -1;
    }
}
