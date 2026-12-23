package fr.a21assistant;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Relie la montre et les lunettes choisies dès qu'A21 s'ouvre, sans passer par leurs écrans.
 *
 * Réglage « Relier automatiquement » (Réglages › Appareils), activé par défaut. Rien n'est tenté
 * sans l'autorisation « Appareils à proximité » : c'est l'écran de l'appareil qui la demande.
 *
 * Garde-fou : si A21 s'est arrêté pendant la liaison automatique précédente, la suivante est
 * sautée une fois, pour que l'appli reste ouvrable quoi qu'il arrive à une liaison.
 */
final class DeviceAutoLink {
    static final String KEY_ENABLED = "auto_link";
    private static final String KEY_TRYING = "auto_link_trying";
    private static final String TAG = "A21Appareils";
    private static final long START_DELAY_MS = 1_200;
    private static final long SURVIVED_MS = 8_000;
    private static boolean started;

    private DeviceAutoLink() {
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    /** À appeler à l'ouverture d'A21. Sans effet la deuxième fois, ou si le réglage est éteint. */
    static void start(Context context) {
        if (started) return;
        started = true;
        final Context app = context.getApplicationContext();
        if (!enabled(app)) return;
        final SharedPreferences p = prefs(app);
        if (p.getBoolean(KEY_TRYING, false)) {
            p.edit().putBoolean(KEY_TRYING, false).apply();
            Log.w(TAG, "liaison automatique sautée une fois : A21 s'était arrêté pendant la précédente");
            return;
        }
        if (Build.VERSION.SDK_INT >= 31
                && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        final String watch = p.getString("watch_address", "");
        final String glasses = p.getString("glasses_address", "");
        if (watch.isEmpty() && glasses.isEmpty()) return;
        Handler main = new Handler(Looper.getMainLooper());
        main.postDelayed(() -> {
            p.edit().putBoolean(KEY_TRYING, true).commit();
            Log.i(TAG, "liaison automatique : montre " + (watch.isEmpty() ? "non choisie" : "demandée")
                    + ", lunettes " + (glasses.isEmpty() ? "non choisies" : "demandées"));
            if (!watch.isEmpty()) WatchLink.get(app).connect(watch);
            if (!glasses.isEmpty()) GlassesLink.get(app).connect(glasses);
        }, START_DELAY_MS);
        main.postDelayed(() -> p.edit().putBoolean(KEY_TRYING, false).apply(), START_DELAY_MS + SURVIVED_MS);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(DevicesActivity.PREFS, Context.MODE_PRIVATE);
    }
}
