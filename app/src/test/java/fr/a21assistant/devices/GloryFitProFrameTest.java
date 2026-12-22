package fr.a21assistant.devices;

import org.junit.Test;

import static org.junit.Assert.*;

public class GloryFitProFrameTest {
    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    @Test public void rapportAUnChamp() {
        GloryFitProFrame f = GloryFitProFrame.parse(b(0x01, 0x12, 0xAC, 0x03, 0x01, 0x5A));
        assertNotNull(f);
        assertEquals(0x12, f.command);
        assertEquals(GloryFitProFrame.MODE_REPORT, f.mode);
        assertFalse(f.allFields);
        assertFalse(f.end);
        assertEquals(1, f.fields.size());
        assertEquals(0x03, f.fields.get(0).id);
        assertArrayEquals(b(0x5A), f.fields.get(0).value());
        assertEquals(0, f.rest().length);
        assertEquals("commande 0x12 · rapport · champ 0x03 = 5a", f.describe());
    }

    @Test public void plusieursChampsDontUnVide() {
        GloryFitProFrame f = GloryFitProFrame.parse(b(0x01, 0x20, 0xAA, 0x01, 0x02, 0x10, 0x20, 0x02, 0x00, 0x03, 0x01, 0xFF));
        assertNotNull(f);
        assertEquals(3, f.fields.size());
        assertArrayEquals(b(0x10, 0x20), f.fields.get(0).value());
        assertEquals(0, f.fields.get(1).value().length);
        assertArrayEquals(b(0xFF), f.fields.get(2).value());
        assertTrue(f.describe().contains("champ 0x02 = (vide)"));
    }

    @Test public void demandeDeTousLesChamps() {
        GloryFitProFrame f = GloryFitProFrame.parse(b(0x01, 0x07, 0xAA, 0xAA));
        assertNotNull(f);
        assertTrue(f.allFields);
        assertEquals(0, f.fields.size());
        assertEquals("commande 0x07 · lecture · tous les champs", f.describe());
    }

    @Test public void paquetDeFin() {
        GloryFitProFrame f = GloryFitProFrame.parse(b(0x01, 0x07, 0xAA, 0xFD, 0x3C));
        assertNotNull(f);
        assertTrue(f.end);
        assertEquals(0x3C, f.checksum);
        assertEquals("commande 0x07 · lecture · fin de réponse (contrôle 0x3C)", f.describe());
    }

    @Test public void champTronqueGardeLeReste() {
        GloryFitProFrame f = GloryFitProFrame.parse(b(0x01, 0x30, 0xAC, 0x01, 0x05, 0x11, 0x22));
        assertNotNull(f);
        assertEquals(0, f.fields.size());
        assertArrayEquals(b(0x01, 0x05, 0x11, 0x22), f.rest());
        assertTrue(f.describe().endsWith("reste 01 05 11 22"));
    }

    @Test public void refuseCeQuiNEstPasUneTrame() {
        assertNull(GloryFitProFrame.parse(null));
        assertNull(GloryFitProFrame.parse(b(0x01, 0x12)));
        assertNull(GloryFitProFrame.parse(b(0x02, 0x12, 0xAC, 0x01, 0x00)));
        assertNull(GloryFitProFrame.parse(b(0x01, 0x12, 0x55, 0x01, 0x00)));
    }

    @Test public void ouExclusif() {
        assertEquals(0, GloryFitProFrame.xor(null));
        assertEquals(0x01 ^ 0x12 ^ 0xAC, GloryFitProFrame.xor(b(0x01, 0x12, 0xAC)));
    }
}
