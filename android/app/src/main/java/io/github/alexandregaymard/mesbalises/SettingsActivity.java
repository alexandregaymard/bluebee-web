package io.github.alexandregaymard.mesbalises;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.location.Address;
import android.location.Geocoder;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** Réglages : maison et batterie. */
public class SettingsActivity extends Activity {
    private static final int[] RADII = {50, 100, 200, 500};

    private final Ui ui = new Ui(this);
    private final Button[] radii = new Button[RADII.length];
    private Locator locator;
    private EditText address;
    private TextView home, message;
    private Button search;
    private LinearLayout known;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        locator = new Locator(this, l -> { });
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(16), ui.dp(20), ui.dp(16), ui.dp(24));
        body.addView(ui.title("Réglages", 28));

        LinearLayout house = ui.card();
        house.addView(ui.title("Maison", 18));
        house.addView(ui.text("Une balise restée chez vous ne déclenche pas d'alerte.", 14, R.color.doux), ui.below(4));
        home = ui.text("", 15, R.color.encre);
        house.addView(home, ui.below(10));
        address = new EditText(this);
        address.setHint("Adresse, code postal, ville");
        address.setSingleLine();
        address.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        address.setOnEditorActionListener((v, action, event) -> { searchAddress(); return true; });
        house.addView(address, ui.below(10));
        search = ui.button("Chercher l'adresse", true, this::searchAddress);
        house.addView(search, ui.below(8));
        house.addView(ui.button("Utiliser ma position actuelle", false, this::useHere), ui.below(8));
        message = ui.text("", 14, R.color.encre);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.setVisibility(View.GONE);
        house.addView(message, ui.below(10));

        known = ui.column();
        known.addView(ui.text("Distance autour de la maison", 14, R.color.doux));
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < RADII.length; i++) {
            int metres = RADII[i];
            radii[i] = ui.button(metres + " m", false, () -> { Positions.setHomeRadius(this, metres); refresh(); });
            row.addView(radii[i], ui.share(i == 0));
        }
        known.addView(row, ui.below(6));
        LinearLayout actions = new LinearLayout(this);
        actions.addView(ui.button("Voir sur la carte", false, () -> startActivity(new Intent(this, MapActivity.class)
                .putExtra(MapActivity.ADDRESS, MapActivity.HOME))), ui.share(true));
        actions.addView(ui.button("Supprimer", false, () -> { Positions.clearHome(this); say(""); refresh(); }), ui.share(false));
        known.addView(actions, ui.below(8));
        house.addView(known, ui.below(14));
        body.addView(house, ui.below(16));

        LinearLayout battery = ui.card();
        Switch alert = ui.toggle("Alerte de batterie faible", 18);
        alert.setChecked(Batterie.enabled(this));
        alert.setOnCheckedChangeListener((v, on) -> Batterie.enable(this, on));
        battery.addView(alert);
        battery.addView(ui.text("Vous prévient quand une balise descend à " + Batterie.LOW + " % ou moins. Le niveau est lu à chaque "
                + "connexion et, si la surveillance est active, au moins deux fois par jour quand la balise est proche.", 14, R.color.doux));
        body.addView(battery, ui.below(14));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        setContentView(scroll);
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        locator.start(true, 10_000);
    }

    @Override protected void onStop() {
        locator.stop();
        super.onStop();
    }

    private void refresh() {
        Positions.Home h = Positions.home(this);
        home.setText(h == null ? "Aucune adresse enregistrée." : "Enregistrée : " + h.name);
        known.setVisibility(h == null ? View.GONE : View.VISIBLE);
        for (int i = 0; i < RADII.length; i++) {
            boolean on = h != null && h.radius == RADII[i];
            radii[i].setBackground(ui.rounded(on ? R.color.primaire : R.color.teinte, 24));
            radii[i].setTextColor(getColor(on ? R.color.sur_primaire : R.color.sur_teinte));
            radii[i].setSelected(on);
        }
    }

    private void say(String s) {
        message.setText(s);
        message.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void useHere() {
        say(Positions.setHomeHere(this) ? "Maison enregistrée à votre position actuelle."
                : "Position pas encore assez précise. Réessayez dans quelques secondes, localisation activée.");
        refresh();
    }

    @SuppressWarnings("deprecation") // L'ancienne méthode marche sur toutes les versions visées.
    private void searchAddress() {
        String asked = address.getText().toString().trim();
        if (asked.isEmpty() || !search.isEnabled()) return;
        if (!Geocoder.isPresent()) {
            say("Ce téléphone ne sait pas chercher une adresse. Utilisez votre position actuelle.");
            return;
        }
        search.setEnabled(false);
        say("Recherche de l'adresse…");
        new Thread(() -> {
            List<Address> found = null;
            try {
                found = new Geocoder(this, Locale.FRANCE).getFromLocationName(asked, 5);
            } catch (IOException | IllegalArgumentException e) {
                String why = String.valueOf(e.getMessage());
                runOnUiThread(() -> Journal.add("Recherche d'adresse impossible : " + why));
            }
            List<Address> results = found;
            runOnUiThread(() -> { if (!isDestroyed()) choose(results); });
        }).start();
    }

    private void choose(List<Address> results) {
        search.setEnabled(true);
        if (results == null) {
            say("La recherche a échoué. Vérifiez la connexion Internet et réessayez.");
            return;
        }
        if (results.isEmpty()) {
            say("Adresse introuvable. Ajoutez le code postal et la ville.");
            return;
        }
        say("");
        String[] names = new String[results.size()];
        for (int i = 0; i < names.length; i++) {
            Address a = results.get(i);
            names[i] = a.getMaxAddressLineIndex() >= 0 ? a.getAddressLine(0) : a.getLatitude() + ", " + a.getLongitude();
        }
        new AlertDialog.Builder(this).setTitle("Votre maison")
                .setItems(names, (d, i) -> {
                    Positions.setHome(this, results.get(i).getLatitude(), results.get(i).getLongitude(), names[i]);
                    address.setText("");
                    say("Maison enregistrée. Vérifiez le repère sur la carte.");
                    refresh();
                }).setNegativeButton("Annuler", null).show();
    }
}
