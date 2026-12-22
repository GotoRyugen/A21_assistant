package fr.a21assistant.devices;

import org.junit.Test;

import static org.junit.Assert.*;

public class DeviceSheetTest {
    @Test public void ficheDUneMontreMoyoung() {
        DeviceSheet s = new DeviceSheet();
        s.name = "ZL54CJ";
        s.address = "00:11:22:33:44:55";
        s.kind = DeviceKind.WATCH;
        s.manufacturer = "MOYOUNG-V2";
        s.battery = 76;
        s.services.add("0x180A");
        s.services.add("0xFEEA");
        assertTrue(s.speaksMoyoung());
        assertEquals("Moyoung version 2 (Da Fit)", s.protocol());
        String texte = s.summary();
        assertTrue(texte.startsWith("ZL54CJ · Montre\n"));
        assertTrue(texte.contains("Batterie : 76 %"));
        assertTrue(texte.contains("Services : 0x180A, 0xFEEA"));
    }

    @Test public void ficheSansRien() {
        DeviceSheet s = new DeviceSheet();
        assertFalse(s.speaksMoyoung());
        assertEquals("inconnu", s.protocol());
        assertTrue(s.summary().contains("Batterie : non communiquée"));
        assertTrue(s.summary().contains("Services : aucun lu"));
        assertTrue(s.summary().startsWith("Appareil sans nom · Autre appareil"));
    }

    @Test public void montreGloryFitPro() {
        DeviceSheet s = new DeviceSheet();
        s.name = "BT12";
        s.manufacturer = "Manufacturer";
        s.model = "lark";
        s.services.add("0x55FF");
        s.services.add("0x56FF");
        assertFalse(s.speaksMoyoung());
        assertTrue(s.speaksGloryFitPro());
        assertEquals("GloryFit Pro", s.protocol());
        s.model = "";
        assertEquals("GloryFit Pro (à confirmer)", s.protocol());
    }

    @Test public void lunettesHeyCyan() {
        DeviceSheet s = new DeviceSheet();
        s.services.add("0x180A");
        s.services.add("de5bf728-d711-4e47-af26-65e3012a5dc7");
        assertTrue(s.speaksHeyCyan());
        assertEquals("HeyCyan", s.protocol());
    }

    @Test public void serviceMoyoungSansFabricant() {
        DeviceSheet s = new DeviceSheet();
        s.services.add("0xFEEA");
        assertTrue(s.speaksMoyoung());
        assertEquals("Moyoung (Da Fit), version non lue", s.protocol());
    }
}
