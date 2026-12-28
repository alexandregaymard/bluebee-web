package io.github.alexandregaymard.mesbalises;

import static org.junit.Assert.*;
import org.junit.Test;

public class PresenceTest {
    private final Presence p = new Presence();

    @Test public void alerteUneSeuleFoisApresLeSilence() {
        assertFalse(p.left(500_000)); // Jamais vue : rien à signaler.
        assertTrue(p.seen(1_000));
        assertFalse(p.seen(2_000));
        assertFalse(p.left(92_000));
        assertTrue(p.left(92_001));
        assertFalse(p.left(200_000));
    }

    @Test public void unSignalIsoleNeRearmePas() {
        p.seen(0);
        assertTrue(p.left(100_000));
        assertFalse(p.seen(200_000));
        assertFalse(p.left(300_000));
        assertFalse(p.seen(400_000));
        assertTrue(p.seen(420_000));
        assertTrue(p.left(520_000));
    }

    @Test public void uneCoupureDuBluetoothNAlertePas() {
        p.seen(0);
        p.reset();
        assertFalse(p.left(1_000_000));
        assertTrue(p.seen(1_000_001));
    }

    @Test public void unTelephoneEndormiReecouteAvantDeConclure() {
        p.seen(0);
        p.deaf(3_600_000); // Réveil après une heure de sommeil.
        assertTrue(p.doubtful(3_600_000));
        assertFalse(p.left(3_610_000));
        assertFalse(p.seen(3_612_000)); // Toujours là.
        assertFalse(p.left(3_640_000));
        p.deaf(7_200_000);
        assertTrue(p.left(7_230_000));
        assertFalse(p.seen(7_300_000));
        assertTrue(p.returning(7_300_000));
    }
}
