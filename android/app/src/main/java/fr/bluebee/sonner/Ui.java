package fr.bluebee.sonner;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Éléments d'écran communs. Les couleurs viennent de colors.xml, version claire ou sombre. */
class Ui {
    static final String[] COLORS = {"bleue", "blanche", "noire"};
    static final int[] PICTURES = {R.drawable.balise_bleue, R.drawable.balise_blanche, R.drawable.balise_noire};

    private final Context context;

    Ui(Context context) { this.context = context; }

    /** Couleur choisie pour une balise : indice dans COLORS et PICTURES. */
    static int colorOf(SharedPreferences saved, String address) {
        int i = saved.getInt("couleur:" + address, 0);
        return i >= 0 && i < COLORS.length ? i : 0;
    }

    int dp(int v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    int color(int id) { return context.getColor(id); }

    GradientDrawable rounded(int colorId, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color(colorId));
        d.setCornerRadius(dp(radius));
        return d;
    }

    TextView text(String s, int size, int colorId) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color(colorId));
        return t;
    }

    TextView title(String s, int size) {
        TextView t = text(s, size, R.color.encre);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    Button button(String s, boolean main, Runnable action) {
        Button b = new Button(context);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setSingleLine();
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(color(main ? R.color.sur_primaire : R.color.sur_teinte));
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(color(main ? R.color.sur_primaire : R.color.primaire) & 0x33FFFFFF),
                rounded(main ? R.color.primaire : R.color.teinte, 24), null));
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    Switch toggle(String s, int size) {
        Switch t = new Switch(context);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color(R.color.encre));
        t.setMinHeight(dp(48));
        return t;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card() {
        LinearLayout l = column();
        l.setBackground(rounded(R.color.surface, 24));
        l.setPadding(dp(18), dp(18), dp(18), dp(14));
        return l;
    }

    LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    /** Élément d'une rangée partagée à parts égales. */
    LinearLayout.LayoutParams share(boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        if (!first) p.setMarginStart(dp(8));
        return p;
    }
}
