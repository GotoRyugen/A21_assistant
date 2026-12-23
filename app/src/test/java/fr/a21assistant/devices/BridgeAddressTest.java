package fr.a21assistant.devices;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BridgeAddressTest {
    @Test public void nothingTypedClearsTheAddress() {
        assertEquals("", BridgeAddress.normalize(null));
        assertEquals("", BridgeAddress.normalize("   "));
    }

    @Test public void bareHostNameBecomesHttps() {
        assertEquals("https://mon-pc.tail1234.ts.net", BridgeAddress.normalize("mon-pc.tail1234.ts.net"));
        assertEquals("https://mon-pc.tail1234.ts.net", BridgeAddress.normalize("  HTTPS://Mon-PC.Tail1234.ts.net/  "));
    }

    @Test public void portIsKeptUnlessItIsTheDefault() {
        assertEquals("https://mon-pc.tail1234.ts.net:8443", BridgeAddress.normalize("mon-pc.tail1234.ts.net:8443"));
        assertEquals("https://mon-pc.tail1234.ts.net", BridgeAddress.normalize("https://mon-pc.tail1234.ts.net:443"));
    }

    @Test public void clearTextIsRefused() {
        assertNull(BridgeAddress.normalize("http://mon-pc.tail1234.ts.net"));
        assertNull(BridgeAddress.normalize("http://100.64.0.1:8791"));
        assertNull(BridgeAddress.normalize("ftp://mon-pc.ts.net"));
    }

    @Test public void anythingButAHostNameIsRefused() {
        assertNull(BridgeAddress.normalize("https://mon-pc.ts.net/api/ask"));
        assertNull(BridgeAddress.normalize("https://moi:secret@mon-pc.ts.net"));
        assertNull(BridgeAddress.normalize("mon-pc.ts.net?x=1"));
        assertNull(BridgeAddress.normalize("mon pc.ts.net"));
        assertNull(BridgeAddress.normalize("mon-pc.ts.net:99999"));
        assertNull(BridgeAddress.normalize("mon-pc.ts.net:abc"));
        assertNull(BridgeAddress.normalize("-pc.ts.net"));
        assertNull(BridgeAddress.normalize("https://"));
    }

    @Test public void thePhoneItselfIsNotAnInternetAddress() {
        assertNull(BridgeAddress.normalize("https://localhost"));
        assertNull(BridgeAddress.normalize("127.0.0.1:8791"));
        assertTrue(BridgeAddress.isLocal(BridgeAddress.LOCAL));
        assertFalse(BridgeAddress.isLocal("https://mon-pc.tail1234.ts.net"));
    }
}
