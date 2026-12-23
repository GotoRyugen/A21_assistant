package fr.a21assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client du pont local d'Echos (le PC du propriétaire), pour parler à Echos et à Seraya.
 *
 * Le pont n'écoute que sur le 127.0.0.1 du PC. Le téléphone l'atteint par le câble USB :
 * « Appairer.cmd », sur le PC, renvoie le 127.0.0.1:8791 du téléphone vers celui du PC
 * (adb reverse). A21 ne parle donc qu'à http://127.0.0.1:8791 — rien ne sort sur le Wi-Fi ni
 * sur Internet, et l'appli n'a le droit d'aucune autre adresse en clair
 * (res/xml/network_security_config.xml).
 *
 * Le jeton s'obtient une fois, contre le code à usage unique que le PC affiche et que le
 * propriétaire tape lui-même. Il est rangé dans le stockage privé de l'appli, n'est jamais
 * journalisé ni affiché, et part seulement dans l'en-tête « Authorization » vers le pont.
 *
 * Ce que le pont refuse (confirmer une action, arrêter Echos, lancer un outil…), A21 ne peut
 * pas le faire non plus : la liste blanche est tenue par le pont, sur le PC.
 */
final class EchosClient {
    interface Callback {
        /** {@code code} : code HTTP, ou 0 si le pont est injoignable. {@code body} n'est jamais null. */
        void done(int code, JSONObject body);
    }

    static final String BASE = "http://127.0.0.1:8791";
    private static final String PREFS = "a21_echos";
    private static final String KEY_TOKEN = "token";
    private static final int CONNECT_MS = 4_000;
    private static final int BODY_MAX = 512 * 1024;

    private static EchosClient instance;

    static synchronized EchosClient get(Context context) {
        if (instance == null) instance = new EchosClient(context.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    private EchosClient(Context app) {
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean paired() {
        return !prefs.getString(KEY_TOKEN, "").isEmpty();
    }

    /** Oublie le jeton : il faudra appairer de nouveau. */
    void forget() {
        prefs.edit().remove(KEY_TOKEN).apply();
    }

    /** Échange le code affiché sur le PC contre le jeton. Le code ne contient que des chiffres. */
    void pair(String code, Callback callback) {
        final String digits = code == null ? "" : code.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            callback.done(400, error("il faut le code affiché sur le PC"));
            return;
        }
        worker.execute(() -> {
            Result r = call("GET", "/appairer?code=" + digits, null, 10_000, false);
            String token = r.body.optString("token", "");
            if (r.code == 200 && !token.isEmpty()) {
                prefs.edit().putString(KEY_TOKEN, token).apply();
                r = new Result(200, new JSONObject());
            } else if (r.code == 200) {
                r = new Result(502, error("le pont n'a pas donné de jeton"));
            }
            deliver(callback, r);
        });
    }

    void get(String path, Callback callback) {
        worker.execute(() -> deliver(callback, call("GET", path, null, 20_000, true)));
    }

    void post(String path, JSONObject body, int timeoutSeconds, Callback callback) {
        worker.execute(() -> deliver(callback, call("POST", path, body, timeoutSeconds * 1000, true)));
    }

    // ------------------------------------------------------------------ réseau

    private static final class Result {
        final int code;
        final JSONObject body;

        Result(int code, JSONObject body) {
            this.code = code;
            this.body = body;
        }
    }

    private void deliver(Callback callback, Result r) {
        main.post(() -> callback.done(r.code, r.body));
    }

    private Result call(String method, String path, JSONObject body, int readMs, boolean withToken) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(readMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            String token = withToken ? prefs.getString(KEY_TOKEN, "") : "";
            if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(data.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(data);
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            JSONObject json;
            try {
                json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (Exception notJson) {
                json = new JSONObject();
            }
            return new Result(code, json);
        } catch (Exception e) {
            // Jamais le jeton ni l'adresse complète dans le message : seulement le genre de panne.
            return new Result(0, error("pont injoignable (" + e.getClass().getSimpleName() + ")"));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = stream.read(buffer)) > 0 && out.size() < BODY_MAX) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static JSONObject error(String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("error", message);
        } catch (Exception ignored) {
            // Une clé et une chaîne : put ne peut pas échouer.
        }
        return o;
    }
}
