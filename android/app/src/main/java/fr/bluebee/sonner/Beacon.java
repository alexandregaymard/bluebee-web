package fr.bluebee.sonner;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Une balise : connexion, sonnerie, batterie. Tout l'état est manipulé sur le fil principal. */
@SuppressLint("MissingPermission") // MainActivity vérifie les autorisations avant chaque action.
@SuppressWarnings("deprecation") // Les anciennes signatures GATT marchent sur toutes les versions visées.
class Beacon {
    interface Listener {
        void changed(Beacon b);
        void message(String text);
        void log(String text);
    }

    static final int OFF = 0, SOFT = 1, LOUD = 2;
    private static final int MAX_TRIES = 3;
    /** La balise se tait d'elle-même après 3 secondes environ : on relance l'ordre tant que l'on cherche. */
    private static final long RING_REPEAT_MS = 3_000, RING_MAX_MS = 2 * 60_000;
    /** Une connexion gardée ouverte vide la batterie de la balise : on la coupe dès qu'elle ne sert plus. */
    private static final long IDLE_AFTER_RING_MS = 10_000, IDLE_MS = 30_000;
    private static final long OPERATION_TIMEOUT_MS = 10_000;
    private static final UUID IMMEDIATE_ALERT = uuid("1802"), ALERT_LEVEL = uuid("2a06"),
            BATTERY_LEVEL = uuid("2a19"), DEVICE_INFO = uuid("180a"),
            BUTTON = uuid("ffe0"), NOTIFY_CONFIG = uuid("2902");

    final String address;
    String name;
    int battery = -1;
    int level = OFF;
    boolean connecting;
    boolean ready;
    /** Connexion de contrôle : lit seulement la batterie, sans rien afficher. */
    boolean batteryOnly;

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<BooleanSupplier> operations = new ArrayDeque<>();
    private final Runnable operationTimeout = this::operationTimedOut;
    private boolean operating;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic alert;
    private int wanted = -1;
    private int tries;
    private long ringUntil;
    private final Runnable ringAgain = this::ringAgain;
    private final Runnable idle = this::idle;

    Beacon(Context context, BluetoothAdapter adapter, String address, String name, Listener listener) {
        this.context = context;
        this.adapter = adapter;
        this.address = address;
        this.name = name;
        this.listener = listener;
    }

    private void operationTimedOut() {
        listener.log(name + " : opération sans réponse");
        lost(-3);
    }

    static UUID uuid(String s) { return UUID.fromString("0000" + s + "-0000-1000-8000-00805f9b34fb"); }

    static String shorten(UUID u) {
        String s = u.toString();
        return s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb") ? "0x" + s.substring(4, 8) : s;
    }

    static String hex(byte[] v) {
        StringBuilder s = new StringBuilder();
        for (byte x : v) s.append(String.format("%02x ", x));
        return s.toString().trim();
    }

    /** Demande une sonnerie (ou l'arrêt), en se connectant d'abord si besoin. */
    void ring(int newLevel) {
        wanted = newLevel;
        if (ready) sendWanted();
        else connect();
    }

    void connect() {
        if (connecting || ready) return;
        tries = 0;
        open();
    }

    private void open() {
        tries++;
        connecting = true;
        listener.log(name + " : connexion, essai " + tries);
        gatt = adapter.getRemoteDevice(address).connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE);
        listener.changed(this);
        if (gatt == null) lost(-1);
    }

    /** Arrête la sonnerie puis coupe la liaison, ce qui économise la batterie de la balise. */
    void disconnect() {
        wanted = -1;
        if (ready && level != OFF) {
            wanted = OFF;
            sendWanted();
        }
        if (ready) enqueue(() -> { close(); return false; });
        else close();
    }

    void close() {
        main.removeCallbacks(operationTimeout);
        main.removeCallbacks(ringAgain);
        main.removeCallbacks(idle);
        operations.clear();
        operating = false;
        BluetoothGatt old = gatt;
        gatt = null;
        alert = null;
        connecting = ready = false;
        Positions.connected.remove(this);
        level = OFF;
        if (old != null) {
            old.disconnect();
            old.close();
        }
        listener.changed(this);
    }

    private void lost(int status) {
        boolean wasConnecting = connecting;
        int pending = wanted;
        close();
        wanted = pending;
        if (wasConnecting && tries < MAX_TRIES) {
            connecting = true;
            listener.changed(this);
            main.postDelayed(() -> { if (connecting && gatt == null) open(); }, 800);
            return;
        }
        wanted = -1;
        listener.log(name + " : déconnectée (code " + status + ")");
        if (!batteryOnly) listener.message(wasConnecting
                ? name + " ne répond pas. Rapprochez-vous, et déconnectez-la de toute autre application Bluetooth."
                : "Liaison perdue avec " + name + ".");
    }

    private void sendWanted() {
        int target = wanted;
        wanted = -1;
        if (target < 0) return;
        if (alert == null) {
            listener.message(name + " n'a pas de commande de sonnerie standard. Envoyez-moi le journal.");
            return;
        }
        main.removeCallbacks(ringAgain);
        enqueue(() -> {
            boolean sent = writeAlert(target);
            if (sent) {
                level = target;
                listener.log(name + " : sonnerie " + target);
                listener.message(target == OFF ? "Arrêt demandé à " + name + "." : name + " doit sonner.");
                main.removeCallbacks(idle);
                if (target == OFF) main.postDelayed(idle, IDLE_AFTER_RING_MS);
                else {
                    ringUntil = SystemClock.elapsedRealtime() + RING_MAX_MS;
                    main.postDelayed(ringAgain, RING_REPEAT_MS);
                }
            } else {
                listener.message("La commande n'est pas partie. Réessayez.");
            }
            listener.changed(this);
            return sent;
        });
    }

    private void idle() {
        if (!ready || level != OFF) return;
        listener.log(name + " : déconnexion, la liaison ne sert plus");
        disconnect();
    }

    private boolean writeAlert(int value) {
        boolean silent = (alert.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
        alert.setWriteType(silent ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        alert.setValue(new byte[]{(byte) value});
        return gatt.writeCharacteristic(alert);
    }

    private void ringAgain() {
        if (!ready || level == OFF) return;
        if (SystemClock.elapsedRealtime() > ringUntil) {
            listener.log(name + " : arrêt automatique après " + RING_MAX_MS / 60_000 + " minutes");
            ring(OFF);
            return;
        }
        // Repasser par l'arrêt : sans changement de valeur, la balise pourrait ignorer l'ordre.
        enqueue(() -> level != OFF && writeAlert(OFF));
        enqueue(() -> {
            if (level == OFF) return false; // Arrêt demandé entre-temps.
            main.postDelayed(ringAgain, RING_REPEAT_MS);
            return writeAlert(level);
        });
    }

    /** Android n'accepte qu'une opération GATT à la fois ; chacune renvoie vrai si une réponse est attendue. */
    private void enqueue(BooleanSupplier operation) {
        operations.add(operation);
        next();
    }

    private void next() {
        while (!operating && !operations.isEmpty()) {
            operating = true;
            boolean waiting = operations.poll().getAsBoolean();
            if (gatt == null) return; // close() a tout remis à zéro.
            operating = waiting;
            if (waiting) main.postDelayed(operationTimeout, OPERATION_TIMEOUT_MS);
        }
    }

    private void done() {
        main.removeCallbacks(operationTimeout);
        operating = false;
        next();
    }

    private void discovered() {
        connecting = false;
        ready = true;
        Positions.connected.add(this);
        Positions.sighted(context, address);
        BluetoothGattService ringing = gatt.getService(IMMEDIATE_ALERT);
        alert = ringing == null ? null : ringing.getCharacteristic(ALERT_LEVEL);
        if (batteryOnly) {
            BluetoothGattService s = gatt.getService(uuid("180f"));
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(BATTERY_LEVEL);
            if (c == null) close();
            else enqueue(() -> gatt.readCharacteristic(c));
            return;
        }
        main.postDelayed(idle, IDLE_MS);
        sendWanted(); // La sonnerie passe avant les lectures.
        for (BluetoothGattService s : gatt.getServices()) {
            listener.log("Service " + shorten(s.getUuid()));
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                int p = c.getProperties();
                listener.log("  " + shorten(c.getUuid()) + " propriétés 0x" + Integer.toHexString(p));
                boolean readable = (p & BluetoothGattCharacteristic.PROPERTY_READ) != 0;
                if (readable && (c.getUuid().equals(BATTERY_LEVEL) || s.getUuid().equals(DEVICE_INFO))) {
                    enqueue(() -> gatt.readCharacteristic(c));
                }
                BluetoothGattDescriptor d = c.getDescriptor(NOTIFY_CONFIG);
                if (s.getUuid().equals(BUTTON) && d != null
                        && (p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    enqueue(() -> {
                        gatt.setCharacteristicNotification(c, true);
                        d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        return gatt.writeDescriptor(d);
                    });
                }
            }
        }
        listener.changed(this);
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        /** Ramène au fil principal et ignore les réponses d'une ancienne connexion. */
        private void post(BluetoothGatt g, Runnable r) {
            main.post(() -> { if (g == gatt) r.run(); });
        }

        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            post(g, () -> {
                if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (!g.discoverServices()) lost(-2);
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    lost(status);
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            post(g, () -> { if (status == BluetoothGatt.GATT_SUCCESS) discovered(); else lost(status); });
        }

        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            byte[] v = c.getValue() == null ? new byte[0] : c.getValue().clone();
            post(g, () -> {
                if (status == BluetoothGatt.GATT_SUCCESS && v.length > 0) {
                    if (c.getUuid().equals(BATTERY_LEVEL)) {
                        battery = v[0] & 0xff;
                        Batterie.record(context, address, battery);
                    }
                    listener.log("  " + shorten(c.getUuid()) + " = " + hex(v) + "  "
                            + new String(v, StandardCharsets.ISO_8859_1).replaceAll("[^\\x20-\\x7e]", "."));
                    listener.changed(Beacon.this);
                }
                done();
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            post(g, () -> {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    level = OFF;
                    listener.log("Écriture refusée, code " + status);
                    listener.message("La balise a refusé la commande (code " + status + ").");
                    listener.changed(Beacon.this);
                }
                done();
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            post(g, Beacon.this::done);
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue().clone();
            post(g, () -> listener.log(name + " : signal reçu (bouton ?) " + hex(v)));
        }
    };
}
