package io.github.alexandregaymard.mesbalises;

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
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

@SuppressLint({"MissingPermission", "SetTextI18n"}) // Autorisations vérifiées par allowed().
public class MainActivity extends Activity implements Beacon.Listener {
    private static final long SCAN_MS = 15_000;
    private static final int NOTIFICATIONS = 2;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Beacon> beacons = new LinkedHashMap<>();
    private final Map<String, LinearLayout> cards = new LinkedHashMap<>();
    private final Map<String, ScanResult> others = new LinkedHashMap<>();
    private final HashSet<String> seen = new HashSet<>();
    private final Map<String, TextView> places = new LinkedHashMap<>();
    private final Map<String, TextView> states = new LinkedHashMap<>();
    private final Map<String, ImageView> pictures = new LinkedHashMap<>();
    private final Ui ui = new Ui(this);
    private final Runnable placesChanged = this::showPlaces;
    private SharedPreferences saved;
    private BluetoothAdapter adapter;
    private LinearLayout list, empty;
    private TextView message, journalView;
    private Button search, showOthers, home;
    private Switch watch;
    private Locator locator;
    private boolean scanning, listening;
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
            show(address, "Balise"); // Sans réécrire la liste : la surveillance la lit en même temps.
        }
        message("");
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
        StringBuilder signals = new StringBuilder("Application ouverte.");
        for (Beacon b : beacons.values()) signals.append(' ').append(b.name).append(" : ").append(Positions.lastSignal(b.address)).append('.');
        log(signals.toString());
        Ecoute.open(this);
        listening = true;
        // Après un redémarrage du téléphone ou « Quitter », la surveillance reprend à l'ouverture de l'application.
        if (Veille.wanted(this) && Veille.current == null) Veille.start(this);
        watch.setChecked(Veille.wanted(this));
    }

    /** La surveillance a pu être arrêtée depuis le volet des notifications. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && adapter != null) watch.setChecked(granted() && Veille.wanted(this));
    }

    @Override protected void onStop() {
        if (listening) Ecoute.close();
        listening = false;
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

    private void buildScreen() {
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(16), ui.dp(20), ui.dp(16), ui.dp(24));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(new Logo(0, Logo.NEUTRAL));
        head.addView(logo, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        TextView title = ui.title("Mes balises", 28);
        title.setPadding(ui.dp(10), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(ui.button("Guide", false, this::openGuide), new LinearLayout.LayoutParams(-2, -2));
        ImageButton settings = new ImageButton(this);
        settings.setImageResource(R.drawable.reglages);
        settings.setContentDescription("Réglages");
        settings.setBackground(ui.rounded(R.color.teinte, 24));
        settings.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        square.setMarginStart(ui.dp(8));
        head.addView(settings, square);
        body.addView(head);

        message = ui.text("", 15, R.color.encre);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(message, ui.below(14));
        showOthers = ui.button("Choisir parmi les autres appareils", false, this::chooseOther);
        showOthers.setVisibility(View.GONE);
        body.addView(showOthers, ui.below(10));

        empty = ui.card();
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView bee = new ImageView(this);
        bee.setImageDrawable(new Logo(1, Logo.NEUTRAL));
        empty.addView(bee, new LinearLayout.LayoutParams(ui.dp(120), ui.dp(120)));
        empty.addView(ui.title("Ajoutez votre première balise", 20), centered(10));
        TextView how = ui.text("Rechargez-la, appuyez 3 secondes sur son bouton, posez-la près du téléphone, puis touchez «\u00a0Rechercher\u00a0».", 15, R.color.doux);
        how.setGravity(Gravity.CENTER);
        empty.addView(how, centered(6));
        body.addView(empty, ui.below(16));

        list = ui.column();
        body.addView(list);
        body.addView(watchCard(), ui.below(14));

        journalView = ui.text("", 12, R.color.doux);
        journalView.setVisibility(View.GONE);
        journalView.setTextIsSelectable(true);
        Button copy = ui.button("Copier le journal", false, this::copyJournal);
        copy.setVisibility(View.GONE);
        Button erase = ui.button("Effacer le journal", false, Journal::clear);
        erase.setVisibility(View.GONE);
        Button technical = ui.button("Journal technique", false, () -> {
            int v = journalView.getVisibility() == View.GONE ? View.VISIBLE : View.GONE;
            journalView.setVisibility(v);
            copy.setVisibility(v);
            erase.setVisibility(v);
        });
        technical.setBackgroundColor(Color.TRANSPARENT);
        body.addView(ui.button("Quitter l'application", false, this::quit), ui.below(14));
        body.addView(technical, ui.below(6));
        body.addView(copy, ui.below(4));
        body.addView(erase, ui.below(8));
        body.addView(journalView, ui.below(8));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        search = ui.button("Rechercher", true, () -> { if (scanning) stopScan(); else startScan(); });
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(12));
        bar.addView(search, ui.share(true));
        bar.addView(ui.button("Carte", false, () -> openMap(null)), ui.share(false));
        LinearLayout page = ui.column();
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(bar);
        setContentView(page);
    }

    private LinearLayout.LayoutParams centered(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = ui.dp(top);
        return p;
    }

    private LinearLayout watchCard() {
        LinearLayout box = ui.card();
        watch = ui.toggle("Surveillance", 18);
        watch.setOnClickListener(v -> watch(watch.isChecked()));
        box.addView(watch);
        box.addView(ui.text("Même écran éteint, enregistre la position des balises proches et vous prévient "
                + "quand l'une d'elles n'est plus captée depuis 1 min 30.", 14, R.color.doux));
        home = ui.button("", false, this::openSettings);
        box.addView(home, ui.below(12));
        return box;
    }

    /** Plus rien ne tourne ensuite, jusqu'à la prochaine ouverture. */
    private void quit() {
        boolean watching = Veille.current != null;
        Veille.pause(this);
        for (Beacon b : beacons.values()) b.close();
        Toast.makeText(this, watching ? "Surveillance en pause jusqu'à la prochaine ouverture." : "Application fermée.",
                Toast.LENGTH_LONG).show();
        finishAndRemoveTask();
    }

    private void openMap(String address) {
        startActivity(new Intent(this, MapActivity.class).putExtra(MapActivity.ADDRESS, address));
    }

    private void openSettings() { startActivity(new Intent(this, SettingsActivity.class)); }

    private void openGuide() { startActivity(new Intent(this, GuideActivity.class)); }

    private void showPlaces() {
        for (Beacon b : beacons.values()) {
            Positions.Place p = Positions.get(this, b.address);
            places.get(b.address).setText(p == null ? "Position pas encore enregistrée" : "Vue " + Positions.describe(p));
            int battery = Batterie.level(this, b.address);
            int state = Positions.state(this, b.address);
            pictures.get(b.address).setImageDrawable(new Logo(Ui.colorOf(saved, b.address), state));
            states.get(b.address).setText((b.connecting ? "Connexion…" : b.ready ? "Connectée"
                    : state == Logo.NEAR ? "À portée"
                    : (state == Logo.HOME ? "À la maison" : "Hors de portée") + (Ecoute.starting() ? " · vérification…" : ""))
                    + (battery < 0 ? "" : " · Batterie " + battery + " %" + Batterie.age(this, b.address)));
            if (Batterie.low(this, b.address)) states.get(b.address).append(", à recharger");
        }
        Positions.Home h = Positions.home(this);
        home.setText(h == null ? "Ne pas alerter à la maison" : "Silence à la maison : " + h.radius + " m");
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

    /** Ajoute une balise qui vient d'être trouvée. */
    private void add(String address, String defaultName) {
        if (beacons.containsKey(address)) return;
        show(address, defaultName);
        saved.edit().putStringSet("adresses", new HashSet<>(beacons.keySet()))
                .putString("nom:" + address, beacons.get(address).name).apply();
        if (Veille.current != null) Veille.current.reload();
    }

    private void show(String address, String defaultName) {
        Beacon b = new Beacon(this, adapter, address, saved.getString("nom:" + address, defaultName), this);
        beacons.put(address, b);
        LinearLayout card = ui.card();
        cards.put(address, card);
        list.addView(card, ui.below(14));
        empty.setVisibility(View.GONE);
        changed(b);
    }

    @Override public void changed(Beacon b) {
        LinearLayout card = cards.get(b.address);
        if (card == null || isDestroyed()) return;
        card.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView picture = new ImageView(this);
        int color = Ui.colorOf(saved, b.address);
        picture.setContentDescription("Balise " + Ui.COLORS[color]);
        pictures.put(b.address, picture);
        top.addView(picture, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(14), 0, 0, 0);
        words.addView(ui.title(b.name, 20));
        TextView state = ui.text("", 14, R.color.doux), place = ui.text("", 14, R.color.doux);
        states.put(b.address, state);
        places.put(b.address, place);
        words.addView(state, ui.below(2));
        words.addView(place);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);

        Button ring = ui.button(b.level != Beacon.OFF ? "Arrêter la sonnerie" : "Faire sonner", true,
                () -> allowed(() -> b.ring(b.level == Beacon.OFF ? Beacon.LOUD : Beacon.OFF)));
        ring.setTextSize(18);
        ring.setMinHeight(ui.dp(56));
        ring.setEnabled(!b.connecting);
        ring.setAlpha(b.connecting ? .5f : 1f);
        card.addView(ring, ui.below(14));

        LinearLayout row = new LinearLayout(this);
        row.addView(ui.button("Localiser", false, () -> openMap(b.address)), ui.share(true));
        row.addView(ui.button("Modifier", false, () -> edit(b)), ui.share(false));
        if (b.ready || b.connecting) row.addView(ui.button("Déconnecter", false, b::disconnect), ui.share(false));
        card.addView(row, ui.below(8));

        Switch alert = ui.toggle("M'alerter si elle s'éloigne", 15);
        alert.setChecked(Veille.alerts(this, b.address));
        alert.setOnCheckedChangeListener((v, on) -> saved.edit().putBoolean("alerte:" + b.address, on).apply());
        card.addView(alert, ui.below(6));
        showPlaces();
    }

    private void edit(Beacon b) {
        LinearLayout form = ui.column();
        form.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), 0);
        EditText field = new EditText(this);
        field.setText(b.name);
        field.setHint("Nom : vélo, voiture…");
        field.setSingleLine();
        form.addView(field);
        form.addView(ui.text("Couleur de la balise", 14, R.color.doux), ui.below(14));
        LinearLayout row = new LinearLayout(this);
        int[] chosen = {Ui.colorOf(saved, b.address)};
        ImageView[] pictures = new ImageView[Ui.COLORS.length];
        Runnable mark = () -> {
            for (int i = 0; i < pictures.length; i++) {
                pictures[i].setBackground(i == chosen[0] ? ui.rounded(R.color.teinte, 16) : null);
                pictures[i].setSelected(i == chosen[0]);
            }
        };
        for (int i = 0; i < pictures.length; i++) {
            int index = i;
            pictures[i] = new ImageView(this);
            pictures[i].setImageDrawable(new Logo(i, Logo.NEUTRAL));
            pictures[i].setContentDescription("Balise " + Ui.COLORS[i]);
            pictures[i].setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
            pictures[i].setOnClickListener(v -> { chosen[0] = index; mark.run(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(68), ui.dp(68));
            p.setMarginEnd(ui.dp(8));
            row.addView(pictures[i], p);
        }
        mark.run();
        form.addView(row, ui.below(6));
        new AlertDialog.Builder(this).setTitle("Modifier la balise").setView(form)
                .setPositiveButton("Enregistrer", (d, w) -> {
                    String s = field.getText().toString().trim();
                    if (!s.isEmpty()) b.name = s;
                    saved.edit().putString("nom:" + b.address, b.name).putInt("couleur:" + b.address, chosen[0]).apply();
                    changed(b);
                }).setNegativeButton("Annuler", null).setNeutralButton("Retirer", (d, w) -> remove(b)).show();
    }

    private void remove(Beacon b) {
        new AlertDialog.Builder(this).setMessage("Retirer « " + b.name + " » de la liste ?")
                .setPositiveButton("Retirer", (d, w) -> {
                    b.close();
                    beacons.remove(b.address);
                    list.removeView(cards.remove(b.address));
                    saved.edit().putStringSet("adresses", new HashSet<>(beacons.keySet()))
                            .remove("nom:" + b.address).remove("alerte:" + b.address).remove("couleur:" + b.address).apply();
                    states.remove(b.address);
                    pictures.remove(b.address);
                    empty.setVisibility(beacons.isEmpty() ? View.VISIBLE : View.GONE);
                    places.remove(b.address);
                    Batterie.forget(this, b.address);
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
            search.setText("Arrêter");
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
        search.setText("Rechercher");
        showOthers.setVisibility(others.isEmpty() ? View.GONE : View.VISIBLE);
        int found = seen.size();
        message(found > 0 ? "Recherche terminée : " + found + (found > 1 ? " balises détectées." : " balise détectée.")
                : "Aucune balise Bluebee détectée. Rechargez-la, appuyez sur son bouton, et déconnectez-la de toute autre application.");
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
                if (Veille.current != null) Veille.current.seen(address);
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
