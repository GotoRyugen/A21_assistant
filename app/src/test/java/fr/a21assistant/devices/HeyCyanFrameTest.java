package fr.a21assistant.devices;

import org.junit.Test;

import static org.junit.Assert.*;

public class HeyCyanFrameTest {
    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    /** La réponse des M02S à « combien de médias ? », relevée le 23/12. */
    @Test public void reponseCourteAuCompteDesMedias() {
        assertEquals(3, HeyCyanFrame.shortReply(b(0xBC, 0x41, 0x01, 0x00, 0xFF, 0x41, 0x03), HeyCyanFrame.GLASSES_CONTROL));
    }

    @Test public void autresTramesNeSontPasDesReponsesCourtes() {
        // Un rapport spontané (commande 0x73), deux octets de données.
        assertEquals(-1, HeyCyanFrame.shortReply(b(0xBC, 0x73, 0x02, 0x00, 0x1B, 0xD0, 0x26, 0x00), HeyCyanFrame.GLASSES_CONTROL));
        // Bonne commande, mais ce n'est pas la commande demandée.
        assertEquals(-1, HeyCyanFrame.shortReply(b(0xBC, 0x51, 0x01, 0x00, 0x00, 0x00, 0x03), HeyCyanFrame.GLASSES_CONTROL));
        // Longueur annoncée différente de la longueur réelle.
        assertEquals(-1, HeyCyanFrame.shortReply(b(0xBC, 0x41, 0x02, 0x00, 0x00, 0x00, 0x03), HeyCyanFrame.GLASSES_CONTROL));
        assertEquals(-1, HeyCyanFrame.shortReply(b(0xBD, 0x41, 0x01, 0x00, 0x00, 0x00, 0x03), HeyCyanFrame.GLASSES_CONTROL));
        assertEquals(-1, HeyCyanFrame.shortReply(null, HeyCyanFrame.GLASSES_CONTROL));
        assertEquals(-1, HeyCyanFrame.shortReply(b(0xBC, 0x41), HeyCyanFrame.GLASSES_CONTROL));
    }
}
