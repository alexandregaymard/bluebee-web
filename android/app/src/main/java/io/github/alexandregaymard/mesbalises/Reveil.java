package io.github.alexandregaymard.mesbalises;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * Réveille régulièrement la surveillance, même quand Android met le téléphone en veille profonde.
 * Si elle a disparu (redémarrage, arrêt par Android), propose de la reprendre : sans l'autorisation
 * « position toujours », seule l'ouverture de l'application permet de la relancer.
 */
public class Reveil extends BroadcastReceiver {
    private static final String CHANNEL = "reprise";
    private static final int ID = 4;

    @Override public void onReceive(Context c, Intent i) {
        if (Veille.current != null) Veille.current.woken();
        else if (Veille.expected(c)) remind(c);
    }

    private static PendingIntent intent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Reveil.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void in(Context c, long delay) {
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delay, intent(c));
    }

    static void cancel(Context c) { c.getSystemService(AlarmManager.class).cancel(intent(c)); }

    static void remind(Context c) {
        NotificationManager notifications = c.getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Surveillance interrompue",
                NotificationManager.IMPORTANCE_DEFAULT));
        notifications.notify(ID, new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.abeille)
                .setColor(c.getColor(R.color.primaire))
                .setContentTitle("Surveillance interrompue")
                .setContentText("Touchez pour reprendre la surveillance des balises.")
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
                .build());
    }

    static void forget(Context c) { c.getSystemService(NotificationManager.class).cancel(ID); }
}
