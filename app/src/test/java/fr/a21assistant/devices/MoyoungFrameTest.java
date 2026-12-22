package fr.a21assistant.devices;

import org.junit.Test;

import static org.junit.Assert.*;

public class MoyoungFrameTest {
    /** L'exemple publié par Gadgetbridge : fe ea 20 0a 31 68a3100308. */
    private static final byte[] PUBLISHED = {
            (byte) 0xFE, (byte) 0xEA, 0x20, 0x0A, 0x31, 0x68, (byte) 0xA3, 0x10, 0x03, 0x08};

    @Test public void encodeLExemplePublie() {
        byte[] data = {0x68, (byte) 0xA3, 0x10, 0x03, 0x08};
        assertArrayEquals(PUBLISHED, MoyoungFrame.encodeV2(0x31, data));
    }

    @Test public void decodeLExemplePublie() {
        MoyoungFrame f = MoyoungFrame.decodeV2(PUBLISHED);
        assertNotNull(f);
        assertEquals(0x31, f.command);
        assertArrayEquals(new byte[]{0x68, (byte) 0xA3, 0x10, 0x03, 0x08}, f.payload());
    }

    @Test public void commandeSansDonneesFaitCinqOctets() {
        byte[] p = MoyoungFrame.encodeV2(0x21, null);
        assertEquals(5, p.length);
        assertEquals("fe ea 20 05 21", MoyoungFrame.hex(p));
    }

    @Test public void grandeTrame() {
        byte[] data = new byte[300];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        byte[] p = MoyoungFrame.encodeV2(0xB9, data);
        assertEquals(0x21, p[2] & 0xFF);
        assertEquals(305 & 0xFF, p[3] & 0xFF);
        MoyoungFrame f = MoyoungFrame.decodeV2(p);
        assertNotNull(f);
        assertEquals(0xB9, f.command);
        assertArrayEquals(data, f.payload());
    }

    @Test public void refuseCeQuiNEstPasUneTrame() {
        assertNull(MoyoungFrame.decodeV2(null));
        assertNull(MoyoungFrame.decodeV2(new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20}));
        assertNull(MoyoungFrame.decodeV2(new byte[]{0x00, (byte) 0xEA, 0x20, 0x05, 0x31}));
        // taille annoncée différente de la taille reçue
        assertNull(MoyoungFrame.decodeV2(new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x09, 0x31, 0x00}));
        // octet de taille haut sous 0x20 : ce n'est pas une trame V2
        assertNull(MoyoungFrame.decodeV2(new byte[]{(byte) 0xFE, (byte) 0xEA, 0x10, 0x05, 0x31}));
    }

    @Test(expected = IllegalArgumentException.class) public void refuseUneTrameTropLongue() {
        MoyoungFrame.encodeV2(0x31, new byte[5000]);
    }

    @Test public void versionLueDansLeFabricant() {
        assertEquals(MoyoungFrame.Version.V2, MoyoungFrame.versionFromManufacturer("MOYOUNG-V2"));
        assertEquals(MoyoungFrame.Version.V2, MoyoungFrame.versionFromManufacturer(" moyoung-v2 "));
        assertEquals(MoyoungFrame.Version.V1, MoyoungFrame.versionFromManufacturer("MOYOUNG"));
        assertEquals(MoyoungFrame.Version.UNKNOWN, MoyoungFrame.versionFromManufacturer("Samsung"));
        assertEquals(MoyoungFrame.Version.UNKNOWN, MoyoungFrame.versionFromManufacturer(null));
    }
}
