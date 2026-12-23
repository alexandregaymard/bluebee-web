package fr.bluebee.sonner;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dernière position connue de chaque balise : celle du téléphone au moment où il la captait.
 * Tout reste dans le téléphone. Fil principal uniquement.
 */
class Positions {
    static class Place {
        double lat, lon;
        float accuracy;
        long at;
    }

    /** Un signal et une position ne sont associés que s'ils sont séparés de moins que cela. */
    private static final long MATCH_MS = 30_000;
    private static final float MAX_ACCURACY_M = 500;

    static final int HOME_RADIUS_M = 100;

    static final Set<Runnable> listeners = new LinkedHashSet<>();
    /** Balises connectées : elles ne s'annoncent plus, mais elles sont forcément à portée. */
    static final Set<String> connected = new HashSet<>();

    private static final Map<String, Place> places = new HashMap<>();
    private static final Map<String, Long> sightings = new HashMap<>();
    private static final Set<String> unsaved = new HashSet<>();
    private static Location lastFix;

    private static SharedPreferences store(Context c) {
        return c.getApplicationContext().getSharedPreferences("positions", Context.MODE_PRIVATE);
    }

    static Place get(Context c, String address) {
        Place p = places.get(address);
        if (p != null) return p;
        String s = store(c).getString(address, null);
        if (s == null) return null;
        String[] v = s.split(",");
        p = new Place();
        p.lat = Double.parseDouble(v[0]);
        p.lon = Double.parseDouble(v[1]);
        p.accuracy = Float.parseFloat(v[2]);
        p.at = Long.parseLong(v[3]);
        places.put(address, p);
        return p;
    }

    private static long age(Location l) {
        return SystemClock.elapsedRealtime() - l.getElapsedRealtimeNanos() / 1_000_000;
    }

    static void sighted(Context c, String address) {
        sightings.put(address, SystemClock.elapsedRealtime());
        if (lastFix != null && age(lastFix) < MATCH_MS && update(c, address, lastFix)) changed();
    }

    static void fix(Context c, Location l) {
        if (!l.hasAccuracy() || l.getAccuracy() > MAX_ACCURACY_M || age(l) > MATCH_MS) return;
        lastFix = l;
        long now = SystemClock.elapsedRealtime();
        for (String a : connected) sightings.put(a, now);
        boolean any = false;
        for (Map.Entry<String, Long> e : sightings.entrySet()) {
            if (now - e.getValue() < MATCH_MS) any |= update(c, e.getKey(), l);
        }
        if (any) changed();
    }

    private static boolean update(Context c, String address, Location l) {
        Place p = get(c, address);
        boolean first = p == null;
        long now = System.currentTimeMillis();
        if (first) p = new Place();
        float[] d = new float[1];
        if (!first) Location.distanceBetween(p.lat, p.lon, l.getLatitude(), l.getLongitude(), d);
        // Une mesure moins précise qui confirme l'ancienne ne doit pas la dégrader.
        boolean confirms = !first && l.getAccuracy() > p.accuracy && d[0] <= l.getAccuracy();
        boolean visible = first || now - p.at > 10_000 || !confirms && d[0] > 5;
        if (!confirms) {
            p.lat = l.getLatitude();
            p.lon = l.getLongitude();
            p.accuracy = l.getAccuracy();
        }
        p.at = now;
        places.put(address, p);
        unsaved.add(address);
        if (first) flush(c);
        return visible;
    }

    // --- Maison ---

    private static final String HOME = "maison";

    static boolean hasHome(Context c) { return store(c).contains(HOME); }

    static void clearHome(Context c) { store(c).edit().remove(HOME).apply(); }

    /** Renvoie faux si la position actuelle est inconnue ou trop vague. */
    static boolean setHomeHere(Context c) {
        if (lastFix == null || age(lastFix) > 2 * 60_000 || lastFix.getAccuracy() > HOME_RADIUS_M) return false;
        store(c).edit().putString(HOME, lastFix.getLatitude() + "," + lastFix.getLongitude()).apply();
        return true;
    }

    static boolean atHome(Context c, String address) {
        Place p = get(c, address);
        String s = store(c).getString(HOME, null);
        if (p == null || s == null) return false;
        String[] v = s.split(",");
        float[] d = new float[1];
        Location.distanceBetween(p.lat, p.lon, Double.parseDouble(v[0]), Double.parseDouble(v[1]), d);
        return d[0] <= HOME_RADIUS_M;
    }

    static void changed() {
        for (Runnable r : new HashSet<>(listeners)) r.run();
    }

    static void flush(Context c) {
        if (unsaved.isEmpty()) return;
        SharedPreferences.Editor e = store(c).edit();
        for (String a : unsaved) {
            Place p = places.get(a);
            if (p != null) e.putString(a, p.lat + "," + p.lon + "," + p.accuracy + "," + p.at);
        }
        e.apply();
        unsaved.clear();
    }

    static void forget(Context c, String address) {
        places.remove(address);
        sightings.remove(address);
        unsaved.remove(address);
        store(c).edit().remove(address).apply();
    }

    /** « aujourd'hui à 17:36, à 12 m près » */
    static String describe(Place p) {
        Calendar then = Calendar.getInstance(), now = Calendar.getInstance();
        then.setTimeInMillis(p.at);
        boolean today = then.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR);
        String pattern = today ? "'aujourd''hui à' HH:mm" : "'le' d MMM yyyy 'à' HH:mm";
        return new SimpleDateFormat(pattern, Locale.FRANCE).format(new Date(p.at))
                + ", à " + Math.max(1, Math.round(p.accuracy)) + " m près";
    }
}
