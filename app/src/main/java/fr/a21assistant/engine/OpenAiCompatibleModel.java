package fr.a21assistant.engine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Client pour tout serveur exposant l'API « chat/completions » au format OpenAI :
 * Ollama (http://IP-du-PC:11434/v1), llama.cpp server, LM Studio, vLLM, ou un service distant.
 * Passer de Qwen à un autre modèle = changer {@code model} (et éventuellement l'adresse).
 *
 * Sécurité : HTTPS obligatoire, sauf vers une adresse locale/privée (PC du réseau domestique).
 */
public final class OpenAiCompatibleModel implements LanguageModel {
    private final String baseUrl;
    private final String model;
    private final String apiKey;
    private final int timeoutMs;
    private final boolean jsonMode;

    public OpenAiCompatibleModel(String baseUrl, String model, String apiKey, int timeoutMs, boolean jsonMode) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        checkUrl(b);
        if (model == null || model.trim().isEmpty()) throw new IllegalArgumentException("Nom du modèle manquant.");
        this.baseUrl = b;
        this.model = model.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeoutMs = timeoutMs;
        this.jsonMode = jsonMode;
    }

    @Override public String name() { return model; }

    static void checkUrl(String url) {
        URL u;
        try {
            u = new URL(url);
        } catch (Exception e) {
            throw new IllegalArgumentException("Adresse du modèle invalide.");
        }
        if ("https".equals(u.getProtocol())) return;
        if ("http".equals(u.getProtocol()) && isPrivateHost(u.getHost())) return;
        throw new IllegalArgumentException("Adresse du modèle : HTTPS obligatoire (HTTP accepté seulement sur le réseau local).");
    }

    static boolean isPrivateHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".local") || h.endsWith(".lan")) return true;
        if (!h.matches("[0-9.]+")) return false; // pas de résolution DNS pour décider
        try {
            InetAddress a = InetAddress.getByName(h);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }

    @Override public String complete(String system, String user, boolean jsonOnly) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("temperature", 0);
        body.put("stream", false);
        body.put("max_tokens", 400);
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", system));
        messages.put(new JSONObject().put("role", "user").put("content", user));
        body.put("messages", messages);
        if (jsonOnly && jsonMode) body.put("response_format", new JSONObject().put("type", "json_object"));

        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(baseUrl + "/chat/completions").openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(Math.min(timeoutMs, 8000));
            c.setReadTimeout(timeoutMs);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "application/json");
            if (!apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (in != null) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null && sb.length() < 200_000) sb.append(line).append('\n');
                }
            }
            if (code < 200 || code >= 300) throw new IllegalStateException("le serveur du modèle a répondu HTTP " + code);
            JSONObject resp = new JSONObject(sb.toString());
            JSONArray choices = resp.optJSONArray("choices");
            if (choices == null || choices.length() == 0) throw new IllegalStateException("réponse vide du modèle");
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            return msg == null ? "" : msg.optString("content", "");
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
