package fr.a21assistant.devices;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lit les mesures que la montre GloryFit Pro enregistre : mesures par minute (pas, calories,
 * distance, fréquence cardiaque, SpO₂, tension…) et phases de sommeil. Java pur : testé sur une JVM.
 *
 * Format des mesures par minute, d'après les trois projets publics cités dans GloryFitProCommands :
 *
 *   index (2 octets) | début (4 octets, secondes depuis 1970) | enregistrements…
 *   chaque enregistrement : décalage en minutes (2 octets) | masque de champs | champs présents
 *
 * Le masque fait 1 à 4 octets ; l'octet dont le bit de poids fort (0x80) est levé annonce un octet
 * de plus. Les bits 8, 16, 24 sont ces marqueurs, pas des champs. Les autres bits, de 1 à 31,
 * désignent un champ, lu dans l'ordre croissant. La plupart des champs tiennent sur un octet ;
 * quelques-uns sur deux (distance, tension, humeur, VFC, glycémie).
 *
 * Vérifié le 23/12 sur une BT12 : les totaux de pas, de calories et de distance, et les valeurs de
 * fréquence cardiaque, se relisent à la main dans les trames reçues. Le sommeil, le SpO₂, la
 * tension et la VFC n'ont pas encore été vus sur cette montre.
 */
public final class GloryFitProHealth {
    /** Une mesure à un instant donné. -1 = champ absent. */
    public static final class Minute {
        public long epoch;
        public int steps = -1;
        public int calories = -1;
        public int distanceMeters = -1;
        public int heartRate = -1;
        public int heartRateRest = -1;
        public int heartRateMax = -1;
        public int heartRateMin = -1;
        public int spo2 = -1;
        public int systolic = -1;
        public int diastolic = -1;
        public int hrv = -1;
    }

    /** Une phase de sommeil. */
    public static final class Sleep {
        public final long epoch;
        public final int minutes;
        public final int stage;

        Sleep(long epoch, int minutes, int stage) {
            this.epoch = epoch;
            this.minutes = minutes;
            this.stage = stage;
        }

        public String stageLabel() {
            switch (stage) {
                case 1: return "profond";
                case 2: return "léger";
                case 3: return "paradoxal";
                case 4: return "éveillé";
                case 5: return "sieste";
                default: return "phase " + stage;
            }
        }
    }

    /** Champs d'un octet ; les autres bits connus font deux octets. */
    private static boolean oneByte(int bit) {
        switch (bit) {
            case 1: case 2: case 4: case 5: case 6: case 7: case 9: case 10: case 12: case 13:
                return true;
            default:
                return false;
        }
    }

    private GloryFitProHealth() {
    }

    /** Lit les mesures par minute d'une réponse rassemblée. Liste vide si rien n'est lisible. */
    public static List<Minute> decodeMinutes(byte[] body) {
        List<Minute> out = new ArrayList<>();
        if (body == null || body.length < 6) return out;
        long start = u32(body, 2);
        int i = 6;
        while (i + 2 <= body.length) {
            int offset = u16(body, i);
            i += 2;
            long[] mask = readMask(body, i);
            if (mask == null) break;
            i += (int) mask[1];
            if (mask[2] == 1) {
                // Un deuxième masque (champs au-delà du 31e) : on le saute, ces champs ne sont pas lus.
                long[] more = readMask(body, i);
                if (more == null) break;
                i += (int) more[1];
            }
            Minute m = new Minute();
            m.epoch = start + (long) offset * 60;
            int next = readFields(body, i, mask[0], m);
            if (plausible(m.epoch)) out.add(m);
            if (next < 0) break;
            i = next;
        }
        return out;
    }

    /**
     * Lit une mesure que la montre pousse d'elle-même (01 c6 ac 01) : c'est l'enregistrement de la
     * minute en cours, avec son heure propre.
     *
     *   longueur (1 octet) | instant (4 octets) | masque de champs | champs présents
     *
     * Rend null si ces octets ne se lisent pas ainsi.
     */
    public static Minute decodeLive(byte[] body) {
        if (body == null || body.length < 6) return null;
        int length = body[0] & 0xFF;
        if (length < 5 || 1 + length > body.length) return null;
        long[] mask = readMask(body, 5);
        if (mask == null) return null;
        int i = 5 + (int) mask[1];
        if (mask[2] == 1) {
            long[] more = readMask(body, i);
            if (more == null) return null;
            i += (int) more[1];
        }
        Minute m = new Minute();
        m.epoch = u32(body, 1);
        if (!plausible(m.epoch)) return null;
        readFields(body, i, mask[0], m);
        return m;
    }

    /** La fréquence cardiaque d'une mesure : la moyenne ou l'instantanée si elle existe, sinon celle de repos. */
    public static int heartRateOf(Minute m) {
        return m.heartRate > 0 ? m.heartRate : m.heartRateRest > 0 ? m.heartRateRest : -1;
    }

    /**
     * Lit les champs annoncés par le masque à partir de {@code i}. Rend la position qui suit,
     * ou -1 si les octets manquent (ce qui a pu être lu reste dans {@code m}).
     */
    private static int readFields(byte[] body, int i, long mask, Minute m) {
        for (int bit = 1; bit <= 0x1F; bit++) {
            if (bit % 8 == 0) continue;
            if ((mask & (1L << (bit - 1))) == 0) continue;
            int size = bit == 17 ? 2 : oneByte(bit) ? 1 : 2;
            if (i + size > body.length) return -1;
            assign(m, bit, body, i);
            i += size;
        }
        return i;
    }

    private static boolean plausible(long epoch) {
        return epoch >= 1_600_000_000L && epoch < 2_000_000_000L;
    }

    /**
     * Lit les phases de sommeil. Les enregistrements font 7 octets (début, minutes, phase) après
     * un court en-tête ; l'alignement exact variant d'un modèle à l'autre, on retient le départ
     * (0 à 4 octets) qui donne le plus d'enregistrements plausibles.
     */
    public static List<Sleep> decodeSleep(byte[] body) {
        List<Sleep> best = new ArrayList<>();
        if (body == null) return best;
        for (int head = 0; head <= 4; head++) {
            List<Sleep> here = new ArrayList<>();
            for (int i = head; i + 7 <= body.length; i += 7) {
                long epoch = u32(body, i);
                int minutes = u16(body, i + 4);
                int stage = body[i + 6] & 0xFF;
                if (epoch < 1_600_000_000L || epoch >= 2_000_000_000L || minutes > 1440 || stage < 1 || stage > 8) {
                    here.clear();
                    break;
                }
                here.add(new Sleep(epoch, minutes, stage));
            }
            if (here.size() > best.size()) best = here;
        }
        return best;
    }

    /** Un résumé court des mesures par minute, pour le journal. */
    public static String summarize(List<Minute> minutes) {
        if (minutes.isEmpty()) return "aucune mesure sur la période";
        int steps = 0, calories = 0, distance = 0;
        int hrMin = Integer.MAX_VALUE, hrMax = -1, hrLast = -1;
        int spo2Min = Integer.MAX_VALUE, spo2Last = -1;
        for (Minute m : minutes) {
            if (m.steps > 0) steps += m.steps;
            if (m.calories > 0) calories += m.calories;
            if (m.distanceMeters > 0) distance += m.distanceMeters;
            int hr = heartRateOf(m);
            if (hr > 0) {
                hrMin = Math.min(hrMin, hr);
                hrMax = Math.max(hrMax, hr);
                hrLast = hr;
            }
            if (m.spo2 > 0) {
                spo2Min = Math.min(spo2Min, m.spo2);
                spo2Last = m.spo2;
            }
        }
        StringBuilder sb = new StringBuilder(minutes.size() + " mesure(s)");
        if (steps > 0) sb.append(" · ").append(steps).append(" pas");
        if (calories > 0) sb.append(" · ").append(calories).append(" kcal");
        if (distance > 0) sb.append(" · ").append(distance).append(" m");
        if (hrLast > 0) sb.append(String.format(Locale.ROOT, " · cœur %d (de %d à %d)", hrLast, hrMin, hrMax));
        if (spo2Last > 0) sb.append(String.format(Locale.ROOT, " · SpO₂ %d %% (min %d)", spo2Last, spo2Min));
        return sb.toString();
    }

    private static void assign(Minute m, int bit, byte[] body, int i) {
        switch (bit) {
            case 1: m.steps = body[i] & 0xFF; break;
            case 2: m.calories = body[i] & 0xFF; break;
            case 3: m.distanceMeters = u16(body, i); break;
            case 4: m.heartRateRest = body[i] & 0xFF; break;
            case 5: m.heartRateMax = body[i] & 0xFF; break;
            case 6: m.heartRateMin = body[i] & 0xFF; break;
            case 7: m.heartRate = body[i] & 0xFF; break;
            case 9: m.spo2 = body[i] & 0xFF; break;
            case 12: m.heartRate = body[i] & 0xFF; break;
            case 17: m.systolic = body[i] & 0xFF; m.diastolic = body[i + 1] & 0xFF; break;
            case 26: m.hrv = u16(body, i); break;
            default: break; // champ connu mais non surfacé : le pointeur avance quand même
        }
    }

    /** Lit le masque de champs : sa valeur, sa longueur en octets, et s'il annonce un autre masque. */
    private static long[] readMask(byte[] body, int i) {
        if (i >= body.length) return null;
        int b0 = body[i] & 0xFF;
        if (b0 < 0x80) return new long[]{b0, 1, 0};
        if (i + 1 >= body.length) return null;
        int b1 = body[i + 1] & 0xFF;
        if (b1 < 0x80) return new long[]{b0 | (b1 << 8), 2, 0};
        if (i + 2 >= body.length) return null;
        int b2 = body[i + 2] & 0xFF;
        if (b2 < 0x80) return new long[]{b0 | (b1 << 8) | (b2 << 16), 3, 0};
        if (i + 3 >= body.length) return null;
        int b3 = body[i + 3] & 0xFF;
        return new long[]{(b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)) & 0xFFFFFFFFL, 4, b3 >= 0x80 ? 1 : 0};
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
    }

    private static long u32(byte[] b, int i) {
        return ((long) (b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }
}
