package fr.a21assistant.engine;

import org.junit.Test;

import static org.junit.Assert.*;

public class FrenchParsingTest {
    private static Long d(String s) { return FrenchParsing.parseDuration(Text.normalize(s)); }
    private static int[] t(String s) { return FrenchParsing.parseClockTime(Text.normalize(s)); }

    @Test public void durees() {
        assertEquals(Long.valueOf(600), d("10 minutes"));
        assertEquals(Long.valueOf(5400), d("1h30"));
        assertEquals(Long.valueOf(5400), d("une heure et demie"));
        assertEquals(Long.valueOf(900), d("un quart d'heure"));
        assertEquals(Long.valueOf(1800), d("une demi-heure"));
        assertEquals(Long.valueOf(90), d("1 minute 30 secondes"));
        assertEquals(Long.valueOf(150), d("deux minutes et demie"));
        assertNull(d("un minuteur"));
    }

    @Test public void heures() {
        assertArrayEquals(new int[]{7, 30}, t("à 7h30"));
        assertArrayEquals(new int[]{19, 0}, t("à 7 heures du soir"));
        assertArrayEquals(new int[]{8, 15}, t("à huit heures et quart"));
        assertArrayEquals(new int[]{12, 0}, t("à midi"));
        assertNull(t("demain matin"));
    }

    @Test public void normalisationGardeLaLongueur() {
        String s = "Mémorise qu’Élodie préfère le thé";
        assertEquals(s.length(), Text.normalize(s).length());
        assertEquals("memorise qu'elodie prefere le the", Text.normalize(s));
    }

    @Test public void ouiNon() {
        assertTrue(Text.isYes("Oui"));
        assertTrue(Text.isYes("vas-y !"));
        assertTrue(Text.isYes("d’accord"));
        assertTrue(Text.isNo("non merci"));
        assertTrue(Text.isNo("Annule"));
        assertFalse(Text.isYes("oui mais ouvre plutôt le bluetooth"));
        assertFalse(Text.isNo("nonante"));
    }
}
