package fr.a21assistant;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import fr.a21assistant.devices.LinkStatus;

/**
 * Garde la montre et les lunettes reliées quand A21 n'est plus à l'écran.
 *
 * Sans lui, Android peut arrêter A21 dès qu'on le quitte, et les liaisons tombent avec lui. Un
 * service « au premier plan » garde A21 en vie ; Android exige en échange une notification
 * permanente, qui dit ici où en est chaque appareil. Les liaisons elles-mêmes restent tenues
 * par WatchLink et GlassesLink, qui se relient seules quand un appareil revient à portée.
 *
 * Réglage « Garder la liaison quand A21 est fermée » (Réglages › Appareils), activé par défaut.
 *
 * Limites : le service démarre quand A21 est ouvert, pas au démarrage du téléphone. Si Android
 * arrête quand même A21 (mémoire), il relance le service, mais Android 12 et après lui refusent
 * alors le premier plan tant qu'A21 n'est pas rouvert — sauf si le propriétaire a retiré A21 de
 * l'optimisation de la batterie. Dans ce cas le service s'arrête proprement.
 */
public class LinkService extends Service {
    static final String KEY_ENABLED = "keep_link";
    private static final String TAG = "A21Liaison";
    private static final String CHANNEL = "liaison";
    private static final int NOTE_ID = 2101;
    private static final long BATTERY_EVERY_MS = 30 * 60_000L;
    private static boolean running;

    static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean on) {
        Context app = context.getApplicationContext();
        prefs(app).edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) start(app);
        else app.stopService(new Intent(app, LinkService.class));
    }

    /**
     * Démarre le service s'il le faut. À appeler quand A21 est à l'écran : Android refuse ce
     * démarrage à une appli en arrière-plan.
     */
    static void start(Context context) {
        Context app = context.getApplicationContext();
        if (running || !enabled(app) || !hasDevice(app)) return;
        if (Build.VERSION.SDK_INT >= 31
                && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            app.startForegroundService(new Intent(app, LinkService.class));
        } catch (RuntimeException e) {
            Log.w(TAG, "service de liaison non démarré (" + e.getClass().getSimpleName() + ")");
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private String shown = "";
    private boolean keeping;

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Liaison des appareils",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Affichée tant qu'A21 garde la montre et les lunettes reliées.");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        shown = status();
        try {
            // À refaire à chaque démarrage : Android l'attend après chaque startForegroundService.
            startForeground(NOTE_ID, build(shown));
        } catch (RuntimeException e) {
            // Service relancé par Android pendant qu'A21 n'est pas à l'écran : premier plan refusé.
            Log.w(TAG, "premier plan refusé (" + e.getClass().getSimpleName() + ") : le service s'arrête");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!keeping) {
            keeping = true;
            WatchLink.get(this).setWatcher(this::refresh);
            GlassesLink.get(this).setWatcher(this::refresh);
            DeviceAutoLink.start(this);
            main.postDelayed(batteryTick, BATTERY_EVERY_MS);
            Log.i(TAG, "liaison gardée en arrière-plan : " + shown);
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        main.removeCallbacks(batteryTick);
        if (keeping) {
            WatchLink.get(this).setWatcher(null);
            GlassesLink.get(this).setWatcher(null);
            Log.i(TAG, "liaison en arrière-plan arrêtée");
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    /** La batterie n'est lue qu'à la liaison : on la relit de loin en loin pour que la notification reste juste. */
    private final Runnable batteryTick = new Runnable() {
        @Override public void run() {
            WatchLink watch = WatchLink.get(LinkService.this);
            if (watch.linked) watch.readBattery();
            GlassesLink glasses = GlassesLink.get(LinkService.this);
            if (glasses.linked) glasses.readBattery();
            main.postDelayed(this, BATTERY_EVERY_MS);
        }
    };

    /** Appelé à chaque changement d'un appareil : la notification n'est refaite que si son texte change. */
    private void refresh() {
        String now = status();
        if (now.equals(shown)) return;
        shown = now;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTE_ID, build(now));
    }

    private String status() {
        return statusLine(this);
    }

    /** « Montre reliée, 95 % · Lunettes en attente » : les appareils choisis, et où en est chacun. */
    static String statusLine(Context context) {
        SharedPreferences p = prefs(context);
        String watch = "";
        String glasses = "";
        if (!p.getString("watch_address", "").isEmpty()) {
            WatchLink w = WatchLink.get(context);
            watch = LinkStatus.line("Montre", false, w.linked, w.waiting, w.connecting, w.battery);
        }
        if (!p.getString("glasses_address", "").isEmpty()) {
            GlassesLink g = GlassesLink.get(context);
            glasses = LinkStatus.line("Lunettes", true, g.linked, g.waiting, g.connecting, g.battery);
        }
        return LinkStatus.join(watch, glasses);
    }

    private Notification build(String text) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("A21 garde la liaison")
                .setContentText(text)
                .setContentIntent(tap)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private static boolean hasDevice(Context app) {
        SharedPreferences p = prefs(app);
        return !p.getString("watch_address", "").isEmpty() || !p.getString("glasses_address", "").isEmpty();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(DevicesActivity.PREFS, Context.MODE_PRIVATE);
    }
}
