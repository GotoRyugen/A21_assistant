package fr.a21assistant.devices;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Les commandes GloryFit Pro qu'A21 sait envoyer à la montre. Java pur : testé sur une JVM normale.
 *
 * Sources, trois projets publics qui se recoupent, tous sur des montres à puce Actions ATS3085L
 * dont le modèle interne s'annonce « lark » (c'est le cas de l'OUKITEL BT12) :
 *   - tcsenpai/ht36 (licence MIT) : trames essayées sur une montre HT36 ;
 *   - kenyob/HT36-Smart-Watch (licence MIT), docs/06 : carte du protocole ;
 *   - rodgon/vwar-trex3 : mêmes trames, essayées sur une DM58.
 * Rien n'est repris de leur code : seules les valeurs des octets viennent de là.
 *
 * Les commandes partent par le service 0x56FF, caractéristique 0x34F1 (écriture sans réponse) ;
 * la montre répond sur 0x34F2.
 *
 *   une commande courte :  01 | groupe | mode | opération | longueur | valeur
 *   mode : aa = lire, ab = écrire, ac = annonce venue de la montre
 *
 *   une commande longue, en morceaux :
 *     01 | groupe | ab ab | numéro du morceau | données
 *     …
 *     01 | groupe | ab ab | fd | ou-exclusif de tous les octets des morceaux
 *
 * Les nombres sont écrits octet fort en premier, les textes en UTF-16 (octet fort en premier).
 *
 * A21 n'envoie jamais les commandes de mise à jour du logiciel de la montre, de remise à zéro
 * ou de changement de nom, de numéro de série ou d'adresse : elles ne sont pas dans cette classe.
 */
public final class GloryFitProCommands {
    public static final int START = 0x01;
    public static final int GET = 0xAA;
    public static final int SET = 0xAB;
    public static final int REPORT = 0xAC;
    public static final int END = 0xFD;

    public static final int TIME = 0xA3;
    public static final int DEVICE = 0xA4;
    public static final int CONTROL = 0xA5;
    public static final int NOTIFICATION = 0xB0;
    public static final int NOTIFICATION_SETTINGS = 0xB2;
    public static final int DAY = 0xC3;
    public static final int HISTORY_INDEX = 0xC5;
    public static final int HISTORY = 0xC6;
    public static final int MUSIC = 0xE2;

    /** Opérations du groupe HISTORY : mesures par minute, sommeil. */
    public static final int OP_MINUTES = 0x01;
    public static final int OP_SLEEP = 0x04;

    /** Opération « batterie » du groupe DEVICE. */
    public static final int OP_BATTERY = 0x16;
    /** Opération « chercher la montre » du groupe CONTROL. */
    public static final int OP_FIND_WATCH = 0x04;

    /** Données par morceau quand la taille de paquet n'a pas été négociée (paquets de 20 octets). */
    public static final int SLICE_DEFAULT = 15;
    public static final int SLICE_MIN = 10;
    public static final int SLICE_MAX = 239;
    /** Les cinq octets d'en-tête d'un morceau : 01, groupe, mode, mode, numéro. */
    public static final int CHUNK_HEADER = 5;

    public static final int APP_MAX = 16;
    public static final int TITLE_MAX = 32;
    /** 120 caractères = 240 octets : la longueur d'un champ tient sur un octet. */
    public static final int BODY_MAX = 120;

    private GloryFitProCommands() {
    }

    /** Demande tous les champs d'un groupe : 01 groupe aa aa. */
    public static byte[] getAll(int group) {
        return bytes(START, group, GET, GET);
    }

    public static byte[] battery() {
        return bytes(START, DEVICE, GET, OP_BATTERY);
    }

    /** Fiche de la montre : adresse, modèle, versions, batterie. */
    public static byte[] deviceInfo() {
        return getAll(DEVICE);
    }

    /** Résumé du jour : pas, calories, distance. */
    public static byte[] daySummary() {
        return getAll(DAY);
    }

    /**
     * Demande à la montre l'index de ses mesures par minute entre deux instants (secondes depuis
     * 1970). À envoyer avant {@link #historyMinutes}, comme le fait l'appli d'origine.
     */
    public static byte[] historyIndex(long startSeconds, long endSeconds) {
        return cat(bytes(START, HISTORY_INDEX, GET, OP_MINUTES, 0x08), be4(startSeconds), be4(endSeconds));
    }

    /**
     * Demande les mesures par minute (pas, fréquence cardiaque, SpO₂, tension…) entre deux instants.
     * La montre range ses mesures par trames numérotées (une par jour sur la BT12) ; la réponse à
     * {@link #historyIndex} dit jusqu'à quel numéro aller.
     */
    public static byte[] historyMinutes(long startSeconds, long endSeconds, int frame) {
        return cat(bytes(START, HISTORY, GET, OP_MINUTES, 0x0A), be4(startSeconds), be4(endSeconds),
                bytes(frame >>> 8, frame));
    }

    /** Demande l'historique de sommeil (phases) entre deux instants. */
    public static byte[] historySleep(long startSeconds, long endSeconds) {
        return cat(bytes(START, HISTORY, GET, OP_SLEEP, 0x08), be4(startSeconds), be4(endSeconds));
    }

    private static byte[] be4(long value) {
        return new byte[]{(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value};
    }

    private static byte[] cat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) length += part.length;
        byte[] out = new byte[length];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    /** Fait sonner ou vibrer la montre ; {@code false} l'arrête. */
    public static byte[] findWatch(boolean start) {
        return bytes(START, CONTROL, SET, OP_FIND_WATCH, 0x01, start ? 1 : 0);
    }

    /**
     * Met la montre à l'heure : l'instant en secondes depuis 1970 (temps universel), puis le
     * fuseau. Octet du fuseau : 0x80 + heures à l'est de Greenwich, heures seules à l'ouest.
     * Les minutes du fuseau suivent telles quelles (deux sources sur trois ; la troisième les
     * écrit en centièmes d'heure — sans effet pour un fuseau à l'heure ronde comme Paris).
     */
    public static byte[] setTime(long epochSeconds, int offsetMinutes) {
        int ahead = Math.abs(offsetMinutes);
        int zone = (offsetMinutes >= 0 ? 0x80 : 0x00) | ((ahead / 60) & 0x7F);
        return bytes(START, TIME, 0x01, 0x04,
                (int) (epochSeconds >>> 24), (int) (epochSeconds >>> 16), (int) (epochSeconds >>> 8), (int) epochSeconds,
                0x10, 0x02, zone, ahead % 60);
    }

    /**
     * Les données qu'un morceau peut porter. {@code attMtu} est la taille de paquet négociée
     * avec le téléphone (23 par défaut) ; {@code watchMax} est la longueur que la montre annonce
     * à la lecture de 0x34F1, ou 0 si elle n'a pas été lue.
     */
    public static int sliceFor(int attMtu, int watchMax) {
        int room = Math.max(attMtu, 23) - 3;
        if (watchMax >= 17 && watchMax < room) room = watchMax;
        return Math.max(SLICE_MIN, Math.min(SLICE_MAX, room - CHUNK_HEADER));
    }

    /** Découpe une commande longue en morceaux, suivis du paquet de fin. */
    public static List<byte[]> chunked(int group, byte[] body, int slice) {
        if (slice < 1) throw new IllegalArgumentException("morceau vide");
        byte[] data = body == null ? new byte[0] : body;
        List<byte[]> frames = new ArrayList<>();
        int offset = 0;
        int index = 0;
        do {
            if (index >= END) throw new IllegalArgumentException("commande trop longue pour ce protocole");
            int end = Math.min(offset + slice, data.length);
            byte[] frame = new byte[CHUNK_HEADER + end - offset];
            frame[0] = (byte) START;
            frame[1] = (byte) group;
            frame[2] = (byte) SET;
            frame[3] = (byte) SET;
            frame[4] = (byte) index;
            System.arraycopy(data, offset, frame, CHUNK_HEADER, end - offset);
            frames.add(frame);
            offset = end;
            index++;
        } while (offset < data.length);
        frames.add(bytes(START, group, SET, SET, END, xor(frames)));
        return frames;
    }

    /** Dit à la montre d'afficher les appels et les notifications : à envoyer avant la première. */
    public static List<byte[]> enableNotifications(boolean calls, boolean apps, int slice) {
        return chunked(NOTIFICATION_SETTINGS, bytes(SET, 0x01, 0x01, calls ? 1 : 0, SET, 0x02, 0x01, apps ? 1 : 0), slice);
    }

    /**
     * Une notification : nom de l'appli, texte, numéro, titre, type, vibration.
     * Les textes trop longs sont coupés (APP_MAX, TITLE_MAX, BODY_MAX caractères).
     */
    public static List<byte[]> notification(String app, String title, String body, int id, int slice) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        field(out, 0x01, utf16(app, APP_MAX));
        field(out, 0x03, utf16(body, BODY_MAX));
        field(out, 0x04, new byte[]{(byte) (Math.abs(id) % 255)});
        field(out, 0x07, utf16(title, TITLE_MAX));
        field(out, 0x08, new byte[]{0x01});
        field(out, 0x09, new byte[]{0x01});
        return chunked(NOTIFICATION, out.toByteArray(), slice);
    }

    /** Un texte en UTF-16, coupé à {@code maxChars} sans casser un caractère double. */
    public static byte[] utf16(String text, int maxChars) {
        String s = text == null ? "" : text;
        if (s.length() > maxChars) {
            int cut = maxChars;
            if (cut > 0 && Character.isHighSurrogate(s.charAt(cut - 1))) cut--;
            s = s.substring(0, cut);
        }
        return s.getBytes(StandardCharsets.UTF_16BE);
    }

    /** Ou-exclusif de tous les octets de tous les morceaux : le contrôle du paquet de fin. */
    public static int xor(List<byte[]> frames) {
        int x = 0;
        for (byte[] frame : frames) {
            for (byte b : frame) x ^= b & 0xFF;
        }
        return x;
    }

    /** Un champ d'une commande longue : ab | numéro | longueur | valeur. Un champ vide n'est pas écrit. */
    private static void field(ByteArrayOutputStream out, int tag, byte[] value) {
        if (value.length == 0) return;
        if (value.length > 255) throw new IllegalArgumentException("champ trop long");
        out.write(SET);
        out.write(tag);
        out.write(value.length);
        out.write(value, 0, value.length);
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }
}
