package io.github.alexandregaymard.mesbalises;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;

/** Mode d'emploi, entièrement embarqué dans l'application. */
public class GuideActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.fond)); // Évite un éclair blanc en mode sombre.
        setContentView(web);
        web.loadUrl("file:///android_asset/guide.html");
    }
}
