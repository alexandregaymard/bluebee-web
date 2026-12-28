package io.github.alexandregaymard.mesbalises;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Les derniers arrêts d'une balise, du plus récent au plus ancien. Les temps sont ceux de l'horloge, en millisecondes. */
class Arrets {
    static class Arret {
        double lat, lon;
        float accuracy;
        long from, to;
    }

    static final int MAX = 10;
    /** Rester ce temps au même endroit fait un arrêt. */
    static final long STOP_MS = 5 * 60_000;
    /** Deux relevés plus proches que cela sont le même endroit. */
    static final double SAME_M = 100;

    final List<Arret> list = new ArrayList<>();
    private Arret here;

    /** Nouveau relevé. */
    void at(double lat, double lon, float accuracy, long now) {
        if (here == null || now < here.to || !same(here, lat, lon, accuracy)) {
            here = new Arret();
            here.lat = lat;
            here.lon = lon;
            here.accuracy = accuracy;
            here.from = now;
        } else if (accuracy < here.accuracy) {
            here.lat = lat;
            here.lon = lon;
            here.accuracy = accuracy;
        }
        here.to = now;
        if (here.to - here.from >= STOP_MS) keep();
    }

    /** La balise n'est plus captée : elle est restée au dernier endroit connu, même après un court passage. */
    void left() { if (here != null) keep(); }

    private void keep() {
        Arret last = list.isEmpty() ? null : list.get(0);
        if (last == here) return;
        if (last != null && same(last, here.lat, here.lon, here.accuracy)) {
            last.to = here.to;
            here = last;
            return;
        }
        list.add(0, here);
        while (list.size() > MAX) list.remove(MAX);
    }

    void clear() {
        list.clear();
        here = null;
    }

    private static boolean same(Arret a, double lat, double lon, float accuracy) {
        return metres(a.lat, a.lon, lat, lon) <= Math.max(SAME_M, a.accuracy + accuracy);
    }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double x = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2)), y = Math.toRadians(lat2 - lat1);
        return Math.hypot(x, y) * 6_371_000;
    }

    /** Une position imprécise compte comme « dans la zone » si elle peut y être, avec 100 m de tolérance au plus. */
    static boolean inside(double metres, float accuracy, int radius) {
        return metres - Math.min(accuracy, 100) <= radius;
    }

    String save() {
        StringBuilder s = new StringBuilder();
        for (Arret a : list) {
            s.append(String.format(Locale.ROOT, "%.6f,%.6f,%.0f,%d,%d;", a.lat, a.lon, a.accuracy, a.from, a.to));
        }
        return s.toString();
    }

    static Arrets load(String saved) {
        Arrets all = new Arrets();
        for (String s : saved.split(";")) {
            String[] v = s.split(",");
            if (v.length != 5) continue;
            Arret a = new Arret();
            a.lat = Double.parseDouble(v[0]);
            a.lon = Double.parseDouble(v[1]);
            a.accuracy = Float.parseFloat(v[2]);
            a.from = Long.parseLong(v[3]);
            a.to = Long.parseLong(v[4]);
            all.list.add(a);
        }
        return all;
    }
}
