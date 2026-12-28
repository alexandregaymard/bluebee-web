package io.github.alexandregaymard.mesbalises;

import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Journal technique, commun aux écrans et à la surveillance. Fil principal uniquement. */
class Journal {
    private static final StringBuilder TEXT = new StringBuilder();
    static Runnable listener;
    private static String day = "";

    static void add(String s) {
        Log.i("MesBalises", s);
        String today = new SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(new Date());
        if (!today.equals(day)) TEXT.append("--- ").append(day = today).append(" ---\n");
        TEXT.append(new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date())).append("  ").append(s).append('\n');
        if (TEXT.length() > 40_000) TEXT.delete(0, TEXT.length() - 30_000);
        if (listener != null) listener.run();
    }

    static void clear() {
        TEXT.setLength(0);
        day = "";
        if (listener != null) listener.run();
    }

    static String text() { return TEXT.toString(); }
}
