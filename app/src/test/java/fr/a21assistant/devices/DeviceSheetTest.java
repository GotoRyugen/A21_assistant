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

    @Test public void serviceMoyoungSansFabricant() {
        DeviceSheet s = new DeviceSheet();
        s.services.add("0xFEEA");
        assertTrue(s.speaksMoyoung());
        assertEquals("Moyoung (Da Fit), version non lue", s.protocol());
    }
}
