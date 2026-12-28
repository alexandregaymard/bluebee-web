package io.github.alexandregaymard.mesbalises;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArretsTest {
    private static final long MIN = 60_000;
    private final Arrets a = new Arrets();

    /** Un degré de latitude fait environ 111 km : 0,01 = 1,1 km. */
    private void stay(double lat, long from, long to) {
        for (long t = from; t <= to; t += MIN) a.at(lat, 4.8, 10, t);
    }

    @Test public void cinqMinutesFontUnArret() {
        stay(45.70, 0, 4 * MIN);
        assertEquals(0, a.list.size());
        stay(45.70, 5 * MIN, 9 * MIN);
        assertEquals(1, a.list.size());
        assertEquals(0, a.list.get(0).from);
        assertEquals(9 * MIN, a.list.get(0).to);
    }

    @Test public void unTrajetNeCompteQueSonArrivee() {
        for (int i = 0; i < 20; i++) a.at(45.70 + i * .01, 4.8, 10, i * MIN);
        assertEquals(0, a.list.size());
        a.left(); // Objet laissé là après un court passage.
        assertEquals(1, a.list.size());
        assertEquals(45.89, a.list.get(0).lat, 1e-6);
    }

    @Test public void leMemeEndroitNeSeRepetePas() {
        stay(45.70, 0, 10 * MIN);
        a.left();
        a.left();
        a.at(45.75, 4.8, 10, 11 * MIN); // Aller-retour sans s'arrêter.
        stay(45.7003, 12 * MIN, 20 * MIN);
        assertEquals(1, a.list.size());
        assertEquals(20 * MIN, a.list.get(0).to);
    }

    @Test public void unePositionVagueNeCreePasDArret() {
        stay(45.70, 0, 6 * MIN);
        a.at(45.703, 4.8, 400, 7 * MIN);
        assertEquals(1, a.list.size());
        assertEquals(45.70, a.list.get(0).lat, 1e-6);
    }

    @Test public void dixAuPlusEtRelecture() {
        for (int i = 0; i < 13; i++) stay(45 + i * .01, i * 10 * MIN, i * 10 * MIN + 6 * MIN);
        assertEquals(10, a.list.size());
        assertEquals(45.12, a.list.get(0).lat, 1e-6);
        Arrets b = Arrets.load(a.save());
        assertEquals(10, b.list.size());
        assertEquals(a.save(), b.save());
        assertEquals(0, Arrets.load("").list.size());
    }

    @Test public void zoneMaisonEtPrecision() {
        // Cas réel du 27 décembre : à 69 m du centre, à 36 m près, zone de 50 m.
        assertTrue(Arrets.inside(69, 36, 50));
        assertFalse(Arrets.inside(200, 36, 50));
        assertFalse(Arrets.inside(400, 500, 50));
        assertEquals(1112, Arrets.metres(45.70, 4.8, 45.71, 4.8), 2);
    }
}
