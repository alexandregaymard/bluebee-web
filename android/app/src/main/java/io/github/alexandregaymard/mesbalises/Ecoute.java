package io.github.alexandregaymard.mesbalises;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.HashSet;
import java.util.Set;

/** Écoute en direct tant que la liste ou la carte est à l'écran, avec ou sans surveillance. Fil principal uniquement. */
@SuppressLint("MissingPermission") // Vérifiée dans tick().
class Ecoute {
    /** Android rend sourde une recherche de plus de 5 minutes (vu sur Pixel) : on relance avant. */
    static final long RESTART_MS = 4 * 60_000;
    private static final long TICK_MS = 5_000, RETRY_MS = 30_000, FIRST_MS = 15_000;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable ticking = Ecoute::tick, closing = Ecoute::stop;
    private static final Set<String> known = new HashSet<>();
    private static Context app;
    private static BluetoothLeScanner scanner;
    private static int screens;
    private static long openedAt, startedAt, refusedAt;

    static void open(Context c) {
        app = c.getApplicationContext();
        main.removeCallbacks(closing);
        if (screens++ == 0 && scanner == null) openedAt = SystemClock.elapsedRealtime();
        tick();
    }

    static void close() {
        // Laisse le temps de passer d'un écran à l'autre : Android limite le nombre de recherches lancées.
        if (--screens == 0) main.postDelayed(closing, 2_000);
    }

    /** Vrai quand la liste ou la carte est à l'écran. */
    static boolean visible() { return screens > 0; }

    /** Vrai pendant les premières secondes, quand l'absence de signal ne veut encore rien dire. */
    static boolean starting() {
        return screens > 0 && SystemClock.elapsedRealtime() - openedAt < FIRST_MS;
    }

    private static void tick() {
        main.removeCallbacks(ticking);
        known.clear();
        known.addAll(app.getSharedPreferences("balises", Context.MODE_PRIVATE).getStringSet("adresses", new HashSet<>()));
        long now = SystemClock.elapsedRealtime();
        BluetoothManager bluetooth = app.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bluetooth == null ? null : bluetooth.getAdapter();
        if (adapter == null || !allowed() || !adapter.isEnabled()) {
            scanner = null;
        } else if (!known.isEmpty() && (scanner == null ? refusedAt == 0 || now - refusedAt > RETRY_MS : now - startedAt > RESTART_MS)) {
            if (scanner != null) scanner.stopScan(callback);
            scanner = adapter.getBluetoothLeScanner();
            startedAt = now;
            // Sans filtre : écran allumé, c'est la recherche qui a fait ses preuves avec ces balises.
            if (scanner != null) {
                scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback);
            }
        }
        Positions.changed(); // Fait vieillir « À portée » même sans nouveau signal.
        main.postDelayed(ticking, TICK_MS);
    }

    private static boolean allowed() {
        return app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                && (Build.VERSION.SDK_INT < 31
                || app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED);
    }

    private static void stop() {
        main.removeCallbacks(ticking);
        if (scanner == null) return;
        try {
            scanner.stopScan(callback);
        } catch (IllegalStateException e) { // Bluetooth déjà coupé.
            Journal.add("Arrêt de l'écoute : " + e.getMessage());
        }
        scanner = null;
    }

    private static final ScanCallback callback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            String address = r.getDevice().getAddress();
            if (!known.contains(address)) return;
            if (!Positions.isHere(address)) Journal.add("Signal reçu : " + address + "  " + r.getRssi() + " dBm");
            Positions.sighted(app, address);
            if (Veille.current != null) Veille.current.seen(address);
        }

        @Override public void onScanFailed(int error) {
            Journal.add("Écoute refusée, code " + error);
            scanner = null;
            refusedAt = SystemClock.elapsedRealtime();
        }
    };
}
