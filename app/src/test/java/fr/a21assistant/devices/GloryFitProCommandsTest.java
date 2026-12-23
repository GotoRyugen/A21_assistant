package fr.a21assistant.devices;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.*;

public class GloryFitProCommandsTest {
    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    @Test public void lecturesCourtes() {
        assertArrayEquals(b(0x01, 0xA4, 0xAA, 0x16), GloryFitProCommands.battery());
        assertArrayEquals(b(0x01, 0xA4, 0xAA, 0xAA), GloryFitProCommands.deviceInfo());
        assertArrayEquals(b(0x01, 0xC3, 0xAA, 0xAA), GloryFitProCommands.daySummary());
    }

    @Test public void lectureDeLHistorique() {
        assertArrayEquals(b(0x01, 0xC5, 0xAA, 0x01, 0x08, 0x69, 0x4A, 0x00, 0x00, 0x69, 0x4A, 0x10, 0x00),
                GloryFitProCommands.historyIndex(0x694A0000L, 0x694A1000L));
        assertArrayEquals(b(0x01, 0xC6, 0xAA, 0x01, 0x0A, 0x69, 0x4A, 0x00, 0x00, 0x69, 0x4A, 0x10, 0x00, 0x00, 0x00),
                GloryFitProCommands.historyMinutes(0x694A0000L, 0x694A1000L, 0));
        assertArrayEquals(b(0x01, 0xC6, 0xAA, 0x01, 0x0A, 0x69, 0x4A, 0x00, 0x00, 0x69, 0x4A, 0x10, 0x00, 0x00, 0x02),
                GloryFitProCommands.historyMinutes(0x694A0000L, 0x694A1000L, 2));
        assertArrayEquals(b(0x01, 0xC6, 0xAA, 0x04, 0x08, 0x69, 0x4A, 0x00, 0x00, 0x69, 0x4A, 0x10, 0x00),
                GloryFitProCommands.historySleep(0x694A0000L, 0x694A1000L));
    }

    @Test public void chercherLaMontre() {
        assertArrayEquals(b(0x01, 0xA5, 0xAB, 0x04, 0x01, 0x01), GloryFitProCommands.findWatch(true));
        assertArrayEquals(b(0x01, 0xA5, 0xAB, 0x04, 0x01, 0x00), GloryFitProCommands.findWatch(false));
    }

    /** Paris en hiver : une heure à l'est, donc 0x81 puis 0 minute. */
    @Test public void miseALHeureAParis() {
        long instant = 0x694A1234L;
        assertArrayEquals(b(0x01, 0xA3, 0x01, 0x04, 0x69, 0x4A, 0x12, 0x34, 0x10, 0x02, 0x81, 0x00),
                GloryFitProCommands.setTime(instant, 60));
    }

    @Test public void fuseauxAOuestEtALaDemiHeure() {
        byte[] newYork = GloryFitProCommands.setTime(1L, -300);
        assertEquals(0x05, newYork[10] & 0xFF);
        assertEquals(0x00, newYork[11] & 0xFF);
        byte[] delhi = GloryFitProCommands.setTime(1L, 330);
        assertEquals(0x85, delhi[10] & 0xFF);
        assertEquals(30, delhi[11] & 0xFF);
        byte[] greenwich = GloryFitProCommands.setTime(1L, 0);
        assertEquals(0x80, greenwich[10] & 0xFF);
    }

    @Test public void tailleDesMorceaux() {
        assertEquals(15, GloryFitProCommands.sliceFor(23, 0));
        assertEquals(15, GloryFitProCommands.sliceFor(0, 0));
        assertEquals(239, GloryFitProCommands.sliceFor(247, 0));
        assertEquals(239, GloryFitProCommands.sliceFor(247, 244));
        assertEquals(239, GloryFitProCommands.sliceFor(517, 0));
        assertEquals(95, GloryFitProCommands.sliceFor(247, 100));
        assertEquals(15, GloryFitProCommands.sliceFor(23, 244));
    }

    @Test public void commandeLongueEnMorceaux() {
        byte[] body = new byte[35];
        for (int i = 0; i < body.length; i++) body[i] = (byte) (i + 1);
        List<byte[]> frames = GloryFitProCommands.chunked(0xB0, body, 15);
        assertEquals(4, frames.size());
        assertEquals(20, frames.get(0).length);
        assertEquals(20, frames.get(1).length);
        assertEquals(10, frames.get(2).length);
        for (int i = 0; i < 3; i++) {
            assertArrayEquals(b(0x01, 0xB0, 0xAB, 0xAB, i), java.util.Arrays.copyOf(frames.get(i), 5));
        }
        assertEquals(16, frames.get(1)[5] & 0xFF);
        byte[] end = frames.get(3);
        assertEquals(6, end.length);
        assertArrayEquals(b(0x01, 0xB0, 0xAB, 0xAB, 0xFD), java.util.Arrays.copyOf(end, 5));
        int x = 0;
        for (int i = 0; i < 3; i++) for (byte v : frames.get(i)) x ^= v & 0xFF;
        assertEquals(x, end[5] & 0xFF);
    }

    @Test public void commandeLongueVide() {
        List<byte[]> frames = GloryFitProCommands.chunked(0xB2, new byte[0], 15);
        assertEquals(2, frames.size());
        assertArrayEquals(b(0x01, 0xB2, 0xAB, 0xAB, 0x00), frames.get(0));
        assertArrayEquals(b(0x01, 0xB2, 0xAB, 0xAB, 0xFD, 0x01 ^ 0xB2), frames.get(1));
    }

    @Test(expected = IllegalArgumentException.class) public void commandeTropLongue() {
        GloryFitProCommands.chunked(0xB0, new byte[254], 1);
    }

    @Test public void activerLesNotifications() {
        List<byte[]> frames = GloryFitProCommands.enableNotifications(true, true, 15);
        assertEquals(2, frames.size());
        assertArrayEquals(b(0x01, 0xB2, 0xAB, 0xAB, 0x00, 0xAB, 0x01, 0x01, 0x01, 0xAB, 0x02, 0x01, 0x01), frames.get(0));
    }

    @Test public void notification() throws Exception {
        List<byte[]> frames = GloryFitProCommands.notification("A21", "Seraya", "Bonjour é", 7, 239);
        assertEquals(2, frames.size());
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        expected.write(b(0x01, 0xB0, 0xAB, 0xAB, 0x00));
        expected.write(b(0xAB, 0x01, 6));
        expected.write("A21".getBytes(StandardCharsets.UTF_16BE));
        expected.write(b(0xAB, 0x03, 18));
        expected.write("Bonjour é".getBytes(StandardCharsets.UTF_16BE));
        expected.write(b(0xAB, 0x04, 0x01, 0x07));
        expected.write(b(0xAB, 0x07, 12));
        expected.write("Seraya".getBytes(StandardCharsets.UTF_16BE));
        expected.write(b(0xAB, 0x08, 0x01, 0x01, 0xAB, 0x09, 0x01, 0x01));
        assertArrayEquals(expected.toByteArray(), frames.get(0));
    }

    @Test public void notificationSansTitreEtTexteCoupe() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 200; i++) longText.append('a');
        List<byte[]> frames = GloryFitProCommands.notification("A21", "", longText.toString(), 1, 239);
        byte[] first = frames.get(0);
        // 5 d'en-tête, champ appli (3 + 6), puis le champ texte : ab 03 f0 (240 octets = 120 caractères).
        assertEquals(0xAB, first[14] & 0xFF);
        assertEquals(0x03, first[15] & 0xFF);
        assertEquals(240, first[16] & 0xFF);
        int total = 0;
        for (int i = 0; i < frames.size() - 1; i++) total += frames.get(i).length - 5;
        // appli 9 + texte 243 + numéro 4 + type 4 + vibration 4, pas de champ titre.
        assertEquals(9 + 243 + 4 + 4 + 4, total);
    }

    @Test public void texteCoupeSansCasserUnCaractereDouble() {
        String smile = new String(Character.toChars(0x1F600));
        assertEquals(2, GloryFitProCommands.utf16("a" + smile, 2).length);
        assertEquals(6, GloryFitProCommands.utf16("a" + smile, 3).length);
        assertEquals(0, GloryFitProCommands.utf16(null, 5).length);
    }
}
