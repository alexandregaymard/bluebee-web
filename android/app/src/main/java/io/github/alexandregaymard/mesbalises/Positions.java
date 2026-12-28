package io.github.alexandregaymard.mesbalises;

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

    static final Set<Runnable> listeners = new LinkedHashSet<>();
    /** Balises connectées : elles ne s'annoncent plus, mais elles sont forcément à portée. */
    static final Set<Beacon> connected = new HashSet<>();

    private static final Map<String, Place> places = new HashMap<>();
    private static final Map<String, Long> sightings = new HashMap<>();
    private static final Set<String> unsaved = new HashSet<>();
    private static final Map<String, Arrets> stops = new HashMap<>();
    private static Location lastFix;
    /** Téléphone immobile : la dernière position reste valable même si elle n'est plus relevée. */
    static boolean still;
    /** Balises en cours de connexion : elles peuvent déjà s'être tues. */
    static final Set<Beacon> connecting = new HashSet<>();

    static boolean isConnecting(String address) {
        for (Beacon b : connecting) if (b.address.equals(address)) return true;
        return false;
    }

    static boolean isConnected(String address) {
        for (Beacon b : connected) if (b.address.equals(address)) return true;
        return false;
    }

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

    /** Captée récemment, ou connectée. */
    static boolean isHere(String address) {
        Long at = sightings.get(address);
        return isConnected(address) || at != null && SystemClock.elapsedRealtime() - at <= Presence.AWAY_MS;
    }

    /** Ancienneté du dernier signal, pour le journal. */
    static String lastSignal(String address) {
        Long at = sightings.get(address);
        return at == null ? "aucun signal depuis le lancement"
                : "dernier signal il y a " + (SystemClock.elapsedRealtime() - at) / 1000 + " s";
    }

    static void sighted(Context c, String address) {
        boolean back = !isHere(address);
        sightings.put(address, SystemClock.elapsedRealtime());
        if (back) changed();
        if (lastFix != null && (still || age(lastFix) < MATCH_MS) && update(c, address, lastFix)) changed();
    }

    static void fix(Context c, Location l) {
        if (!l.hasAccuracy() || l.getAccuracy() > MAX_ACCURACY_M || age(l) > MATCH_MS) return;
        lastFix = l;
        long now = SystemClock.elapsedRealtime();
        for (Beacon b : connected) sightings.put(b.address, now);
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
        stops(c, address).at(l.getLatitude(), l.getLongitude(), l.getAccuracy(), now);
        places.put(address, p);
        unsaved.add(address);
        if (first) flush(c);
        return visible;
    }

    // --- Arrêts ---

    static Arrets stops(Context c, String address) {
        Arrets a = stops.get(address);
        if (a == null) stops.put(address, a = Arrets.load(store(c).getString("arrets:" + address, "")));
        return a;
    }

    /** La balise n'est plus captée : son dernier endroit connu devient un arrêt. */
    static void left(Context c, String address) {
        stops(c, address).left();
        unsaved.add(address);
        flush(c);
    }

    static void clearStops(Context c, String address) {
        stops(c, address).clear();
        store(c).edit().remove("arrets:" + address).apply();
        changed();
    }

    // --- Maison ---

    static class Home {
        double lat, lon;
        int radius;
        String name;
    }

    private static final int HOME_RADIUS_M = 100;

    /** Maison enregistrée, ou null. */
    static Home home(Context c) {
        SharedPreferences s = store(c);
        String at = s.getString("maison", null);
        if (at == null) return null;
        String[] v = at.split(",");
        Home h = new Home();
        h.lat = Double.parseDouble(v[0]);
        h.lon = Double.parseDouble(v[1]);
        h.radius = s.getInt("maison.rayon", HOME_RADIUS_M);
        h.name = s.getString("maison.nom", "position choisie sur place");
        return h;
    }

    static void setHome(Context c, double lat, double lon, String name) {
        store(c).edit().putString("maison", lat + "," + lon).putString("maison.nom", name).apply();
    }

    static void setHomeRadius(Context c, int metres) { store(c).edit().putInt("maison.rayon", metres).apply(); }

    static void clearHome(Context c) { store(c).edit().remove("maison").remove("maison.nom").apply(); }

    /** Renvoie faux si la position actuelle est inconnue ou trop vague. */
    static boolean setHomeHere(Context c) {
        if (lastFix == null || age(lastFix) > 2 * 60_000 || lastFix.getAccuracy() > HOME_RADIUS_M) return false;
        setHome(c, lastFix.getLatitude(), lastFix.getLongitude(), "position choisie sur place");
        return true;
    }

    static boolean atHome(Context c, String address) {
        Place p = get(c, address);
        Home h = home(c);
        if (p == null || h == null) return false;
        return Arrets.inside(Arrets.metres(p.lat, p.lon, h.lat, h.lon), p.accuracy, h.radius);
    }

    /** Forme du logo de la balise. « À proximité » l'emporte sur « à la maison ». */
    static int state(Context c, String address) {
        if (isHere(address)) return Logo.NEAR;
        if (Ecoute.starting() || get(c, address) == null) return Logo.NEUTRAL;
        return atHome(c, address) ? Logo.HOME : Logo.AWAY;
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
            Arrets s = stops.get(a);
            if (s != null && !s.list.isEmpty()) e.putString("arrets:" + a, s.save());
        }
        e.apply();
        unsaved.clear();
    }

    static void forget(Context c, String address) {
        places.remove(address);
        sightings.remove(address);
        unsaved.remove(address);
        stops.remove(address);
        store(c).edit().remove(address).remove("arrets:" + address).apply();
    }

    /** « le 28 déc. de 12:10 à 14:30 » */
    static String describe(Arrets.Arret a) {
        String day = "d MMM", from = format(day, a.from), to = format(day, a.to);
        String start = format("HH:mm", a.from), end = format("HH:mm", a.to);
        if (!from.equals(to)) return "du " + from + " " + start + " au " + to + " " + end;
        return "le " + from + (start.equals(end) ? " à " + start : " de " + start + " à " + end);
    }

    private static String format(String pattern, long at) {
        return new SimpleDateFormat(pattern, Locale.FRANCE).format(new Date(at));
    }

    /** « aujourd'hui à 17:36, à 12 m près » */
    static String describe(Place p) {
        Calendar then = Calendar.getInstance(), now = Calendar.getInstance();
        then.setTimeInMillis(p.at);
        boolean today = then.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR);
        String pattern = today ? "'aujourd''hui à' HH:mm" : "'le' d MMM yyyy 'à' HH:mm";
        return format(pattern, p.at) + ", à " + Math.max(1, Math.round(p.accuracy)) + " m près";
    }
}
