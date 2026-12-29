package io.github.alexandregaymard.mesbalises;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.location.Location;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Surveillance écran éteint : écoute les balises, enregistre leur position et alerte quand l'une disparaît.
 * Démarrée depuis l'écran de l'application : la position « pendant l'utilisation » suffit alors.
 * Si elle disparaît, Reveil propose de la reprendre.
 */
@SuppressLint("MissingPermission") // MainActivity vérifie les autorisations avant de démarrer.
public class Veille extends Service {
    private static final String STOP = "arreter", ONGOING = "surveillance", ALERT = "eloignement";
    private static final int ONGOING_ID = 1, ALERT_ID = 2;
    private static final long TICK_MS = 10_000;
    private static final long SCAN_RETRY_MS = 30_000;
    /** Téléphone endormi : réveil régulier, sinon l'écoute devient sourde et le retour d'une balise passe inaperçu.
     * En veille profonde, Android espace ces réveils d'une dizaine de minutes. */
    private static final long WAKE_MS = 3 * 60_000;
    private static final long CHECK_TIMEOUT_MS = 60_000, CHECK_RETRY_MS = 3_600_000;
    /** Temps d'écoute après un réveil, et temps pour trancher un doute. */
    private static final long LISTEN_MS = 12_000, DECIDE_MS = 50_000;
    /** Sans mouvement pendant ce temps, on cesse de suivre la position de près. */
    private static final long STILL_MS = 3 * 60_000;
    private static final long REST_MS = 5 * 60_000, REST_BLIND_MS = 60_000;

    static Veille current;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Presence> presences = new HashMap<>();
    private SharedPreferences saved;
    private NotificationManager notifications;
    private PowerManager.WakeLock awake;
    private Locator locator;
    private SensorManager sensors;
    private Sensor motion;
    private boolean motionArmed;
    private long tickAt, awakeUntil;
    private BluetoothLeScanner scanner;
    private long scanAt;
    private String status = "";
    private Location anchor;
    private long anchorAt;
    private final Map<String, Long> checked = new HashMap<>();
    private Beacon checking;
    private long checkingAt;

    static boolean wanted(Context c) { return prefs(c).getBoolean("veille", false); }

    /** Demandée, et pas mise en pause par « Quitter ». */
    static boolean expected(Context c) { return wanted(c) && !prefs(c).getBoolean("pause", false); }

    static boolean alerts(Context c, String address) { return prefs(c).getBoolean("alerte:" + address, true); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("balises", MODE_PRIVATE); }

    static void start(Context c) {
        prefs(c).edit().putBoolean("veille", true).remove("pause").apply();
        c.startForegroundService(new Intent(c, Veille.class));
    }

    static void stop(Context c) {
        prefs(c).edit().putBoolean("veille", false).apply();
        c.stopService(new Intent(c, Veille.class));
    }

    /** Coupe la surveillance jusqu'à la prochaine ouverture de l'application. */
    static void pause(Context c) {
        prefs(c).edit().putBoolean("pause", true).apply();
        c.stopService(new Intent(c, Veille.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        current = this;
        saved = prefs(this);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(ONGOING, "Surveillance en cours", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel alert = new NotificationChannel(ALERT, "Balise qui s'éloigne", NotificationManager.IMPORTANCE_HIGH);
        alert.enableVibration(true);
        notifications.createNotificationChannel(alert);
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MesBalises:veille");
        awake.setReferenceCounted(false);
        sensors = getSystemService(SensorManager.class);
        motion = sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
        locator = new Locator(this, this::moved);
        Journal.add("Surveillance démarrée.");
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stop(this);
            return START_NOT_STICKY;
        }
        int type = Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : 0;
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ONGOING_ID, ongoing("Démarrage…"), type);
            else startForeground(ONGOING_ID, ongoing("Démarrage…"));
        } catch (SecurityException | IllegalStateException e) {
            // Relancée par Android sans que l'application soit à l'écran : la position lui est refusée.
            Journal.add("Reprise refusée par Android.");
            Reveil.remind(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        Reveil.forget(this);
        status = "";
        reload();
        return START_STICKY;
    }

    /** Relit la liste des balises. */
    void reload() {
        Set<String> addresses = saved.getStringSet("adresses", new HashSet<>());
        for (String gone : new HashSet<>(presences.keySet())) {
            if (!addresses.contains(gone)) {
                presences.remove(gone);
                notifications.cancel(gone, ALERT_ID);
            }
        }
        boolean added = false;
        for (String a : addresses) added |= presences.putIfAbsent(a, new Presence()) == null;
        if (added) stopScan(); // Les filtres doivent inclure la nouvelle balise.
        tick();
        Positions.changed();
    }

    @Override public void onDestroy() {
        current = null;
        if (checking != null) checking.close();
        Positions.changed();
        main.removeCallbacksAndMessages(null);
        Reveil.cancel(this);
        if (motionArmed) sensors.cancelTriggerSensor(moving, motion);
        Positions.still = false;
        stopScan();
        locator.stop();
        awake.release();
        Positions.flush(this);
        Journal.add("Surveillance arrêtée.");
    }

    private void tick() {
        main.removeCallbacks(ticking);
        long now = SystemClock.elapsedRealtime();
        BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bluetooth == null ? null : bluetooth.getAdapter();
        String problem = adapter == null || !adapter.isEnabled() ? "En pause : activez le Bluetooth."
                : !Locator.enabled(this) ? "En pause : activez la localisation."
                : presences.isEmpty() ? "Aucune balise enregistrée." : null;
        if (problem != null) stopScan();
        else if (scanner == null || now - scanAt > Ecoute.RESTART_MS) startScan(adapter, now);
        boolean listening = scanner != null;
        // Un tour en retard veut dire que le téléphone dormait : son silence ne prouve rien.
        boolean slept = tickAt > 0 && now - tickAt > 3 * TICK_MS;
        tickAt = now;
        int near = 0;
        boolean stayAwake = false;
        for (Map.Entry<String, Presence> e : presences.entrySet()) {
            String address = e.getKey();
            Presence p = e.getValue();
            if (Positions.isConnected(address)) seen(address);
            else if (!listening) p.reset();
            if (slept || Positions.isConnecting(address)) p.deaf(now);
            if (p.left(now)) left(address);
            if (p.doubtful(now) || p.returning(now)) stayAwake(DECIDE_MS);
            if (p.near) near++;
            // À la maison, un départ de la balise seule n'alerte pas : le téléphone peut dormir.
            stayAwake |= p.near && alerts(this, address) && !Positions.atHome(this, address);
        }
        // Sans cela, le téléphone en poche s'endort et ne remarque pas le silence d'une balise.
        if (stayAwake) stayAwake(Presence.AWAY_MS + 3 * TICK_MS);
        else if (now >= awakeUntil) awake.release();
        Reveil.in(this, WAKE_MS);

        if (near == 0) {
            Positions.still = false;
            locator.stop();
            anchor = null;
        } else if (anchor != null && now - anchorAt > STILL_MS) {
            rest();
        } else {
            Positions.still = false;
            locator.start(true, 15_000);
        }
        checkBattery(adapter, listening, now);
        Positions.flush(this);
        show(problem != null ? problem : !listening ? "Android refuse la recherche, nouvel essai…"
                : near + " sur " + presences.size() + " à portée");
        main.postDelayed(ticking, TICK_MS);
    }

    private void stayAwake(long ms) {
        long until = SystemClock.elapsedRealtime() + ms;
        if (until <= awakeUntil) return;
        awakeUntil = until;
        awake.acquire(ms);
    }

    /** Téléphone immobile : le GPS s'éteint et le capteur de mouvement, qui ne consomme presque rien, prend le relais. */
    private void rest() {
        if (motion != null && !motionArmed) motionArmed = sensors.requestTriggerSensor(moving, motion);
        Positions.still = motionArmed;
        locator.start(false, motionArmed ? REST_MS : REST_BLIND_MS);
    }

    private final TriggerEventListener moving = new TriggerEventListener() {
        @Override public void onTrigger(TriggerEvent e) {
            motionArmed = false;
            anchor = null;
            stayAwake(DECIDE_MS);
            tick();
        }
    };

    /** Se connecte brièvement à chaque balise proche pour lire sa batterie, quand Batterie.due le demande. */
    private void checkBattery(BluetoothAdapter adapter, boolean listening, long now) {
        if (checking != null) {
            if (now - checkingAt > CHECK_TIMEOUT_MS) checking.close();
            if (checking.connecting || checking.ready) return;
            checking = null;
        }
        if (!listening) return;
        for (Map.Entry<String, Presence> e : presences.entrySet()) {
            String address = e.getKey();
            Long tried = checked.get(address);
            if (!e.getValue().near || Positions.isConnected(address) || !Batterie.due(this, address)
                    || tried != null && now - tried < CHECK_RETRY_MS) continue;
            checked.put(address, now);
            checkingAt = now;
            checking = new Beacon(this, adapter, address, name(address), new Beacon.Listener() {
                @Override public void changed(Beacon b) { if (b.ready && b.battery >= 0) b.disconnect(); }
                @Override public void message(String text) { }
                @Override public void log(String text) { Journal.add(text); }
            });
            checking.batteryOnly = true;
            checking.connect();
            return;
        }
    }

    private final Runnable ticking = this::tick;

    /** Appelé par Reveil, au plus toutes les 3 minutes. */
    void woken() {
        stayAwake(LISTEN_MS);
        if (scanner != null && SystemClock.elapsedRealtime() - scanAt > WAKE_MS / 2) stopScan(); // tick() la relance.
        tick();
    }

    private void moved(Location l) {
        if (anchor == null || anchor.distanceTo(l) > Math.max(50, 1.5f * l.getAccuracy())) {
            anchor = l;
            anchorAt = SystemClock.elapsedRealtime();
            main.removeCallbacks(ticking);
            main.post(ticking);
        }
    }

    void seen(String address) {
        Presence p = presences.get(address);
        if (p == null) return;
        Positions.sighted(this, address);
        boolean arrived = p.seen(SystemClock.elapsedRealtime());
        if (p.returning(SystemClock.elapsedRealtime())) stayAwake(DECIDE_MS);
        if (arrived) {
            Journal.add(name(address) + " : à portée");
            Positions.changed();
            notifications.cancel(address, ALERT_ID);
            main.removeCallbacks(ticking);
            main.post(ticking);
        }
    }

    private void left(String address) {
        Journal.add(name(address) + " : plus de signal");
        Positions.left(this, address);
        Positions.changed();
        if (!alerts(this, address)) {
            Journal.add("Pas d'alerte : désactivée pour cette balise.");
            return;
        }
        if (Positions.atHome(this, address)) {
            Journal.add("Pas d'alerte : dernière position à la maison.");
            return;
        }
        Intent map = new Intent(this, MapActivity.class).putExtra(MapActivity.ADDRESS, address);
        notifications.notify(address, ALERT_ID, new Notification.Builder(this, ALERT)
                .setSmallIcon(R.drawable.abeille)
                .setColor(getColor(R.color.primaire))
                .setContentTitle(name(address) + " n'est plus à portée")
                .setContentText(Batterie.low(this, address) ? "Sa batterie était faible. Touchez pour voir sa dernière position."
                        : "Touchez pour voir sa dernière position.")
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this, address.hashCode(), map,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
        boolean blocked = !notifications.areNotificationsEnabled()
                || notifications.getNotificationChannel(ALERT).getImportance() == NotificationManager.IMPORTANCE_NONE;
        Journal.add(blocked ? "Alerte bloquée par les réglages d'Android." : "Alerte envoyée.");
    }

    private String name(String address) { return saved.getString("nom:" + address, "Balise"); }

    private void show(String s) {
        if (s.equals(status)) return;
        status = s;
        notifications.notify(ONGOING_ID, ongoing(s));
    }

    private Notification ongoing(String s) {
        return new Notification.Builder(this, ONGOING)
                .setSmallIcon(R.drawable.abeille)
                .setColor(getColor(R.color.primaire))
                .setContentTitle("Surveillance des balises")
                .setContentText(s)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "Arrêter", PendingIntent.getService(this, 0,
                        new Intent(this, Veille.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
    }

    // --- Recherche ---

    private void startScan(BluetoothAdapter adapter, long now) {
        if (now - scanAt < SCAN_RETRY_MS && scanner == null && scanAt > 0) return;
        stopScan();
        scanAt = now;
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) return;
        // Sans filtre, Android suspend la recherche dès que l'écran s'éteint.
        List<ScanFilter> filters = new ArrayList<>();
        for (String a : presences.keySet()) filters.add(new ScanFilter.Builder().setDeviceAddress(a).build());
        filters.add(new ScanFilter.Builder().setDeviceName("bluebeemin").build()); // Nom d'origine, au cas où.
        Log.i("MesBalises", "Écoute de surveillance relancée");
        scanner.startScan(filters, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), scanCallback);
    }

    private void stopScan() {
        scanAt = 0;
        if (scanner == null) return;
        try {
            scanner.stopScan(scanCallback);
        } catch (IllegalStateException e) { // Bluetooth déjà coupé.
            Journal.add("Arrêt de la recherche : " + e.getMessage());
        }
        scanner = null;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { seen(r.getDevice().getAddress()); }

        @Override public void onScanFailed(int error) {
            Journal.add("Surveillance : recherche refusée, code " + error);
            scanner = null;
            scanAt = SystemClock.elapsedRealtime();
        }
    };
}
