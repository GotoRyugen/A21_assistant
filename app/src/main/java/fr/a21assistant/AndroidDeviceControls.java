package fr.a21assistant;

import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.Settings;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import fr.a21assistant.engine.DeviceControls;

/**
 * Exécution Android des actions du moteur. Uniquement des Intents visibles :
 * l'utilisateur voit l'écran ouvert et garde la main (aucun clic automatique).
 */
final class AndroidDeviceControls implements DeviceControls {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());

    AndroidDeviceControls(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override public void openSetting(String key) throws Exception {
        String action;
        switch (key) {
            case "wifi": action = Settings.ACTION_WIFI_SETTINGS; break;
            case "bluetooth": action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case "batterie": action = Settings.ACTION_BATTERY_SAVER_SETTINGS; break;
            case "applications": action = Settings.ACTION_APPLICATION_SETTINGS; break;
            case "son": action = Settings.ACTION_SOUND_SETTINGS; break;
            case "affichage": action = Settings.ACTION_DISPLAY_SETTINGS; break;
            case "localisation": action = Settings.ACTION_LOCATION_SOURCE_SETTINGS; break;
            case "mode_avion": action = Settings.ACTION_AIRPLANE_MODE_SETTINGS; break;
            case "parametres": action = Settings.ACTION_SETTINGS; break;
            default: throw new IllegalArgumentException("réglage non autorisé");
        }
        launch(new Intent(action));
    }

    @Override public void startTimer(int seconds, String label) throws Exception {
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        if (label != null) i.putExtra(AlarmClock.EXTRA_MESSAGE, label);
        launch(i);
    }

    @Override public void setAlarm(int hour, int minute, String label) throws Exception {
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        if (label != null) i.putExtra(AlarmClock.EXTRA_MESSAGE, label);
        launch(i);
    }

    @Override public void openDialer(String number) throws Exception {
        // ACTION_DIAL affiche seulement le numéro : l'appel n'est jamais lancé par A21.
        launch(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))));
    }

    @Override public void webSearch(String query) throws Exception {
        try {
            launch(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query));
        } catch (ActivityNotFoundException e) {
            launch(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(query))));
        }
    }

    /** Lance l'activité sur le thread d'interface et attend le résultat (appelé depuis le thread de travail). */
    private void launch(Intent intent) throws Exception {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        AtomicReference<Exception> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                context.startActivity(intent);
            } catch (Exception e) {
                error.set(e);
            } finally {
                done.countDown();
            }
        });
        if (!done.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("l'interface ne répond pas");
        Exception e = error.get();
        if (e instanceof ActivityNotFoundException) throw (ActivityNotFoundException) e;
        if (e != null) throw new IllegalStateException("aucune application ne prend en charge cette action", e);
    }
}
