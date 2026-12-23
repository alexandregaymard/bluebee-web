package fr.bluebee.sonner;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.Collections;

/** Simule une balise pour essai.sh. Absent de l'application livrée. */
public class Essai extends BroadcastReceiver {
    private static final String ADDRESS = "02:00:00:00:00:01";

    @Override public void onReceive(Context c, Intent i) {
        if (i.hasExtra("ajouter")) {
            c.getSharedPreferences("balises", Context.MODE_PRIVATE).edit()
                    .putStringSet("adresses", Collections.singleton(ADDRESS)).putString("nom:" + ADDRESS, "Vélo d'essai").commit();
        } else if (Veille.current != null) {
            Veille.current.seen(ADDRESS);
        }
    }
}
