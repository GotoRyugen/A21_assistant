package fr.a21assistant.devices;

import org.junit.Test;

import static org.junit.Assert.*;

public class VendorFaultTest {
    private static Throwable withTrace(RuntimeException error, String... owners) {
        StackTraceElement[] trace = new StackTraceElement[owners.length];
        for (int i = 0; i < owners.length; i++) {
            trace[i] = new StackTraceElement(owners[i], "m" + i, null, i + 1);
        }
        error.setStackTrace(trace);
        return error;
    }

    /** La panne du 22/12 : le SDK lit l'octet 8 d'une réponse de 7 octets. */
    @Test public void reponseTropCourteLueParLeSdk() {
        Throwable t = withTrace(new ArrayIndexOutOfBoundsException("length=7; index=8"),
                "com.oudmon.ble.base.communication.bigData.resp.VolumeControlResponse",
                "com.oudmon.ble.base.bluetooth.LargeDataParser",
                "com.oudmon.ble.base.bluetooth.QCBluetoothCallbackBigDataCloneReceiver",
                "androidx.localbroadcastmanager.content.LocalBroadcastManager",
                "android.os.Handler");
        assertTrue(VendorFault.fromVendor(t));
        assertEquals("ArrayIndexOutOfBoundsException : length=7; index=8 dans VolumeControlResponse.m0",
                VendorFault.describe(t));
    }

    @Test public void erreurJavaAppeleeParLeSdk() {
        Throwable t = withTrace(new NullPointerException(),
                "java.util.Arrays", "com.oudmon.ble.base.communication.utils.ByteUtil", "android.os.Looper");
        assertTrue(VendorFault.fromVendor(t));
    }

    /** Une erreur du code d'A21 reste une erreur d'A21, même si c'est le SDK qui l'appelait. */
    @Test public void erreurDuCodeA21AppeleParLeSdk() {
        Throwable t = withTrace(new IllegalStateException("x"),
                "fr.a21assistant.GlassesLink", "com.oudmon.ble.base.bluetooth.LargeDataParser", "android.os.Handler");
        assertFalse(VendorFault.fromVendor(t));
    }

    @Test public void erreurSansLeSdk() {
        assertFalse(VendorFault.fromVendor(withTrace(new IllegalStateException("x"),
                "android.view.View", "fr.a21assistant.MainActivity")));
        assertFalse(VendorFault.fromVendor(withTrace(new IllegalStateException("x"),
                "androidx.localbroadcastmanager.content.LocalBroadcastManager", "com.oudmon.ble.base.bluetooth.BleAction")));
    }

    @Test public void tracesVidesOuAbsentes() {
        assertFalse(VendorFault.fromVendor(null));
        assertFalse(VendorFault.fromVendor(withTrace(new RuntimeException())));
        assertFalse(VendorFault.fromVendor(withTrace(new RuntimeException(), "android.os.Looper", "java.lang.reflect.Method")));
        assertEquals("erreur inconnue", VendorFault.describe(null));
        assertEquals("RuntimeException", VendorFault.describe(withTrace(new RuntimeException())));
    }
}
