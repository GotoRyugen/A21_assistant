package fr.a21assistant;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import fr.a21assistant.engine.ModelDiscovery;
import fr.a21assistant.engine.OpenAiCompatibleModel;

/**
 * Réglages automatiques : trouve le serveur IA du réseau Wi-Fi (Ollama, LM Studio, llama.cpp),
 * choisit et teste le meilleur modèle, puis l'active. Aucun balayage sur les données mobiles.
 */
final class AutoConfig {
    interface Listener {
        void onProgress(String message);
        void onDone(boolean success, String message);
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private AutoConfig() { }

    static boolean isRunning() { return RUNNING.get(); }

    /** Adresse IPv4 du téléphone sur le Wi-Fi/Ethernet, ou null (données mobiles, hors ligne). */
    static String localWifiIpv4(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return null;
        Network n = cm.getActiveNetwork();
        if (n == null) return null;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        if (caps == null || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        LinkProperties lp = cm.getLinkProperties(n);
        if (lp == null) return null;
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (la.getAddress() instanceof Inet4Address && !la.getAddress().isLoopbackAddress()) {
                return la.getAddress().getHostAddress();
            }
        }
        return null;
    }

    /** Vérification rapide du serveur actuel (thread de travail). */
    static boolean currentServerAnswers(A21Core core) {
        String url = core.modelPrefs.getString("url", "");
        if (url.isEmpty()) return false;
        try {
            return new ModelDiscovery.UrlNet().get(url + "/models", 2000) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /** Lance la recherche en arrière-plan ; les rappels arrivent sur le thread d'interface. */
    static void run(Context context, A21Core core, Listener listener) {
        Handler ui = new Handler(Looper.getMainLooper());
        if (!RUNNING.compareAndSet(false, true)) {
            ui.post(() -> listener.onProgress("Recherche déjà en cours…"));
            return;
        }
        new Thread(() -> {
            try {
                String ip = localWifiIpv4(context);
                if (ip == null) {
                    finish(ui, listener, false, "Connecte le téléphone au même Wi-Fi que le PC pour trouver le modèle IA.");
                    return;
                }
                List<String> preferred = new ArrayList<>();
                String last = core.modelPrefs.getString("last_host", "");
                if (!last.isEmpty()) preferred.add(last);
                ModelDiscovery.Choice c = new ModelDiscovery().autoConfigure(preferred, ModelDiscovery.neighbourHosts(ip),
                        core.engine.registry(),
                        (choice, json) -> new OpenAiCompatibleModel(choice.baseUrl, choice.model, "", 45_000, json),
                        3, msg -> ui.post(() -> listener.onProgress(msg)));
                if (c == null) {
                    finish(ui, listener, false, "Aucun modèle IA utilisable trouvé. Sur le PC : lancer Ollama avec "
                            + "OLLAMA_HOST=0.0.0.0 et autoriser le port 11434 dans le pare-feu. "
                            + "A21 continue avec les commandes locales.");
                    return;
                }
                String host = c.baseUrl.replaceAll("^https?://", "").replaceAll("[:/].*$", "");
                core.modelPrefs.edit()
                        .putBoolean("enabled", true)
                        .putString("url", c.baseUrl)
                        .putString("model", c.model)
                        .putString("kind", c.kind)
                        .putString("key", "")
                        .putBoolean("json_mode", c.jsonMode)
                        .putString("last_host", host)
                        .putLong("auto_at", System.currentTimeMillis())
                        .apply();
                core.reloadSettings();
                finish(ui, listener, true, "Modèle activé automatiquement : " + c.model + " (" + c.kind + " sur " + host + ").");
            } catch (Exception e) {
                finish(ui, listener, false, "Recherche interrompue : " + e.getMessage());
            }
        }, "a21-autoconfig").start();
    }

    private static void finish(Handler ui, Listener l, boolean ok, String msg) {
        RUNNING.set(false);
        ui.post(() -> l.onDone(ok, msg));
    }
}
