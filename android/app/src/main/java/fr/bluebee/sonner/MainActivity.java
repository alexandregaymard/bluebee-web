package fr.bluebee.sonner;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

@SuppressLint({"MissingPermission", "SetTextI18n"}) // Autorisations vérifiées par allowed().
public class MainActivity extends Activity implements Beacon.Listener {
    private static final int BLUE = 0xFF1B4FC4, INK = 0xFF111A30, SOFT = 0xFFE6EEFC;
    private static final long SCAN_MS = 15_000;
    private static final int NOTIFICATIONS = 2;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Beacon> beacons = new LinkedHashMap<>();
    private final Map<String, LinearLayout> cards = new LinkedHashMap<>();
    private final Map<String, ScanResult> others = new LinkedHashMap<>();
    private final HashSet<String> seen = new HashSet<>();
    private final Map<String, TextView> places = new LinkedHashMap<>();
    private final Runnable placesChanged = this::showPlaces;
    private SharedPreferences saved;
    private BluetoothAdapter adapter;
    private LinearLayout list;
    private TextView message, journalView;
    private Button search, showOthers;
    private Switch watch;
    private Locator locator;
    private boolean scanning;
    private Runnable afterPermission;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        saved = getSharedPreferences("balises", MODE_PRIVATE);
        adapter = getSystemService(BluetoothManager.class) == null ? null
                : getSystemService(BluetoothManager.class).getAdapter();
        locator = new Locator(this, l -> { });
        buildScreen();
        log("Android " + Build.VERSION.RELEASE + ", " + Build.MANUFACTURER + " " + Build.MODEL + ", application " + BuildConfig.VERSION_NAME);
        if (adapter == null) {
            message("Ce téléphone n'a pas de Bluetooth.");
            search.setEnabled(false);
            return;
        }
        for (String address : new TreeSet<>(saved.getStringSet("adresses", new HashSet<>()))) {
            add(address, "Balise");
        }
        message(beacons.isEmpty() ? "Touchez « Rechercher » avec la balise à côté du téléphone." : "");
    }

    @Override protected void onStart() {
        super.onStart();
        Positions.listeners.add(placesChanged);
        Journal.listener = () -> journalView.setText(Journal.text());
        journalView.setText(Journal.text());
        showPlaces();
        if (adapter == null || !granted()) {
            watch.setChecked(false);
            return;
        }
        locator.start(true, 10_000);
        // Après un redémarrage du téléphone, la surveillance reprend à l'ouverture de l'application.
        if (Veille.wanted(this) && Veille.current == null) Veille.start(this);
        watch.setChecked(Veille.wanted(this));
    }

    /** La surveillance a pu être arrêtée depuis le volet des notifications. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && adapter != null) watch.setChecked(granted() && Veille.wanted(this));
    }

    @Override protected void onStop() {
        Positions.listeners.remove(placesChanged);
        Journal.listener = null;
        locator.stop();
        Positions.flush(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        stopScan();
        for (Beacon b : beacons.values()) b.close();
        super.onDestroy();
    }

    // --- Écran ---

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button button(String s, int background, int color, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(color);
        b.setStateListAnimator(null);
        b.setBackground(rounded(background, 12));
        b.setMinHeight(dp(48));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(BLUE);
        head.setPadding(dp(16), dp(24), dp(16), dp(24));
        TextView title = text("Mes balises", 32, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        search = button("Rechercher mes balises", Color.WHITE, 0xFF12357F, () -> { if (scanning) stopScan(); else startScan(); });
        head.addView(search, below(16));
        head.addView(button("Voir la carte", 0xFF12357F, Color.WHITE, () -> openMap(null)), below(10));
        page.addView(head);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(40));
        message = text("", 16, INK);
        message.setTypeface(Typeface.DEFAULT_BOLD);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(message);
        showOthers = button("Choisir parmi les autres appareils", SOFT, INK, this::chooseOther);
        showOthers.setVisibility(View.GONE);
        body.addView(showOthers, below(12));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        body.addView(list);

        LinearLayout watchBox = new LinearLayout(this);
        watchBox.setOrientation(LinearLayout.VERTICAL);
        watchBox.setBackground(rounded(SOFT, 20));
        watchBox.setPadding(dp(18), dp(16), dp(18), dp(16));
        watch = toggle("Surveillance", 20);
        watch.setTypeface(Typeface.DEFAULT_BOLD);
        watch.setOnClickListener(v -> watch(watch.isChecked()));
        watchBox.addView(watch);
        watchBox.addView(text("Même écran éteint, enregistre la position des balises proches et vous prévient "
                + "quand l'une d'elles n'est plus captée depuis 1 min 30.", 15, INK), below(4));
        body.addView(watchBox, below(16));

        journalView = text("", 13, INK);
        journalView.setVisibility(View.GONE);
        journalView.setTextIsSelectable(true);
        Button copy = button("Copier le journal", SOFT, INK, this::copyJournal);
        copy.setVisibility(View.GONE);
        body.addView(button("Journal technique", Color.TRANSPARENT, BLUE, () -> {
            int v = journalView.getVisibility() == View.GONE ? View.VISIBLE : View.GONE;
            journalView.setVisibility(v);
            copy.setVisibility(v);
        }), below(24));
        body.addView(copy, below(4));
        body.addView(journalView, below(8));
        page.addView(body);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.addView(page);
        setContentView(scroll);
    }

    private Switch toggle(String s, int size) {
        Switch t = new Switch(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(INK);
        t.setMinHeight(dp(48));
        return t;
    }

    private void openMap(String address) {
        startActivity(new Intent(this, MapActivity.class).putExtra(MapActivity.ADDRESS, address));
    }

    private void showPlaces() {
        for (Map.Entry<String, TextView> e : places.entrySet()) {
            Positions.Place p = Positions.get(this, e.getKey());
            e.getValue().setText(p == null ? "Position pas encore enregistrée" : "Vue " + Positions.describe(p));
        }
    }

    // --- Surveillance ---

    private void watch(boolean on) {
        if (!on) {
            Veille.stop(this);
            return;
        }
        watch.setChecked(false); // Ne reste activée que si tout est autorisé.
        allowed(() -> {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
                return;
            }
            Veille.start(this);
            watch.setChecked(true);
        });
    }

    private void add(String address, String defaultName) {
        if (beacons.containsKey(address)) return;
        Beacon b = new Beacon(this, adapter, address, saved.getString("nom:" + address, defaultName), this);
        beacons.put(address, b);
        saved.edit().putStringSet("adresses", new HashSet<>(beacons.keySet()))
                .putString("nom:" + address, b.name).apply();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(SOFT, 20));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        cards.put(address, card);
        list.addView(card, below(16));
        changed(b);
        if (Veille.current != null) Veille.current.reload();
    }

    @Override public void changed(Beacon b) {
        LinearLayout card = cards.get(b.address);
        if (card == null || isDestroyed()) return;
        card.removeAllViews();
        TextView name = text(b.name, 22, INK);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(name);
        card.addView(text((b.connecting ? "Connexion…" : b.ready ? "Connectée" : "Non connectée")
                + (b.battery < 0 ? "" : " · Batterie " + b.battery + " %"), 15, INK));

        TextView place = text("", 15, INK);
        places.put(b.address, place);
        card.addView(place);

        boolean ringing = b.level != Beacon.OFF;
        Button ring = button(ringing ? "Arrêter" : "Faire sonner", ringing ? INK : BLUE, Color.WHITE,
                () -> allowed(() -> b.ring(b.level == Beacon.OFF ? Beacon.LOUD : Beacon.OFF)));
        ring.setTextSize(24);
        ring.setMinHeight(dp(84));
        ring.setEnabled(!b.connecting);
        ring.setAlpha(b.connecting ? .5f : 1f);
        card.addView(ring, below(14));

        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.setMarginEnd(dp(10));
        row.addView(button("Renommer", Color.WHITE, INK, () -> rename(b)), half);
        boolean linked = b.ready || b.connecting;
        row.addView(button(linked ? "Déconnecter" : "Retirer", Color.WHITE, INK,
                () -> { if (linked) b.disconnect(); else remove(b); }), new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(row, below(10));
        card.addView(button("Voir sur la carte", Color.WHITE, INK, () -> openMap(b.address)), below(10));
        Switch alert = toggle("M'alerter si elle s'éloigne", 16);
        alert.setChecked(Veille.alerts(this, b.address));
        alert.setOnCheckedChangeListener((v, on) -> saved.edit().putBoolean("alerte:" + b.address, on).apply());
        card.addView(alert, below(6));
        showPlaces();
    }

    private void rename(Beacon b) {
        EditText field = new EditText(this);
        field.setText(b.name);
        field.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Nom de la balise").setView(field)
                .setPositiveButton("Enregistrer", (d, w) -> {
                    String s = field.getText().toString().trim();
                    if (s.isEmpty()) return;
                    b.name = s;
                    saved.edit().putString("nom:" + b.address, s).apply();
                    changed(b);
                }).setNegativeButton("Annuler", null).show();
    }

    private void remove(Beacon b) {
        new AlertDialog.Builder(this).setMessage("Retirer « " + b.name + " » de la liste ?")
                .setPositiveButton("Retirer", (d, w) -> {
                    b.close();
                    beacons.remove(b.address);
                    list.removeView(cards.remove(b.address));
                    saved.edit().putStringSet("adresses", new HashSet<>(beacons.keySet()))
                            .remove("nom:" + b.address).remove("alerte:" + b.address).apply();
                    places.remove(b.address);
                    Positions.forget(this, b.address);
                    if (Veille.current != null) Veille.current.reload();
                }).setNegativeButton("Annuler", null).show();
    }

    @Override public void message(String s) {
        message.setText(s);
        message.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        if (!s.isEmpty()) log(s);
    }

    @Override public void log(String s) {
        Journal.add(s);
    }

    private void copyJournal() {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Journal", Journal.text()));
        message("Journal copié.");
    }

    // --- Autorisations ---

    private static String[] permissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    private boolean granted() {
        for (String p : permissions()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    /** Exécute l'action une fois les autorisations accordées et le Bluetooth allumé. */
    private void allowed(Runnable action) {
        if (!granted()) {
            afterPermission = action;
            requestPermissions(permissions(), 1);
        } else if (!adapter.isEnabled()) {
            message("Activez le Bluetooth, puis recommencez.");
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
        } else {
            action.run();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (code == NOTIFICATIONS) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) watch(true);
            else message("Sans les notifications, l'application ne peut pas vous alerter. Autorisez-les dans les réglages d'Android.");
            return;
        }
        Runnable action = afterPermission;
        afterPermission = null;
        if (granted()) {
            if (action != null) allowed(action);
            return;
        }
        message("Il faut autoriser « Appareils à proximité » et la position exacte : sans elles, Android masque ces balises.");
        new AlertDialog.Builder(this)
                .setMessage("Android ne montre ces balises qu'aux applications autorisées à accéder à la position exacte. La position des balises reste dans le téléphone.")
                .setPositiveButton("Ouvrir les réglages", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Plus tard", null).show();
    }

    // --- Recherche ---

    private void startScan() {
        allowed(() -> {
            if (!Locator.enabled(this)) {
                message("Activez la localisation du téléphone, puis relancez la recherche.");
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                return;
            }
            BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                message("Le Bluetooth n'est pas prêt. Réessayez.");
                return;
            }
            locator.start(true, 10_000);
            others.clear();
            seen.clear();
            showOthers.setVisibility(View.GONE);
            scanning = true;
            search.setText("Arrêter la recherche");
            message("Recherche en cours…");
            scanner.startScan(null, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
            main.postDelayed(scanEnd, SCAN_MS);
        });
    }

    private final Runnable scanEnd = this::stopScan;

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        main.removeCallbacks(scanEnd);
        BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner != null) scanner.stopScan(scanCallback);
        search.setText("Rechercher mes balises");
        showOthers.setVisibility(others.isEmpty() ? View.GONE : View.VISIBLE);
        int found = seen.size();
        message(found > 0 ? "Recherche terminée : " + found + (found > 1 ? " balises détectées." : " balise détectée.")
                : "Aucune balise Bluebee détectée. Rechargez-la, appuyez sur son bouton, et déconnectez-la de nRF Connect.");
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            if (!scanning) return;
            String address = r.getDevice().getAddress(), name = nameOf(r);
            if (name.toLowerCase(Locale.ROOT).contains("bluebee") || beacons.containsKey(address)) {
                if (seen.add(address)) {
                    log("Vue : " + name + "  " + address + "  " + r.getRssi() + " dBm");
                }
                add(address, name.isEmpty() ? "Balise" : name);
                others.remove(address);
                Positions.sighted(MainActivity.this, address);
            } else if (r.isConnectable()) {
                others.put(address, r);
            }
        }

        @Override public void onScanFailed(int error) {
            log("Recherche refusée, code " + error);
            stopScan();
            message("Android a refusé la recherche (code " + error + "). Attendez 30 secondes et réessayez.");
        }
    };

    private static String nameOf(ScanResult r) {
        String s = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
        if (s == null) s = r.getDevice().getName();
        return s == null ? "" : s;
    }

    private void chooseOther() {
        List<ScanResult> near = new ArrayList<>(others.values());
        near.sort((a, b) -> b.getRssi() - a.getRssi());
        String[] labels = new String[near.size()];
        for (int i = 0; i < labels.length; i++) {
            ScanResult r = near.get(i);
            String s = nameOf(r);
            labels[i] = (s.isEmpty() ? "Sans nom" : s) + "\n" + r.getDevice().getAddress() + " · " + r.getRssi() + " dBm";
        }
        new AlertDialog.Builder(this).setTitle("Du plus proche au plus lointain")
                .setItems(labels, (d, i) -> add(near.get(i).getDevice().getAddress(),
                        nameOf(near.get(i)).isEmpty() ? "Balise" : nameOf(near.get(i))))
                .setNegativeButton("Annuler", null).show();
    }
}
