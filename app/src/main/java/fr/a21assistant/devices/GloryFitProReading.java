package fr.a21assistant.devices;

import java.util.Arrays;
import java.util.Locale;

/**
 * Ce qu'une réponse de la montre GloryFit Pro veut dire. Java pur : testé sur une JVM normale.
 *
 * Seules les réponses recoupées par les sources de GloryFitProCommands sont traduites ;
 * les autres sont rendues telles quelles, en hexadécimal, pour pouvoir être comprises plus tard.
 */
public final class GloryFitProReading {
    /** Ce que la montre fait d'elle-même, quand A21 sait le reconnaître. */
    public enum Event { NONE, FIND_PHONE_START, FIND_PHONE_STOP, CAMERA_SHUTTER, MUSIC_BUTTON }

    /** La ligne à écrire dans le journal. */
    public final String text;
    /** Pourcentage de batterie, -1 si la réponse n'en parle pas. */
    public int battery = -1;
    public Boolean charging;
    public String mac = "";
    public String model = "";
    public String deviceCode = "";
    public String hardware = "";
    public String software = "";
    public String vendor = "";
    public String firmware = "";
    public int steps = -1;
    public int calories = -1;
    public int distanceMeters = -1;
    public Event event = Event.NONE;

    private GloryFitProReading(String text) {
        this.text = text;
    }

    public static GloryFitProReading of(GloryFitProReassembler.Message m) {
        if (m == null) return new GloryFitProReading("réponse vide");
        byte[] body = m.body();
        switch (m.group) {
            case GloryFitProCommands.DEVICE:
                if (m.chunked && m.mode == GloryFitProCommands.GET) return deviceInfo(m, body);
                if (!m.chunked && (m.mode == GloryFitProCommands.REPORT
                        || (m.mode == GloryFitProCommands.GET && m.op == GloryFitProCommands.OP_BATTERY))) {
                    return battery(m, body);
                }
                break;
            case GloryFitProCommands.DAY:
                if (m.chunked && m.mode == GloryFitProCommands.GET) return day(m, body);
                break;
            case GloryFitProCommands.TIME:
                return new GloryFitProReading("la montre a répondu à la mise à l'heure" + tail(m, body));
            case GloryFitProCommands.CONTROL:
                return control(m, body);
            case GloryFitProCommands.MUSIC:
                if (m.mode == GloryFitProCommands.REPORT && m.op == 0x01) return music(m, body);
                break;
            case GloryFitProCommands.NOTIFICATION:
                return new GloryFitProReading("la montre a répondu à la notification" + tail(m, body));
            case GloryFitProCommands.NOTIFICATION_SETTINGS:
                return new GloryFitProReading("la montre a répondu au réglage des notifications" + tail(m, body));
            default:
                break;
        }
        return raw(m, body);
    }

    // ------------------------------------------------------------------ fiche, batterie, journée

    private static GloryFitProReading deviceInfo(GloryFitProReassembler.Message m, byte[] body) {
        StringBuilder known = new StringBuilder();
        StringBuilder other = new StringBuilder();
        GloryFitProReading r = new GloryFitProReading(null);
        int i = 0;
        while (i + 3 <= body.length) {
            int tag = body[i + 1] & 0xFF;
            int length = body[i + 2] & 0xFF;
            if (i + 3 + length > body.length) break;
            byte[] value = Arrays.copyOfRange(body, i + 3, i + 3 + length);
            switch (tag) {
                case 0x01: r.mac = mac(value); break;
                case 0x02: r.model = ascii(value); break;
                case 0x03: r.deviceCode = ascii(value); break;
                case 0x08: r.hardware = ascii(value); break;
                case 0x09: r.software = ascii(value); break;
                case 0x0D: r.vendor = ascii(value); break;
                case 0x15: r.firmware = ascii(value); break;
                case 0x16: r.readBattery(value); break;
                default:
                    other.append(String.format(Locale.ROOT, " · champ 0x%02X = ", tag))
                            .append(value.length == 0 ? "(vide)" : MoyoungFrame.hex(value));
            }
            i += 3 + length;
        }
        add(known, "modèle", r.model);
        add(known, "logiciel", r.firmware);
        add(known, "version courte", r.software);
        add(known, "matériel", r.hardware);
        add(known, "code", r.deviceCode);
        add(known, "fabricant", r.vendor);
        if (r.battery >= 0) add(known, "batterie", r.battery + " %" + (Boolean.TRUE.equals(r.charging) ? ", en charge" : ""));
        String text = "fiche de la montre" + (known.length() == 0 ? " : aucun champ reconnu" : " :" + known) + other
                + (i < body.length ? " · reste " + MoyoungFrame.hex(Arrays.copyOfRange(body, i, body.length)) : "")
                + checksum(m);
        return r.withText(text);
    }

    private static GloryFitProReading battery(GloryFitProReassembler.Message m, byte[] body) {
        GloryFitProReading r = new GloryFitProReading(null);
        if (body.length >= 1) {
            int length = body[0] & 0xFF;
            r.readBattery(Arrays.copyOfRange(body, 1, Math.min(body.length, 1 + length)));
        }
        if (r.battery < 0) return raw(m, body);
        String who = m.mode == GloryFitProCommands.REPORT ? "la montre annonce : batterie " : "batterie ";
        return r.withText(who + r.battery + " %" + (Boolean.TRUE.equals(r.charging) ? ", en charge" : ""));
    }

    /** Bloc batterie : 01 | 01 | niveau, puis 02 | 01 | en charge. */
    private void readBattery(byte[] blob) {
        int i = 0;
        while (i + 2 <= blob.length) {
            int tag = blob[i] & 0xFF;
            int length = blob[i + 1] & 0xFF;
            if (i + 2 + length > blob.length) break;
            if (length >= 1) {
                int value = blob[i + 2] & 0xFF;
                if (tag == 0x01 && value <= 100) battery = value;
                if (tag == 0x02) charging = value != 0;
            }
            i += 2 + length;
        }
    }

    private static GloryFitProReading day(GloryFitProReassembler.Message m, byte[] body) {
        GloryFitProReading r = new GloryFitProReading(null);
        int i = 0;
        while (i + 3 <= body.length) {
            int tag = body[i + 1] & 0xFF;
            int length = body[i + 2] & 0xFF;
            if (i + 3 + length > body.length) break;
            if (tag == 0x0C) {
                byte[] blob = Arrays.copyOfRange(body, i + 3, i + 3 + length);
                int j = 0;
                while (j + 2 <= blob.length) {
                    int sub = blob[j] & 0xFF;
                    int subLength = blob[j + 1] & 0xFF;
                    if (j + 2 + subLength > blob.length) break;
                    int value = number(blob, j + 2, subLength);
                    if (sub == 0x01) r.calories = value;
                    if (sub == 0x02) r.distanceMeters = value;
                    if (sub == 0x05) r.steps = value;
                    j += 2 + subLength;
                }
            }
            i += 3 + length;
        }
        if (r.steps < 0 && r.calories < 0 && r.distanceMeters < 0) return raw(m, body);
        StringBuilder sb = new StringBuilder();
        if (r.steps >= 0) item(sb, r.steps + " pas");
        if (r.calories >= 0) item(sb, r.calories + " kcal");
        if (r.distanceMeters >= 0) item(sb, r.distanceMeters + " m");
        return r.withText("aujourd'hui :" + sb + checksum(m));
    }

    // ------------------------------------------------------------------ ce que la montre fait d'elle-même

    private static GloryFitProReading control(GloryFitProReassembler.Message m, byte[] body) {
        int last = body.length == 0 ? -1 : body[body.length - 1] & 0xFF;
        if (m.mode == GloryFitProCommands.REPORT && m.op == 0x02) {
            GloryFitProReading r = new GloryFitProReading(last == 0
                    ? "la montre a arrêté de chercher le téléphone" : "la montre cherche le téléphone");
            r.event = last == 0 ? Event.FIND_PHONE_STOP : Event.FIND_PHONE_START;
            return r;
        }
        if (m.mode == GloryFitProCommands.REPORT && m.op == 0x01) {
            GloryFitProReading r = new GloryFitProReading("déclencheur photo pressé sur la montre");
            r.event = Event.CAMERA_SHUTTER;
            return r;
        }
        if (m.mode == GloryFitProCommands.SET && m.op == GloryFitProCommands.OP_FIND_WATCH) {
            return new GloryFitProReading("la montre a répondu à « chercher la montre »" + tail(m, body));
        }
        return raw(m, body);
    }

    /** 01 e2 ac 01 | 01 | bouton, ou 01 e2 ac 01 | 02 | bouton | volume. */
    private static GloryFitProReading music(GloryFitProReassembler.Message m, byte[] body) {
        if (body.length < 2) return raw(m, body);
        String button;
        switch (body[1] & 0xFF) {
            case 1: button = "lecture"; break;
            case 2: button = "pause"; break;
            case 3: button = "précédent"; break;
            case 4: button = "suivant"; break;
            case 5: button = "volume +"; break;
            case 6: button = "volume −"; break;
            default: return raw(m, body);
        }
        GloryFitProReading r = new GloryFitProReading("bouton musique de la montre : " + button);
        r.event = Event.MUSIC_BUTTON;
        return r;
    }

    // ------------------------------------------------------------------ petits outils

    private GloryFitProReading withText(String text) {
        GloryFitProReading r = new GloryFitProReading(text);
        r.battery = battery;
        r.charging = charging;
        r.mac = mac;
        r.model = model;
        r.deviceCode = deviceCode;
        r.hardware = hardware;
        r.software = software;
        r.vendor = vendor;
        r.firmware = firmware;
        r.steps = steps;
        r.calories = calories;
        r.distanceMeters = distanceMeters;
        r.event = event;
        return r;
    }

    private static GloryFitProReading raw(GloryFitProReassembler.Message m, byte[] body) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "groupe 0x%02X · %s", m.group, mode(m.mode)));
        if (m.chunked) sb.append(" · tous les champs");
        else if (m.op >= 0) sb.append(String.format(Locale.ROOT, " · opération 0x%02X", m.op));
        if (body.length > 0) sb.append(" · ").append(MoyoungFrame.hex(body));
        return new GloryFitProReading(sb + checksum(m));
    }

    private static String mode(int mode) {
        switch (mode) {
            case GloryFitProCommands.GET: return "lecture";
            case GloryFitProCommands.SET: return "écriture";
            case GloryFitProCommands.REPORT: return "annonce";
            default: return String.format(Locale.ROOT, "mode 0x%02X", mode);
        }
    }

    private static String tail(GloryFitProReassembler.Message m, byte[] body) {
        StringBuilder sb = new StringBuilder(" (");
        sb.append(String.format(Locale.ROOT, "%02x", m.mode));
        if (m.op >= 0) sb.append(String.format(Locale.ROOT, " %02x", m.op));
        if (body.length > 0) sb.append(' ').append(MoyoungFrame.hex(body));
        return sb.append(')').toString();
    }

    private static String checksum(GloryFitProReassembler.Message m) {
        return Boolean.FALSE.equals(m.checksumOk) ? " · contrôle faux : réponse peut-être incomplète" : "";
    }

    /** Ajoute « libellé valeur » à une liste séparée par des points médians ; rien si la valeur manque. */
    private static void add(StringBuilder sb, String label, String value) {
        if (value == null || value.isEmpty()) return;
        item(sb, label + ' ' + value);
    }

    private static void item(StringBuilder sb, String text) {
        sb.append(sb.length() == 0 ? " " : " · ").append(text);
    }

    private static int number(byte[] data, int offset, int length) {
        int value = 0;
        for (int i = 0; i < length && i < 4; i++) value = (value << 8) | (data[offset + i] & 0xFF);
        return value;
    }

    /** Les caractères lisibles d'un champ de texte ; le reste est ignoré. */
    private static String ascii(byte[] value) {
        StringBuilder sb = new StringBuilder();
        for (byte b : value) {
            int c = b & 0xFF;
            if (c >= 0x20 && c < 0x7F) sb.append((char) c);
        }
        return sb.toString().trim();
    }

    private static String mac(byte[] value) {
        StringBuilder sb = new StringBuilder();
        for (byte b : value) {
            if (sb.length() > 0) sb.append(':');
            sb.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
        }
        return sb.toString();
    }
}
