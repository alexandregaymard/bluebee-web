package io.github.alexandregaymard.mesbalises;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;

import java.util.function.Consumer;

/** Suit la position du téléphone et la transmet à Positions. */
@SuppressLint("MissingPermission") // Vérifiée dans start().
class Locator implements LocationListener {
    private final Context context;
    private final LocationManager manager;
    private final Consumer<Location> also;
    private long interval;
    private boolean precise;

    Locator(Context context, Consumer<Location> also) {
        this.context = context;
        this.also = also;
        manager = context.getSystemService(LocationManager.class);
    }

    void start(boolean precise, long interval) {
        if (this.interval == interval && this.precise == precise) return;
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        stop();
        this.interval = interval;
        this.precise = precise;
        if (Build.VERSION.SDK_INT >= 31 && manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
            manager.requestLocationUpdates(LocationManager.FUSED_PROVIDER, new LocationRequest.Builder(interval)
                    .setQuality(precise ? LocationRequest.QUALITY_HIGH_ACCURACY : LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .build(), context.getMainExecutor(), this);
            return;
        }
        boolean network = manager.getAllProviders().contains(LocationManager.NETWORK_PROVIDER);
        if (network) manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, interval, 0, this, Looper.getMainLooper());
        if ((precise || !network) && manager.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0, this, Looper.getMainLooper());
        }
    }

    void stop() {
        if (interval == 0) return;
        interval = 0;
        manager.removeUpdates(this);
    }

    static boolean enabled(Context c) {
        LocationManager m = c.getSystemService(LocationManager.class);
        return Build.VERSION.SDK_INT >= 28 ? m.isLocationEnabled()
                : m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    @Override public void onLocationChanged(Location l) {
        Positions.fix(context, l);
        also.accept(l);
    }

    // Sans corps par défaut avant Android 11 : à garder, sinon l'application s'arrête.
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public void onProviderEnabled(String provider) { }
    @Override public void onProviderDisabled(String provider) { }
}
