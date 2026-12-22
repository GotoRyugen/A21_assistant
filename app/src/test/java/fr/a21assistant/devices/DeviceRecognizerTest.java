package fr.a21assistant.devices;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.*;

public class DeviceRecognizerTest {
    @Test public void montreParSonService() {
        assertEquals(DeviceKind.WATCH, DeviceRecognizer.kind("Sans rapport", new int[]{0x180F, 0xFEEA}));
    }

    @Test public void montreEtLunettesParLeurNom() {
        assertEquals(DeviceKind.WATCH, DeviceRecognizer.kind("ZL54CJ", null));
        assertEquals(DeviceKind.WATCH, DeviceRecognizer.kind("BT12", new int[0]));
        assertEquals(DeviceKind.GLASSES, DeviceRecognizer.kind("M02S_1234", new int[0]));
        assertEquals(DeviceKind.GLASSES, DeviceRecognizer.kind(" m02s_aabbccddeeff ", null));
    }

    @Test public void leResteEstAutre() {
        assertEquals(DeviceKind.OTHER, DeviceRecognizer.kind("SteelSeries Arctis 9", new int[]{0x180F}));
        assertEquals(DeviceKind.OTHER, DeviceRecognizer.kind(null, null));
        assertEquals(DeviceKind.OTHER, DeviceRecognizer.kind("", new int[0]));
    }

    @Test public void uuidCourt() {
        UUID feea = UUID.fromString("0000feea-0000-1000-8000-00805f9b34fb");
        assertEquals(0xFEEA, DeviceRecognizer.short16(feea.getMostSignificantBits(), feea.getLeastSignificantBits()));
        assertEquals("0xFEEA", DeviceRecognizer.label(feea));
        UUID prive = UUID.fromString("fe010000-1234-5678-abcd-00805f9b34fb");
        assertEquals(-1, DeviceRecognizer.short16(prive.getMostSignificantBits(), prive.getLeastSignificantBits()));
        assertEquals("fe010000-1234-5678-abcd-00805f9b34fb", DeviceRecognizer.label(prive));
        // 32 bits : ce n'est pas un UUID court de 16 bits
        UUID large = UUID.fromString("1234feea-0000-1000-8000-00805f9b34fb");
        assertEquals(-1, DeviceRecognizer.short16(large.getMostSignificantBits(), large.getLeastSignificantBits()));
    }
}
