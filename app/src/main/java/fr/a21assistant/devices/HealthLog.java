package fr.a21assistant.devices;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * Les mesures de la montre lues par A21, rangées minute par minute. Java pur : testé sur une JVM.
 *
 * Une minute ne figure qu'une fois : une mesure plus récente de la même minute complète ou
 * remplace l'ancienne (la montre repousse la minute en cours tant qu'elle n'est pas finie).
 * Rien n'est écrit sur disque : les mesures vivent le temps que l'appli tourne.
 */
public final class HealthLog {
    /** Les chiffres d'ensemble d'une période. -1 = pas de valeur. */
    public static final class Stats {
        public int count;
        public int steps;
        public int calories;
        public int distanceMeters;
        public int heartMeasures;
        public int heartMin = -1;
        public int heartMax = -1;
        public int heartAverage = -1;
        public int heartLast = -1;
        public long heartLastAt;
        public int spo2Min = -1;
        public int spo2Last = -1;
        public int systolicLast = -1;
        public int diastolicLast = -1;
        public int hrvLast = -1;
        public long first;
        public long last;
    }

    /** Sept jours, minute par minute. */
    public static final int MAX_MINUTES = 7 * 24 * 60;

    private final TreeMap<Long, GloryFitProHealth.Minute> byMinute = new TreeMap<>();

    public int size() {
        return byMinute.size();
    }

    public void clear() {
        byMinute.clear();
    }

    public void merge(List<GloryFitProHealth.Minute> minutes) {
        if (minutes == null) return;
        for (GloryFitProHealth.Minute m : minutes) merge(m);
    }

    /** Ajoute une mesure ; les champs présents remplacent ceux de la même minute, les absents les gardent. */
    public void merge(GloryFitProHealth.Minute m) {
        if (m == null) return;
        long key = m.epoch - m.epoch % 60;
        GloryFitProHealth.Minute old = byMinute.get(key);
        if (old == null) {
            byMinute.put(key, m);
            // Liaison gardée des jours durant : on ne garde que la dernière semaine.
            while (byMinute.size() > MAX_MINUTES) byMinute.pollFirstEntry();
            return;
        }
        old.epoch = Math.max(old.epoch, m.epoch);
        if (m.steps >= 0) old.steps = m.steps;
        if (m.calories >= 0) old.calories = m.calories;
        if (m.distanceMeters >= 0) old.distanceMeters = m.distanceMeters;
        if (m.heartRate >= 0) old.heartRate = m.heartRate;
        if (m.heartRateRest >= 0) old.heartRateRest = m.heartRateRest;
        if (m.heartRateMax >= 0) old.heartRateMax = m.heartRateMax;
        if (m.heartRateMin >= 0) old.heartRateMin = m.heartRateMin;
        if (m.spo2 >= 0) old.spo2 = m.spo2;
        if (m.systolic >= 0) old.systolic = m.systolic;
        if (m.diastolic >= 0) old.diastolic = m.diastolic;
        if (m.hrv >= 0) old.hrv = m.hrv;
    }

    /** Toutes les mesures, de la plus ancienne à la plus récente. */
    public List<GloryFitProHealth.Minute> all() {
        return new ArrayList<>(byMinute.values());
    }

    public Stats stats() {
        Stats s = new Stats();
        long heartSum = 0;
        for (GloryFitProHealth.Minute m : byMinute.values()) {
            s.count++;
            if (s.first == 0) s.first = m.epoch;
            s.last = m.epoch;
            if (m.steps > 0) s.steps += m.steps;
            if (m.calories > 0) s.calories += m.calories;
            if (m.distanceMeters > 0) s.distanceMeters += m.distanceMeters;
            int heart = valid(GloryFitProHealth.heartRateOf(m));
            if (heart > 0) {
                s.heartMeasures++;
                heartSum += heart;
                s.heartMin = s.heartMin < 0 ? heart : Math.min(s.heartMin, heart);
                s.heartMax = Math.max(s.heartMax, heart);
                s.heartLast = heart;
                s.heartLastAt = m.epoch;
            }
            if (m.spo2 > 0 && m.spo2 <= 100) {
                s.spo2Min = s.spo2Min < 0 ? m.spo2 : Math.min(s.spo2Min, m.spo2);
                s.spo2Last = m.spo2;
            }
            if (m.systolic > 0 && m.diastolic > 0) {
                s.systolicLast = m.systolic;
                s.diastolicLast = m.diastolic;
            }
            if (m.hrv > 0) s.hrvLast = m.hrv;
        }
        if (s.heartMeasures > 0) s.heartAverage = (int) Math.round((double) heartSum / s.heartMeasures);
        return s;
    }

    /**
     * Une ligne par mesure, la plus récente d'abord, {@code max} lignes au plus.
     * {@code skewSeconds} recale l'horloge de la montre sur celle du téléphone.
     */
    public List<String> rows(long skewSeconds, TimeZone zone, int max) {
        SimpleDateFormat clock = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
        clock.setTimeZone(zone);
        List<String> out = new ArrayList<>();
        for (GloryFitProHealth.Minute m : byMinute.descendingMap().values()) {
            if (out.size() >= max) break;
            String line = describe(m);
            if (line.isEmpty()) continue;
            out.add(clock.format(new Date((m.epoch + skewSeconds) * 1000)) + "  " + line);
        }
        return out;
    }

    /** Ce qu'une mesure contient, en clair ; vide si elle ne porte rien de lisible. */
    public static String describe(GloryFitProHealth.Minute m) {
        StringBuilder sb = new StringBuilder();
        int heart = valid(GloryFitProHealth.heartRateOf(m));
        if (heart > 0) {
            add(sb, "cœur " + heart);
            int low = valid(m.heartRateMin);
            int high = valid(m.heartRateMax);
            if (low > 0 && high > 0 && low != high) sb.append(" (").append(low).append('–').append(high).append(')');
        }
        if (m.spo2 > 0 && m.spo2 <= 100) add(sb, "SpO₂ " + m.spo2 + " %");
        if (m.systolic > 0 && m.diastolic > 0) add(sb, "tension " + m.systolic + "/" + m.diastolic);
        if (m.hrv > 0) add(sb, "VFC " + m.hrv);
        if (m.steps > 0) add(sb, m.steps + " pas");
        if (m.distanceMeters > 0) add(sb, m.distanceMeters + " m");
        if (m.calories > 0) add(sb, m.calories + " kcal");
        return sb.toString();
    }

    /**
     * Une fréquence cardiaque plausible (30 à 220), sinon -1. Question ouverte : le 23/12, la BT12
     * a poussé une fois 128 (0x80) dans tous les champs juste avant une mesure à 70 ; ce pourrait
     * être sa façon de dire « pas de mesure ». Faute de preuve, 128 reste affiché comme un pouls.
     */
    static int valid(int heart) {
        return heart >= 30 && heart <= 220 ? heart : -1;
    }

    private static void add(StringBuilder sb, String text) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(text);
    }
}
