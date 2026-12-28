package io.github.alexandregaymard.mesbalises;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Simule des balises pour essai.sh. Absent de l'application livrée. */
public class Essai extends BroadcastReceiver {
    private static final String[] NAMES = {"Vélo", "Voiture", "Clés"};

    private static String address(int i) { return "02:00:00:00:00:0" + (i + 1); }

    @Override public void onReceive(Context c, Intent i) {
        if (i.hasExtra("ajouter")) {
            Set<String> all = new HashSet<>();
            SharedPreferences.Editor e = c.getSharedPreferences("balises", Context.MODE_PRIVATE).edit();
            for (int n = 0; n < NAMES.length; n++) {
                all.add(address(n));
                e.putString("nom:" + address(n), NAMES[n]).putInt("couleur:" + address(n), n);
            }
            e.putStringSet("adresses", all).commit();
        } else if (i.hasExtra("reveil")) {
            new Reveil().onReceive(c, i);
        } else if (i.hasExtra("arrets")) {
            Arrets a = Positions.stops(c, address(0));
            long now = System.currentTimeMillis(), hour = 3_600_000L;
            a.clear();
            double[][] places = {{48.8530, 2.2900}, {48.8557, 2.2977}, {48.8584, 2.2945}, {48.8620, 2.2920}};
            for (int n = 0; n < places.length; n++) {
                for (int m = 0; m <= 40; m++) a.at(places[n][0], places[n][1], 12, now - (places.length - n) * 7 * hour + m * 60_000L);
            }
            Positions.changed();
        } else if (i.hasExtra("batterie")) {
            Batterie.record(c, address(i.getIntExtra("balise", 0)), i.getIntExtra("batterie", 0));
        } else if (Veille.current != null) {
            Veille.current.seen(address(i.getIntExtra("balise", 0)));
        }
    }
}
