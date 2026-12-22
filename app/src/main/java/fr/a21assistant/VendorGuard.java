package fr.a21assistant;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import fr.a21assistant.devices.VendorFault;

/**
 * Empêche une erreur interne du SDK des lunettes d'arrêter toute l'appli.
 *
 * Le SDK traite les réponses des lunettes sur le fil de l'écran, dans son propre code,
 * hors de portée d'un try/catch d'A21. Une réponse plus courte que prévu y lève une erreur
 * qui, sans cette garde, ferme l'appli (panne du 22/12 : lecture du volume).
 *
 * La garde ne retient que les erreurs nées dans le code du fabricant (voir VendorFault).
 * Toute autre erreur suit son cours normal.
 */
final class VendorGuard {
    interface Sink {
        void onVendorFault(Throwable error);
    }

    private static final String TAG = "A21Lunettes";
    private static boolean installed;

    private VendorGuard() {
    }

    static synchronized void install(Sink sink) {
        if (installed) return;
        installed = true;

        // Fil de l'écran : on reprend la boucle des messages après une erreur du SDK.
        new Handler(Looper.getMainLooper()).post(() -> {
            for (;;) {
                try {
                    Looper.loop();
                    return;
                } catch (RuntimeException e) {
                    if (!VendorFault.fromVendor(e)) throw e;
                    report(sink, e);
                }
            }
        });

        // Autres fils : une erreur du SDK arrête son fil, pas l'appli.
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            if (thread != Looper.getMainLooper().getThread() && VendorFault.fromVendor(error)) {
                report(sink, error);
                return;
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    private static void report(Sink sink, Throwable error) {
        Log.w(TAG, "erreur interne du SDK des lunettes, retenue", error);
        try {
            sink.onVendorFault(error);
        } catch (Throwable ignored) {
            // Le signalement ne doit jamais devenir une seconde panne.
        }
    }
}
