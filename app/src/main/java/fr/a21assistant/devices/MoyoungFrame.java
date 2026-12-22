package fr.a21assistant.devices;

import java.util.Arrays;
import java.util.Locale;

/**
 * Trame du protocole Moyoung (montres Da Fit), version 2.
 * Java pur : testé sur une JVM normale.
 *
 * Format publié par le projet Gadgetbridge
 * (https://gadgetbridge.org/internals/specifics/moyoung-protocol/) :
 *
 *   fe ea | taille, octet haut + 32 | taille, octet bas | commande | données
 *
 * La taille compte toute la trame : une commande sans données fait 5 octets.
 * Exemple publié : fe ea 20 0a 31 68 a3 10 03 08.
 *
 * Cette version de l'appli ne fait que lire : elle n'écrit aucune trame vers la montre.
 */
public final class MoyoungFrame {
    public enum Version { V1, V2, UNKNOWN }

    private static final int HEADER = 5;
    /** Au-delà, l'octet haut ne tient plus : 0x20 + (taille >> 8) doit rester un octet. */
    private static final int MAX_SIZE = 0x0FFF;

    public final int command;
    private final byte[] payload;

    private MoyoungFrame(int command, byte[] payload) {
        this.command = command;
        this.payload = payload;
    }

    public byte[] payload() { return payload.clone(); }

    /**
     * La version se lit dans le nom du fabricant annoncé par la montre :
     * « MOYOUNG-V2 » pour la version 2, « MOYOUNG » pour l'ancienne.
     */
    public static Version versionFromManufacturer(String manufacturer) {
        String m = manufacturer == null ? "" : manufacturer.trim().toUpperCase(Locale.ROOT);
        if (m.startsWith("MOYOUNG-V2")) return Version.V2;
        if (m.startsWith("MOYOUNG")) return Version.V1;
        return Version.UNKNOWN;
    }

    public static byte[] encodeV2(int command, byte[] data) {
        byte[] d = data == null ? new byte[0] : data;
        int size = HEADER + d.length;
        if (command < 0 || command > 0xFF) throw new IllegalArgumentException("Commande hors d'un octet : " + command);
        if (size > MAX_SIZE) throw new IllegalArgumentException("Trame trop longue : " + size + " octets");
        byte[] out = new byte[size];
        out[0] = (byte) 0xFE;
        out[1] = (byte) 0xEA;
        out[2] = (byte) (0x20 + (size >> 8));
        out[3] = (byte) (size & 0xFF);
        out[4] = (byte) command;
        System.arraycopy(d, 0, out, HEADER, d.length);
        return out;
    }

    /** Rend la trame lue, ou null si ces octets ne sont pas une trame V2 entière. */
    public static MoyoungFrame decodeV2(byte[] packet) {
        if (packet == null || packet.length < HEADER) return null;
        if ((packet[0] & 0xFF) != 0xFE || (packet[1] & 0xFF) != 0xEA) return null;
        int high = (packet[2] & 0xFF) - 0x20;
        if (high < 0 || high > (MAX_SIZE >> 8)) return null;
        int size = (high << 8) | (packet[3] & 0xFF);
        if (size != packet.length) return null;
        return new MoyoungFrame(packet[4] & 0xFF, Arrays.copyOfRange(packet, HEADER, packet.length));
    }

    public static String hex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.ROOT, "%02x", bytes[i] & 0xFF));
        }
        return sb.toString();
    }
}
