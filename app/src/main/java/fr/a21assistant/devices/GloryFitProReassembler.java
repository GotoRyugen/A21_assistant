package fr.a21assistant.devices;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Rassemble les réponses de la montre GloryFit Pro. Java pur : testé sur une JVM normale.
 *
 * Une réponse courte tient dans un paquet. Une réponse longue arrive en morceaux
 * (01 | groupe | mode mode | numéro | données) puis se termine par
 * 01 | groupe | mode mode | fd | ou-exclusif de tous les octets des morceaux.
 */
public final class GloryFitProReassembler {
    /** Une réponse entière de la montre. */
    public static final class Message {
        public final int group;
        public final int mode;
        /** L'opération d'une réponse courte ; -1 pour une réponse en morceaux. */
        public final int op;
        public final boolean chunked;
        /** Nombre de morceaux rassemblés. */
        public final int chunks;
        /** Le contrôle annoncé par la montre est-il le bon ? null quand il n'y en a pas. */
        public final Boolean checksumOk;
        private final byte[] body;

        Message(int group, int mode, int op, boolean chunked, int chunks, Boolean checksumOk, byte[] body) {
            this.group = group;
            this.mode = mode;
            this.op = op;
            this.chunked = chunked;
            this.chunks = chunks;
            this.checksumOk = checksumOk;
            this.body = body;
        }

        /** Réponse courte : ce qui suit l'opération. Réponse en morceaux : les données rassemblées. */
        public byte[] body() { return body.clone(); }
    }

    private static final class Pending {
        final TreeMap<Integer, byte[]> parts = new TreeMap<>();
        final List<byte[]> frames = new ArrayList<>();
    }

    private final Map<Integer, Pending> pending = new HashMap<>();

    /** Ces octets commencent-ils comme une trame GloryFit Pro ? */
    public static boolean isFrame(byte[] packet) {
        return packet != null && packet.length >= 3 && (packet[0] & 0xFF) == GloryFitProCommands.START;
    }

    /**
     * Ce paquet est-il un morceau (ou la fin) d'une réponse longue ?
     *
     * Deux formes se présentent : le mode doublé (01 | groupe | aa aa | …), utilisé pour la fiche
     * et le résumé du jour ; et les suites de mesures du groupe 0xC6 (01 | c6 | mode | opération | …),
     * où le mode et l'opération diffèrent. Les autres paquets sont des réponses courtes.
     */
    public static boolean isChunk(byte[] packet) {
        if (!isFrame(packet) || packet.length < 5) return false;
        int mode = packet[2] & 0xFF;
        int op = packet[3] & 0xFF;
        if (mode == op && (mode == GloryFitProCommands.GET || mode == GloryFitProCommands.SET || mode == GloryFitProCommands.REPORT)) {
            return true;
        }
        return (packet[1] & 0xFF) == GloryFitProCommands.HISTORY
                && (mode == GloryFitProCommands.GET || mode == GloryFitProCommands.REPORT)
                && op >= 0x01 && op <= 0x04;
    }

    /** Oublie les réponses longues en cours : à appeler quand la liaison se ferme. */
    public void reset() {
        pending.clear();
    }

    /**
     * Donne un paquet reçu. Rend la réponse entière quand elle est complète ; null quand le paquet
     * n'est qu'un morceau de plus, ou qu'il ne ressemble pas à une trame.
     */
    public Message feed(byte[] packet) {
        if (!isFrame(packet)) return null;
        int group = packet[1] & 0xFF;
        int mode = packet[2] & 0xFF;
        if (!isChunk(packet)) {
            int op = packet.length > 3 ? packet[3] & 0xFF : -1;
            byte[] body = packet.length > 4 ? Arrays.copyOfRange(packet, 4, packet.length) : new byte[0];
            return new Message(group, mode, op, false, 0, null, body);
        }
        int op3 = packet[3] & 0xFF;
        // Suite de mesures (0xC6) : la clé et l'opération retenue tiennent compte de l'opération.
        boolean byOp = mode != op3;
        int key = byOp ? (group << 16) | (mode << 8) | op3 : (group << 8) | mode;
        int streamOp = byOp ? op3 : -1;
        // Le sommeil numérote ses morceaux sur deux octets et finit par « fd fd ».
        boolean wide = byOp && op3 == GloryFitProCommands.OP_SLEEP;
        if (wide && packet.length < 6) return null;
        int header = wide ? 6 : 5;
        int index = wide ? ((packet[4] & 0xFF) << 8) | (packet[5] & 0xFF) : packet[4] & 0xFF;
        boolean last = wide ? index == 0xFDFD : index == GloryFitProCommands.END;
        if (!last) {
            Pending p = pending.get(key);
            if (p == null) {
                p = new Pending();
                pending.put(key, p);
            }
            if (!p.parts.containsKey(index)) {
                p.parts.put(index, Arrays.copyOfRange(packet, header, packet.length));
                p.frames.add(packet.clone());
            }
            return null;
        }
        Pending p = pending.remove(key);
        if (p == null) return new Message(group, mode, streamOp, true, 0, null, new byte[0]);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : p.parts.values()) out.write(part, 0, part.length);
        Boolean ok = packet.length > header ? (packet[header] & 0xFF) == GloryFitProCommands.xor(p.frames) : null;
        return new Message(group, mode, streamOp, true, p.parts.size(), ok, out.toByteArray());
    }
}
