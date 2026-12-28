package io.github.alexandregaymard.mesbalises;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BatterieTest {
    private static final long MIN = 60_000, HOUR = 60 * MIN;

    @Test public void deuxFoisParJourEnTempsNormal() {
        assertFalse(Batterie.due(11 * HOUR, false, false, true));
        assertTrue(Batterie.due(13 * HOUR, false, false, true));
    }

    @Test public void balisePresqueVideRechargee() {
        // Cas réel : 0 % lu à 10 h 06, balise rechargée et revenue à 11 h 37.
        assertTrue(Batterie.due(91 * MIN, true, false, true));
        assertFalse(Batterie.due(59 * MIN, true, false, true));
    }

    @Test public void applicationOuverte() {
        assertTrue(Batterie.due(2 * HOUR, false, true, true));
        assertFalse(Batterie.due(10 * MIN, false, true, true));
        assertTrue(Batterie.due(2 * HOUR, false, true, false));
    }

    @Test public void alerteCoupee() {
        assertFalse(Batterie.due(48 * HOUR, true, false, false));
    }

    @Test public void horlogeReculee() {
        assertTrue(Batterie.due(-HOUR, false, false, true));
    }
}
