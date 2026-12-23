package fr.a21assistant.devices;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.Assert.*;

public class GloryFitProHealthTest {
    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    private static void bytes(ByteArrayOutputStream out, byte[] data) {
        out.write(data, 0, data.length);
    }

    private static void u16(ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static void u32(ByteArrayOutputStream out, long v) {
        out.write((int) ((v >>> 24) & 0xFF));
        out.write((int) ((v >>> 16) & 0xFF));
        out.write((int) ((v >>> 8) & 0xFF));
        out.write((int) (v & 0xFF));
    }

    private static final long START = 1_765_200_000L; // dans la fenêtre 2020–2033

    @Test public void mesuresParMinute() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        u16(body, 1);            // index
        u32(body, START);        // début
        // enregistrement 1 : décalage 0 ; champs pas (bit 1), cœur (bit 7), SpO₂ (bit 9)
        u16(body, 0);
        body.write(0xC1);        // octet bas : bits 1 et 7 + marqueur de suite (0x80)
        body.write(0x01);        // octet haut : bit 9
        body.write(10);          // pas
        body.write(72);          // cœur
        body.write(98);          // SpO₂
        // enregistrement 2 : décalage 1 min ; pas (bit 1) et distance (bit 3, deux octets)
        u16(body, 1);
        body.write(0x05);        // bits 1 et 3
        body.write(20);          // pas
        u16(body, 300);          // distance 300 m

        List<GloryFitProHealth.Minute> minutes = GloryFitProHealth.decodeMinutes(body.toByteArray());
        assertEquals(2, minutes.size());
        GloryFitProHealth.Minute first = minutes.get(0);
        assertEquals(START, first.epoch);
        assertEquals(10, first.steps);
        assertEquals(72, first.heartRate);
        assertEquals(98, first.spo2);
        GloryFitProHealth.Minute second = minutes.get(1);
        assertEquals(START + 60, second.epoch);
        assertEquals(20, second.steps);
        assertEquals(300, second.distanceMeters);

        String text = GloryFitProHealth.summarize(minutes);
        assertTrue(text, text.contains("30 pas"));
        assertTrue(text, text.contains("cœur 72"));
        assertTrue(text, text.contains("SpO₂ 98"));
    }

    @Test public void tensionSurDeuxChamps() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        u16(body, 0);
        u32(body, START);
        u16(body, 0);
        // bit 17 = tension (systolique, diastolique). bit17 → octet 3 du masque, valeur 0x10000.
        body.write(0x80);        // octet 0 : marqueur de suite
        body.write(0x80);        // octet 1 : marqueur de suite
        body.write(0x01);        // octet 2 : bit 17
        body.write(120);         // systolique
        body.write(80);          // diastolique
        List<GloryFitProHealth.Minute> minutes = GloryFitProHealth.decodeMinutes(body.toByteArray());
        assertEquals(1, minutes.size());
        assertEquals(120, minutes.get(0).systolic);
        assertEquals(80, minutes.get(0).diastolic);
    }

    @Test public void champTronqueArreteProprement() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        u16(body, 0);
        u32(body, START);
        u16(body, 0);
        body.write(0x09);        // bits 1 (pas) et 4 (cœur repos)
        body.write(15);          // pas, mais le champ « cœur repos » manque
        List<GloryFitProHealth.Minute> minutes = GloryFitProHealth.decodeMinutes(body.toByteArray());
        // L'enregistrement est gardé avec ce qui a pu être lu ; pas de dépassement de tableau.
        assertEquals(1, minutes.size());
        assertEquals(15, minutes.get(0).steps);
    }

    @Test public void bodyTropCourt() {
        assertTrue(GloryFitProHealth.decodeMinutes(null).isEmpty());
        assertTrue(GloryFitProHealth.decodeMinutes(b(0x00, 0x01, 0x69)).isEmpty());
        assertEquals("aucune mesure sur la période", GloryFitProHealth.summarize(GloryFitProHealth.decodeMinutes(null)));
    }

    @Test public void phasesDeSommeil() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        bytes(body, b(0x00, 0x00, 0x02)); // en-tête de 3 octets, 2 enregistrements
        u32(body, START);
        u16(body, 120);
        body.write(1);                    // profond
        u32(body, START + 120 * 60);
        u16(body, 300);
        body.write(2);                    // léger
        List<GloryFitProHealth.Sleep> phases = GloryFitProHealth.decodeSleep(body.toByteArray());
        assertEquals(2, phases.size());
        assertEquals(START, phases.get(0).epoch);
        assertEquals(120, phases.get(0).minutes);
        assertEquals("profond", phases.get(0).stageLabel());
        assertEquals("léger", phases.get(1).stageLabel());
    }

    @Test public void sommeilVide() {
        assertTrue(GloryFitProHealth.decodeSleep(null).isEmpty());
        assertTrue(GloryFitProHealth.decodeSleep(b(0x00, 0x00, 0x00)).isEmpty());
    }
}
