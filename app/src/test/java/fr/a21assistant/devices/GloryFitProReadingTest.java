package fr.a21assistant.devices;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.*;

public class GloryFitProReadingTest {
    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    /** Une réponse longue telle que la montre l'enverrait : morceaux « aa aa » puis fin. */
    private static GloryFitProReassembler.Message longReply(int group, byte[] body, int slice) {
        List<byte[]> frames = GloryFitProCommands.chunked(group, body, slice);
        // chunked() écrit en mode « ab ab » ; une réponse à une lecture arrive en « aa aa » : on refait le contrôle.
        int x = 0;
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReassembler.Message last = null;
        for (int i = 0; i < frames.size(); i++) {
            byte[] f = frames.get(i);
            f[2] = (byte) 0xAA;
            f[3] = (byte) 0xAA;
            if (i < frames.size() - 1) {
                for (byte v : f) x ^= v & 0xFF;
                assertNull(r.feed(f));
            } else {
                f[5] = (byte) x;
                last = r.feed(f);
            }
        }
        return last;
    }

    @Test public void batterieDemandee() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading reading = GloryFitProReading.of(r.feed(b(0x01, 0xA4, 0xAA, 0x16, 0x06, 0x01, 0x01, 0x58, 0x02, 0x01, 0x00)));
        assertEquals(88, reading.battery);
        assertEquals(Boolean.FALSE, reading.charging);
        assertEquals("batterie 88 %", reading.text);
    }

    @Test public void batterieAnnonceeEnCharge() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading reading = GloryFitProReading.of(r.feed(b(0x01, 0xA4, 0xAC, 0x16, 0x06, 0x01, 0x01, 0x64, 0x02, 0x01, 0x01)));
        assertEquals(100, reading.battery);
        assertEquals(Boolean.TRUE, reading.charging);
        assertEquals("la montre annonce : batterie 100 %, en charge", reading.text);
    }

    @Test public void batterieIllisibleResteBrute() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading reading = GloryFitProReading.of(r.feed(b(0x01, 0xA4, 0xAA, 0x16, 0x01, 0x7F)));
        assertEquals(-1, reading.battery);
        assertEquals("groupe 0xA4 · lecture · opération 0x16 · 01 7f", reading.text);
    }

    @Test public void ficheDeLaMontreEnPlusieursMorceaux() throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(b(0xAA, 0x01, 0x06, 0x78, 0x02, 0xB7, 0x00, 0x00, 0x01));
        body.write(b(0xAA, 0x02, 0x04));
        body.write("lark".getBytes(StandardCharsets.US_ASCII));
        body.write(b(0xAA, 0x15, 0x08));
        body.write("V1.2.3\0\0".getBytes(StandardCharsets.US_ASCII));
        body.write(b(0xAA, 0x16, 0x06, 0x01, 0x01, 0x4B, 0x02, 0x01, 0x00));
        body.write(b(0xAA, 0x7A, 0x02, 0x12, 0x34));
        GloryFitProReassembler.Message m = longReply(0xA4, body.toByteArray(), 15);
        assertTrue(m.chunked);
        assertEquals(Boolean.TRUE, m.checksumOk);
        assertEquals(3, m.chunks);
        GloryFitProReading reading = GloryFitProReading.of(m);
        assertEquals("78:02:B7:00:00:01", reading.mac);
        assertEquals("lark", reading.model);
        assertEquals("V1.2.3", reading.firmware);
        assertEquals(75, reading.battery);
        assertEquals("fiche de la montre : modèle lark · logiciel V1.2.3 · batterie 75 % · champ 0x7A = 12 34", reading.text);
    }

    @Test public void resumeDuJour() throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(b(0xAA, 0x0C, 0x0E, 0x01, 0x02, 0x00, 0x7B, 0x02, 0x04, 0x00, 0x00, 0x0B, 0xB8, 0x05, 0x02, 0x10, 0x92));
        GloryFitProReading reading = GloryFitProReading.of(longReply(0xC3, body.toByteArray(), 239));
        assertEquals(4242, reading.steps);
        assertEquals(123, reading.calories);
        assertEquals(3000, reading.distanceMeters);
        assertEquals("aujourd'hui : 4242 pas · 123 kcal · 3000 m", reading.text);
    }

    @Test public void controleFauxSignale() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        assertNull(r.feed(b(0x01, 0xC3, 0xAA, 0xAA, 0x00, 0xAA, 0x0C, 0x04, 0x05, 0x02, 0x00, 0x0A)));
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC3, 0xAA, 0xAA, 0xFD, 0x00));
        assertEquals(Boolean.FALSE, m.checksumOk);
        assertTrue(GloryFitProReading.of(m).text.endsWith("contrôle faux : réponse peut-être incomplète"));
    }

    @Test public void morceauRepeteNEstComptéQuUneFois() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        byte[] part = b(0x01, 0xC3, 0xAA, 0xAA, 0x00, 0xAA, 0x0C, 0x04, 0x05, 0x02, 0x00, 0x0A);
        assertNull(r.feed(part));
        assertNull(r.feed(part));
        int x = 0;
        for (byte v : part) x ^= v & 0xFF;
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC3, 0xAA, 0xAA, 0xFD, x));
        assertEquals(1, m.chunks);
        assertEquals(Boolean.TRUE, m.checksumOk);
        assertEquals(10, GloryFitProReading.of(m).steps);
    }

    @Test public void finSansMorceauEstUneReponseVide() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xB0, 0xAB, 0xAB, 0xFD, 0x00));
        assertNotNull(m);
        assertTrue(m.chunked);
        assertEquals(0, m.chunks);
        assertNull(m.checksumOk);
        assertEquals("la montre a répondu à la notification (ab)", GloryFitProReading.of(m).text);
    }

    @Test public void laMontreChercheLeTelephone() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading start = GloryFitProReading.of(r.feed(b(0x01, 0xA5, 0xAC, 0x02, 0x01, 0x01)));
        assertEquals(GloryFitProReading.Event.FIND_PHONE_START, start.event);
        assertEquals("la montre cherche le téléphone", start.text);
        GloryFitProReading stop = GloryFitProReading.of(r.feed(b(0x01, 0xA5, 0xAC, 0x02, 0x01, 0x00)));
        assertEquals(GloryFitProReading.Event.FIND_PHONE_STOP, stop.event);
    }

    @Test public void boutonsMusique() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading next = GloryFitProReading.of(r.feed(b(0x01, 0xE2, 0xAC, 0x01, 0x01, 0x04)));
        assertEquals(GloryFitProReading.Event.MUSIC_BUTTON, next.event);
        assertEquals("bouton musique de la montre : suivant", next.text);
        GloryFitProReading volume = GloryFitProReading.of(r.feed(b(0x01, 0xE2, 0xAC, 0x01, 0x02, 0x05, 0x09)));
        assertEquals("bouton musique de la montre : volume +", volume.text);
    }

    @Test public void reponseALaMiseALHeure() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading reading = GloryFitProReading.of(r.feed(b(0x01, 0xA3, 0x01, 0x01, 0x00)));
        assertEquals("la montre a répondu à la mise à l'heure (01 01 00)", reading.text);
    }

    @Test public void groupeInconnuResteBrut() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReading reading = GloryFitProReading.of(r.feed(b(0x01, 0xEA, 0xAC, 0x01, 0x02, 0x11, 0x22)));
        assertEquals(GloryFitProReading.Event.NONE, reading.event);
        assertEquals("groupe 0xEA · annonce · opération 0x01 · 02 11 22", reading.text);
    }

    @Test public void suiteDeMesuresEnPlusieursPaquets() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        // 01 c6 aa 01 : mode (aa) et opération (01) diffèrent → suite de mesures, pas réponse courte.
        assertTrue(GloryFitProReassembler.isChunk(b(0x01, 0xC6, 0xAA, 0x01, 0x00)));
        byte[] p0 = b(0x01, 0xC6, 0xAA, 0x01, 0x00, 0x11, 0x22, 0x33);
        byte[] p1 = b(0x01, 0xC6, 0xAA, 0x01, 0x01, 0x44, 0x55);
        assertNull(r.feed(p0));
        assertNull(r.feed(p1));
        int x = 0;
        for (byte v : p0) x ^= v & 0xFF;
        for (byte v : p1) x ^= v & 0xFF;
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC6, 0xAA, 0x01, 0xFD, x));
        assertTrue(m.chunked);
        assertEquals(0xC6, m.group);
        assertEquals(0xAA, m.mode);
        assertEquals(0x01, m.op);
        assertEquals(2, m.chunks);
        assertEquals(Boolean.TRUE, m.checksumOk);
        assertArrayEquals(b(0x11, 0x22, 0x33, 0x44, 0x55), m.body());
    }

    @Test public void poussEeSpontaneeDeMesures() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        // 01 c6 ac 01 : la montre pousse des mesures d'elle-même (mode ac).
        assertTrue(GloryFitProReassembler.isChunk(b(0x01, 0xC6, 0xAC, 0x01, 0x00)));
        assertNull(r.feed(b(0x01, 0xC6, 0xAC, 0x01, 0x00, 0x18, 0x80)));
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC6, 0xAC, 0x01, 0xFD, 0x00));
        assertTrue(m.chunked);
        assertEquals(0xAC, m.mode);
        assertEquals(0x01, m.op);
    }

    /** Le sommeil numérote ses morceaux sur deux octets et finit par « fd fd ». */
    @Test public void sommeilEnPlusieursPaquets() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        byte[] p0 = b(0x01, 0xC6, 0xAA, 0x04, 0x00, 0x00, 0x11, 0x22);
        byte[] p1 = b(0x01, 0xC6, 0xAA, 0x04, 0x00, 0x01, 0x33);
        assertNull(r.feed(p0));
        assertNull(r.feed(p1));
        int x = 0;
        for (byte v : p0) x ^= v & 0xFF;
        for (byte v : p1) x ^= v & 0xFF;
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC6, 0xAA, 0x04, 0xFD, 0xFD, x));
        assertTrue(m.chunked);
        assertEquals(0x04, m.op);
        assertEquals(2, m.chunks);
        assertEquals(Boolean.TRUE, m.checksumOk);
        assertArrayEquals(b(0x11, 0x22, 0x33), m.body());
    }

    /** Réponse vue sur la BT12 quand elle n'a aucun sommeil : la fin seule. */
    @Test public void sommeilAbsent() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC6, 0xAA, 0x04, 0xFD, 0xFD, 0x00));
        assertNotNull(m);
        assertTrue(m.chunked);
        assertEquals(0, m.chunks);
        assertEquals(0, m.body().length);
        assertTrue(GloryFitProHealth.decodeSleep(m.body()).isEmpty());
    }

    /** L'index des mesures est une réponse courte : 01 c5 aa 01 | longueur | dernière trame. */
    @Test public void indexDesMesures() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        assertFalse(GloryFitProReassembler.isChunk(b(0x01, 0xC5, 0xAA, 0x01, 0x01, 0x02)));
        GloryFitProReassembler.Message m = r.feed(b(0x01, 0xC5, 0xAA, 0x01, 0x01, 0x02));
        assertFalse(m.chunked);
        assertEquals(0xC5, m.group);
        assertEquals(0x01, m.op);
        assertArrayEquals(b(0x01, 0x02), m.body());
    }

    @Test public void batterieNEstPasUneSuite() {
        // 01 a4 aa 16 : réponse courte, à ne pas prendre pour une suite de mesures.
        assertFalse(GloryFitProReassembler.isChunk(b(0x01, 0xA4, 0xAA, 0x16, 0x06)));
    }

    @Test public void ceQuiNEstPasUneTrame() {
        GloryFitProReassembler r = new GloryFitProReassembler();
        assertFalse(GloryFitProReassembler.isFrame(null));
        assertFalse(GloryFitProReassembler.isFrame(b(0x02, 0xA4, 0xAA)));
        assertFalse(GloryFitProReassembler.isFrame(b(0x01, 0xA4)));
        assertNull(r.feed(b(0xA1, 0x52, 0x48)));
        assertFalse(GloryFitProReassembler.isChunk(b(0x01, 0xA4, 0xAA, 0xAA)));
        assertTrue(GloryFitProReassembler.isChunk(b(0x01, 0xA4, 0xAA, 0xAA, 0x00)));
        assertEquals("réponse vide", GloryFitProReading.of(null).text);
    }
}
