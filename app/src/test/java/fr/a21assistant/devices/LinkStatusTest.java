package fr.a21assistant.devices;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LinkStatusTest {
    @Test public void linkedShowsBatteryWhenKnown() {
        assertEquals("Montre reli\u00e9e, 95 %", LinkStatus.line("Montre", false, true, false, false, 95));
        assertEquals("Lunettes reli\u00e9es", LinkStatus.line("Lunettes", true, true, false, false, -1));
    }

    @Test public void linkedWinsOverStaleFlags() {
        assertEquals("Montre reli\u00e9e, 0 %", LinkStatus.line("Montre", false, true, true, true, 0));
    }

    @Test public void absurdBatteryIsNotShown() {
        assertEquals("Montre reli\u00e9e", LinkStatus.line("Montre", false, true, false, false, 255));
    }

    @Test public void waitingThenConnectingThenNothing() {
        assertEquals("Lunettes en attente", LinkStatus.line("Lunettes", true, false, true, true, 80));
        assertEquals("Montre : connexion\u2026", LinkStatus.line("Montre", false, false, false, true, -1));
        assertEquals("Lunettes non reli\u00e9es", LinkStatus.line("Lunettes", true, false, false, false, 80));
        assertEquals("Montre non reli\u00e9e", LinkStatus.line("Montre", false, false, false, false, -1));
    }

    @Test public void stateAloneForTheHomeTiles() {
        assertEquals("reli\u00e9e, 95 %", LinkStatus.state(false, true, false, false, 95));
        assertEquals("reli\u00e9es", LinkStatus.state(true, true, false, false, -1));
        assertEquals("en attente", LinkStatus.state(true, false, true, true, 80));
        assertEquals("connexion\u2026", LinkStatus.state(false, false, false, true, -1));
        assertEquals("non reli\u00e9es", LinkStatus.state(true, false, false, false, -1));
    }

    @Test public void joinSkipsEmptyLines() {
        assertEquals("a \u00b7 b", LinkStatus.join("a", "b"));
        assertEquals("a", LinkStatus.join("a", ""));
        assertEquals("b", LinkStatus.join(null, "b"));
        assertEquals("", LinkStatus.join("", null));
    }
}
