package fr.a21assistant.devices;

import org.junit.Test;

import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

public class HealthLogTest {
    /** 1 765 200 000 = 08/12/2025 13:20:00 en temps universel. */
    private static final long START = 1_765_200_000L;

    private static GloryFitProHealth.Minute heart(long epoch, int rest, int max, int min, int average) {
        GloryFitProHealth.Minute m = new GloryFitProHealth.Minute();
        m.epoch = epoch;
        m.heartRateRest = rest;
        m.heartRateMax = max;
        m.heartRateMin = min;
        m.heartRate = average;
        return m;
    }

    private static GloryFitProHealth.Minute walk(long epoch, int steps, int calories, int distance) {
        GloryFitProHealth.Minute m = new GloryFitProHealth.Minute();
        m.epoch = epoch;
        m.steps = steps;
        m.calories = calories;
        m.distanceMeters = distance;
        return m;
    }

    @Test public void chiffresDEnsemble() {
        HealthLog log = new HealthLog();
        log.merge(heart(START, 60, 60, 60, 60));
        log.merge(heart(START + 180, 70, 74, 66, 71));
        log.merge(walk(START + 240, 20, 1, 15));
        log.merge(walk(START + 300, 30, 2, 22));
        HealthLog.Stats s = log.stats();
        assertEquals(4, s.count);
        assertEquals(50, s.steps);
        assertEquals(3, s.calories);
        assertEquals(37, s.distanceMeters);
        assertEquals(2, s.heartMeasures);
        assertEquals(60, s.heartMin);
        assertEquals(71, s.heartMax);
        assertEquals(66, s.heartAverage);
        assertEquals(71, s.heartLast);
        assertEquals(START + 180, s.heartLastAt);
        assertEquals(-1, s.spo2Last);
        assertEquals(START, s.first);
        assertEquals(START + 300, s.last);
    }

    /** La montre repousse la minute en cours : la même minute ne compte qu'une fois. */
    @Test public void memeMinuteCompleteeOuRemplacee() {
        HealthLog log = new HealthLog();
        log.merge(walk(START + 5, 15, 1, 12));
        log.merge(walk(START + 25, 19, 2, 14));
        log.merge(heart(START + 40, 64, 64, 64, 64));
        assertEquals(1, log.size());
        GloryFitProHealth.Minute m = log.all().get(0);
        assertEquals(19, m.steps);
        assertEquals(2, m.calories);
        assertEquals(14, m.distanceMeters);
        assertEquals(64, m.heartRate);
        assertEquals(START + 40, m.epoch);
        assertEquals(19, log.stats().steps);
    }

    @Test public void lignesRecaleesLaPlusRecenteDAbord() {
        HealthLog log = new HealthLog();
        log.merge(heart(START, 60, 60, 60, 60));
        log.merge(heart(START + 180, 70, 74, 66, 71));
        log.merge(walk(START + 240, 20, 1, 15));
        TimeZone utc = TimeZone.getTimeZone("UTC");
        List<String> rows = log.rows(0, utc, 10);
        assertEquals(3, rows.size());
        assertEquals("08/12 13:24  20 pas · 15 m · 1 kcal", rows.get(0));
        assertEquals("08/12 13:23  cœur 71 (66–74)", rows.get(1));
        assertEquals("08/12 13:20  cœur 60", rows.get(2));
        // Montre en retard de sept heures sur le téléphone : les heures affichées avancent d'autant.
        assertEquals("08/12 20:20  cœur 60", log.rows(7 * 3600, utc, 10).get(2));
        assertEquals(2, log.rows(0, utc, 2).size());
    }

    @Test public void valeursImpossiblesEcartees() {
        HealthLog log = new HealthLog();
        log.merge(heart(START, 0, 0, 0, 0));
        log.merge(heart(START + 60, 255, 255, 255, 255));
        GloryFitProHealth.Minute m = new GloryFitProHealth.Minute();
        m.epoch = START + 120;
        m.spo2 = 97;
        m.systolic = 118;
        m.diastolic = 76;
        log.merge(m);
        HealthLog.Stats s = log.stats();
        assertEquals(0, s.heartMeasures);
        assertEquals(-1, s.heartAverage);
        assertEquals(97, s.spo2Last);
        assertEquals(97, s.spo2Min);
        assertEquals(118, s.systolicLast);
        // Les deux minutes sans rien de lisible ne donnent pas de ligne.
        List<String> rows = log.rows(0, TimeZone.getTimeZone("UTC"), 10);
        assertEquals(1, rows.size());
        assertEquals("08/12 13:22  SpO₂ 97 % · tension 118/76", rows.get(0));
    }

    @Test public void neGardeQueLaDerniereSemaine() {
        HealthLog log = new HealthLog();
        long start = 1_800_000_000L - 1_800_000_000L % 60;
        int extra = 90;
        for (int i = 0; i < HealthLog.MAX_MINUTES + extra; i++) log.merge(walk(start + i * 60L, 1, 0, 0));
        List<GloryFitProHealth.Minute> all = log.all();
        assertEquals(HealthLog.MAX_MINUTES, all.size());
        assertEquals(start + extra * 60L, all.get(0).epoch);
        assertEquals(start + (HealthLog.MAX_MINUTES + extra - 1) * 60L, all.get(all.size() - 1).epoch);
    }

    @Test public void journalVide() {
        HealthLog log = new HealthLog();
        log.merge((GloryFitProHealth.Minute) null);
        log.merge((List<GloryFitProHealth.Minute>) null);
        assertEquals(0, log.size());
        assertEquals(0, log.stats().count);
        assertTrue(log.rows(0, TimeZone.getTimeZone("UTC"), 10).isEmpty());
    }
}
