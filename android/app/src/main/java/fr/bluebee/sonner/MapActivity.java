package fr.bluebee.sonner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashSet;
import java.util.TreeSet;

/** Carte des dernières positions. Seul écran qui utilise Internet, pour le fond de carte OpenStreetMap. */
public class MapActivity extends Activity {
    static final String ADDRESS = "adresse";
    /** Valeur d'ADDRESS qui centre la carte sur la maison. */
    static final String HOME = "maison";
    private static final String HOST = "appassets.androidplatform.net";

    private final Runnable refresh = this::refresh;
    private WebView web;
    private Locator locator;
    private Location here;
    private String focus;
    private boolean loaded;

    @SuppressLint("SetJavaScriptEnabled") // Page embarquée : aucun script ne vient d'Internet.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        focus = state == null ? getIntent().getStringExtra(ADDRESS) : null;
        locator = new Locator(this, l -> { here = l; refresh(); });
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.fond));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        // OpenStreetMap demande que chaque application s'identifie.
        web.getSettings().setUserAgentString("MesBalisesBluebee/" + BuildConfig.VERSION_NAME + " (application Android)");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String file = u.getLastPathSegment();
                String type = file == null ? "" : file.endsWith(".js") ? "text/javascript"
                        : file.endsWith(".css") ? "text/css" : "text/html";
                try {
                    return new WebResourceResponse(type, "utf-8", getAssets().open(String.valueOf(file)));
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Absent", null, null);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MapActivity.this, "Aucune application pour ouvrir ce lien.", Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override public void onPageFinished(WebView v, String url) {
                loaded = true;
                refresh();
            }
        });
        setContentView(web);
        web.loadUrl("https://" + HOST + "/carte.html");
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        focus = i.getStringExtra(ADDRESS);
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        Positions.listeners.add(refresh);
        locator.start(true, 10_000);
        Ecoute.open(this);
        refresh();
    }

    @Override protected void onStop() {
        Positions.listeners.remove(refresh);
        Ecoute.close();
        locator.stop();
        Positions.flush(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    private void refresh() {
        if (!loaded || isDestroyed()) return;
        SharedPreferences saved = getSharedPreferences("balises", MODE_PRIVATE);
        try {
            JSONArray all = new JSONArray();
            for (String a : new TreeSet<>(saved.getStringSet("adresses", new HashSet<>()))) {
                Positions.Place p = Positions.get(this, a);
                JSONObject o = new JSONObject().put("id", a).put("nom", saved.getString("nom:" + a, "Balise"))
                        .put("couleur", Ui.COLORS[Ui.colorOf(saved, a)]);
                if (p != null) {
                    o.put("lat", p.lat).put("lon", p.lon).put("rayon", p.accuracy).put("quand", Positions.describe(p))
                            .put("ici", Positions.isHere(a));
                }
                all.put(o);
            }
            JSONObject me = here == null ? null : new JSONObject().put("lat", here.getLatitude()).put("lon", here.getLongitude());
            Positions.Home h = Positions.home(this);
            JSONObject home = h == null ? null : new JSONObject().put("lat", h.lat).put("lon", h.lon)
                    .put("rayon", h.radius).put("nom", h.name);
            web.evaluateJavascript("afficher(" + all + "," + me + "," + (focus == null ? "null" : JSONObject.quote(focus)) + "," + home + ")", null);
            focus = null;
        } catch (JSONException e) {
            Journal.add("Carte : " + e.getMessage());
        }
    }
}
