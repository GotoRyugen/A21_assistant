package fr.a21assistant.engine;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lecture des nombres, durées et heures en français (texte déjà normalisé). */
public final class FrenchParsing {
    private static final Map<String, Long> NUMBERS = new HashMap<>();
    static {
        String[] words = {"zero", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf",
                "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize"};
        for (int i = 0; i < words.length; i++) NUMBERS.put(words[i], (long) i);
        NUMBERS.put("une", 1L);
        NUMBERS.put("vingt", 20L);
        NUMBERS.put("trente", 30L);
        NUMBERS.put("quarante", 40L);
        NUMBERS.put("quarante-cinq", 45L);
        NUMBERS.put("cinquante", 50L);
        NUMBERS.put("soixante", 60L);
        NUMBERS.put("vingt-cinq", 25L);
        NUMBERS.put("dix-sept", 17L);
        NUMBERS.put("dix-huit", 18L);
        NUMBERS.put("dix-neuf", 19L);
    }

    private static final String NUM = "(\\d+|zero|une|un|deux|trois|quatre|cinq|six|sept|huit|neuf|dix-sept|dix-huit|dix-neuf|dix|onze|"
            + "douze|treize|quatorze|quinze|seize|vingt-cinq|vingt|trente|quarante-cinq|quarante|cinquante|soixante)";
    private static final Pattern HOURS = Pattern.compile("\\b" + NUM + "\\s*(?:h(?![a-z])|heures?\\b)(?:\\s*(?:et\\s+)?(\\d{1,2}|demie?|quart)\\b)?");
    private static final Pattern MINUTES = Pattern.compile("\\b" + NUM + "\\s*(?:min\\b|mn\\b|minutes?\\b)(?:\\s+et\\s+(demie?))?");
    private static final Pattern SECONDS = Pattern.compile("\\b" + NUM + "\\s*(?:s\\b|sec\\b|secondes?\\b)");
    private static final Pattern HALF_HOUR = Pattern.compile("\\bune?\\s+demi-?\\s?heure\\b");
    private static final Pattern QUARTER = Pattern.compile("\\b(?:un|trois)\\s+quarts?\\s+d'?\\s?heure\\b");
    private static final Pattern CLOCK = Pattern.compile("\\b(\\d{1,2})\\s*(?:h|heures?|:)\\s*(\\d{1,2})?\\b");
    private static final Pattern CLOCK_WORDS = Pattern.compile("\\b" + NUM + "\\s+heures?(?:\\s+(\\d{1,2}|" + NUM.substring(1, NUM.length() - 1) + "|et quart|et demie|moins le quart))?\\b");

    private FrenchParsing() { }

    public static Long parseNumber(String normalized) {
        if (normalized == null) return null;
        String t = normalized.trim();
        if (t.matches("\\d{1,9}")) return Long.parseLong(t);
        return NUMBERS.get(t);
    }

    /** Durée en secondes trouvée dans la phrase, ou null. */
    public static Long parseDuration(String n) {
        if (n == null) return null;
        long total = 0;
        boolean found = false;
        Matcher m = QUARTER.matcher(n);
        if (m.find()) {
            total += m.group().startsWith("trois") ? 45 * 60 : 15 * 60;
            found = true;
        }
        m = HALF_HOUR.matcher(n);
        if (m.find()) {
            total += 30 * 60;
            found = true;
        }
        m = HOURS.matcher(n);
        if (m.find()) {
            Long h = parseNumber(m.group(1));
            if (h != null) {
                total += h * 3600;
                found = true;
                String extra = m.group(2);
                if (extra != null) {
                    if (extra.startsWith("demi")) total += 1800;
                    else if (extra.equals("quart")) total += 900;
                    else total += Long.parseLong(extra) * 60;
                }
            }
        }
        m = MINUTES.matcher(n);
        if (m.find()) {
            Long min = parseNumber(m.group(1));
            if (min != null) {
                total += min * 60;
                if (m.group(2) != null) total += 30;
                found = true;
            }
        }
        m = SECONDS.matcher(n);
        if (m.find()) {
            Long s = parseNumber(m.group(1));
            if (s != null) {
                total += s;
                found = true;
            }
        }
        return found ? total : null;
    }

    /** Heure de la journée {heure, minute} trouvée dans la phrase, ou null. */
    public static int[] parseClockTime(String n) {
        if (n == null) return null;
        if (n.matches(".*\\bmidi\\b.*")) return new int[]{12, n.contains("midi et demi") ? 30 : 0};
        if (n.matches(".*\\bminuit\\b.*")) return new int[]{0, n.contains("minuit et demi") ? 30 : 0};
        Matcher m = CLOCK.matcher(n);
        if (m.find()) {
            int h = Integer.parseInt(m.group(1));
            int min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            if (h <= 23 && min <= 59) return adjust(n, h, min);
        }
        m = CLOCK_WORDS.matcher(n);
        if (m.find()) {
            Long h = parseNumber(m.group(1));
            if (h == null || h > 23) return null;
            int hour = h.intValue();
            int min = 0;
            String extra = m.group(2);
            if (extra != null) {
                if (extra.equals("et quart")) min = 15;
                else if (extra.equals("et demie")) min = 30;
                else if (extra.equals("moins le quart")) { hour = (hour + 23) % 24; min = 45; }
                else {
                    Long x = parseNumber(extra);
                    if (x != null && x <= 59) min = x.intValue();
                }
            }
            return adjust(n, hour, min);
        }
        return null;
    }

    private static int[] adjust(String n, int h, int min) {
        if (h < 12 && (n.contains("de l'apres-midi") || n.contains("du soir") || n.contains("de l'apres midi"))) h += 12;
        return new int[]{h, min};
    }

    public static String formatDuration(long seconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (h > 0) sb.append(h).append(h > 1 ? " heures" : " heure");
        if (m > 0) sb.append(sb.length() > 0 ? " " : "").append(m).append(m > 1 ? " minutes" : " minute");
        if (s > 0 || sb.length() == 0) sb.append(sb.length() > 0 ? " " : "").append(s).append(s > 1 ? " secondes" : " seconde");
        return sb.toString();
    }

    public static String formatClock(int h, int m) {
        return h + "h" + (m < 10 ? "0" : "") + m;
    }
}
