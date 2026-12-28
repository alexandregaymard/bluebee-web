package io.github.alexandregaymard.mesbalises;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Dernier niveau de batterie connu de chaque balise, et alerte quand il devient faible. */
class Batterie {
    static final int LOW = 20;
    /** Au-dessus, la balise a été rechargée : l'alerte pourra resservir. */
    private static final int RECHARGED = 30;
    private static final long HOUR_MS = 3_600_000L, CHECK_EVERY_MS = 12 * HOUR_MS;
    private static final String CHANNEL = "batterie";
    private static final int ID = 3;

    private static SharedPreferences saved(Context c) { return c.getSharedPreferences("balises", Context.MODE_PRIVATE); }

    /** Pourcentage, ou -1 s'il n'a jamais été lu. */
    static int level(Context c, String address) { return saved(c).getInt("batterie:" + address, -1); }

    static boolean low(Context c, String address) {
        int l = level(c, address);
        return l >= 0 && l <= LOW;
    }

    static boolean due(Context c, String address) {
        long age = System.currentTimeMillis() - saved(c).getLong("batterieLe:" + address, 0);
        return due(age, low(c, address), Ecoute.visible(), enabled(c));
    }

    /** Chaque lecture coûte un peu à la balise : souvent seulement si l'écran est regardé, ou si une recharge est attendue. */
    static boolean due(long age, boolean low, boolean visible, boolean enabled) {
        if (!enabled && !visible) return false;
        return age < 0 || age > (low || visible ? HOUR_MS : CHECK_EVERY_MS);
    }

    /** Heure ou date du relevé quand il n'est plus frais, sinon rien. */
    static String age(Context c, String address) {
        long at = saved(c).getLong("batterieLe:" + address, 0);
        long age = System.currentTimeMillis() - at;
        if (at == 0 || age >= 0 && age < HOUR_MS) return "";
        return new SimpleDateFormat(age >= 0 && age < CHECK_EVERY_MS ? " 'à' HH:mm" : " 'le' d MMM", Locale.FRANCE).format(new Date(at));
    }

    static boolean enabled(Context c) { return saved(c).getBoolean("alerteBatterie", true); }

    static void enable(Context c, boolean on) { saved(c).edit().putBoolean("alerteBatterie", on).apply(); }

    static void forget(Context c, String address) {
        saved(c).edit().remove("batterie:" + address).remove("batterieLe:" + address).remove("batterieDite:" + address).apply();
        c.getSystemService(NotificationManager.class).cancel(address, ID);
    }

    static void record(Context c, String address, int level) {
        if (level < 0 || level > 100) return;
        SharedPreferences s = saved(c);
        boolean told = s.getBoolean("batterieDite:" + address, false);
        SharedPreferences.Editor e = s.edit().putInt("batterie:" + address, level)
                .putLong("batterieLe:" + address, System.currentTimeMillis());
        NotificationManager notifications = c.getSystemService(NotificationManager.class);
        if (level >= RECHARGED) {
            e.putBoolean("batterieDite:" + address, false);
            notifications.cancel(address, ID);
        } else if (level <= LOW && !told && enabled(c)) {
            e.putBoolean("batterieDite:" + address, true);
            String name = s.getString("nom:" + address, "Balise");
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Batterie faible",
                    NotificationManager.IMPORTANCE_DEFAULT));
            notifications.notify(address, ID, new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.abeille)
                    .setColor(c.getColor(R.color.primaire))
                    .setContentTitle(name + " : batterie faible (" + level + " %)")
                    .setContentText("Rechargez la balise avec un câble micro-USB.")
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
                    .build());
        }
        e.apply();
        Positions.changed();
    }
}
