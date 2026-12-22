package fr.a21assistant.devices;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Trame du protocole GloryFit Pro : montres à puce Actions ATS3085L, dont le modèle
 * interne s'annonce « lark » (l'OUKITEL BT12 en fait partie). Java pur : testé sur une JVM normale.
 *
 * Format décrit par le projet Gadgetbridge (demande de fusion n° 6401) :
 *
 *   01 | commande | mode | champ | longueur | valeur
 *
 *   mode : aa = lire, ab = écrire, ac = rapport envoyé par la montre ;
 *   mode doublé (aa aa, ab ab) = tous les champs de la commande ;
 *   fin d'une réponse en plusieurs paquets : 01 | commande | mode | fd | ou-exclusif.
 *
 * Service des commandes 0x55FF (écriture 0x35F1, notification 0x35F2) ;
 * service des données 0x56FF (écriture 0x34F1, notification 0x34F2).
 *
 * Les numéros de commande ne figurent pas dans ce texte public : cette classe sait
 * découper une trame, pas encore dire ce que chaque commande veut dire.
 */
public final class GloryFitProFrame {
    public static final int START = 0x01;
    public static final int MODE_GET = 0xAA;
    public static final int MODE_SET = 0xAB;
    public static final int MODE_REPORT = 0xAC;
    public static final int FIELD_END = 0xFD;

    /** Un champ d'une trame : son numéro et sa valeur. */
    public static final class Field {
        public final int id;
        private final byte[] value;

        Field(int id, byte[] value) {
            this.id = id;
            this.value = value;
        }

        public byte[] value() { return value.clone(); }
    }

    public final int command;
    public final int mode;
    /** Mode doublé : la trame porte sur tous les champs de la commande. */
    public final boolean allFields;
    /** Paquet de fin d'une réponse en plusieurs paquets. */
    public final boolean end;
    /** Ou-exclusif annoncé par un paquet de fin, -1 sinon. */
    public final int checksum;
    public final List<Field> fields;
    private final byte[] rest;

    private GloryFitProFrame(int command, int mode, boolean allFields, boolean end, int checksum,
                             List<Field> fields, byte[] rest) {
        this.command = command;
        this.mode = mode;
        this.allFields = allFields;
        this.end = end;
        this.checksum = checksum;
        this.fields = Collections.unmodifiableList(fields);
        this.rest = rest;
    }

    /** Octets de fin de trame qui n'ont pas pu être découpés en champs. */
    public byte[] rest() { return rest.clone(); }

    /** Rend la trame lue, ou null si ces octets ne commencent pas comme une trame GloryFit Pro. */
    public static GloryFitProFrame parse(byte[] packet) {
        if (packet == null || packet.length < 3 || (packet[0] & 0xFF) != START) return null;
        int command = packet[1] & 0xFF;
        int mode = packet[2] & 0xFF;
        if (mode != MODE_GET && mode != MODE_SET && mode != MODE_REPORT) return null;
        List<Field> fields = new ArrayList<>();
        if (packet.length == 5 && (packet[3] & 0xFF) == FIELD_END) {
            return new GloryFitProFrame(command, mode, false, true, packet[4] & 0xFF, fields, new byte[0]);
        }
        boolean doubled = packet.length >= 4 && packet[3] == packet[2] && mode != MODE_REPORT;
        int i = doubled ? 4 : 3;
        while (i + 2 <= packet.length) {
            int length = packet[i + 1] & 0xFF;
            if (i + 2 + length > packet.length) break;
            fields.add(new Field(packet[i] & 0xFF, Arrays.copyOfRange(packet, i + 2, i + 2 + length)));
            i += 2 + length;
        }
        byte[] rest = i < packet.length ? Arrays.copyOfRange(packet, i, packet.length) : new byte[0];
        return new GloryFitProFrame(command, mode, doubled, false, -1, fields, rest);
    }

    /** Ou-exclusif de tous les octets : c'est le contrôle annoncé par le paquet de fin. */
    public static int xor(byte[] data) {
        int x = 0;
        if (data != null) for (byte b : data) x ^= b & 0xFF;
        return x;
    }

    public static String modeLabel(int mode) {
        switch (mode) {
            case MODE_GET: return "lecture";
            case MODE_SET: return "écriture";
            case MODE_REPORT: return "rapport";
            default: return String.format(Locale.ROOT, "mode 0x%02X", mode);
        }
    }

    /** La trame en clair, pour le journal et l'écran. */
    public String describe() {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "commande 0x%02X · %s", command, modeLabel(mode)));
        if (end) return sb.append(String.format(Locale.ROOT, " · fin de réponse (contrôle 0x%02X)", checksum)).toString();
        if (allFields) sb.append(" · tous les champs");
        for (Field f : fields) {
            sb.append(String.format(Locale.ROOT, " · champ 0x%02X = ", f.id))
                    .append(f.value.length == 0 ? "(vide)" : MoyoungFrame.hex(f.value));
        }
        if (rest.length > 0) sb.append(" · reste ").append(MoyoungFrame.hex(rest));
        return sb.toString();
    }
}
