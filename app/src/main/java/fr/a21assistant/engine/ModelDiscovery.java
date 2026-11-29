package fr.a21assistant.engine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Réglage automatique du modèle : cherche sur le réseau local un serveur compatible
 * OpenAI (Ollama, LM Studio, llama.cpp), choisit le meilleur modèle disponible
 * (Qwen en priorité) et vérifie qu'il comprend vraiment avant de l'activer.
 */
public final class ModelDiscovery {
    /** Ports usuels : Ollama, LM Studio, llama.cpp server. */
    public static final int[] DEFAULT_PORTS = {11434, 1234, 8080};

    /** Accès réseau, remplaçable en test. */
    public interface Net {
        boolean portOpen(String host, int port, int timeoutMs);
        String get(String url, int timeoutMs) throws Exception;
    }

    public static final class Server {
        public final String baseUrl;
        public final String kind;
        public final List<String> models;

        Server(String baseUrl, String kind, List<String> models) {
            this.baseUrl = baseUrl;
            this.kind = kind;
            this.models = Collections.unmodifiableList(models);
        }

        @Override public String toString() { return kind + " " + baseUrl + " " + models; }
    }

    /** Résultat final : serveur + modèle vérifié. */
    public static final class Choice {
        public final String baseUrl;
        public final String model;
        public final String kind;
        public final boolean jsonMode;

        public Choice(String baseUrl, String model, String kind, boolean jsonMode) {
            this.baseUrl = baseUrl;
            this.model = model;
            this.kind = kind;
            this.jsonMode = jsonMode;
        }

        @Override public String toString() { return model + " via " + kind + " (" + baseUrl + ")"; }
    }

    /** Progression lisible, pour l'interface. */
    public interface Progress {
        void step(String message);
    }

    private final Net net;
    private final int threads;

    public ModelDiscovery(Net net, int threads) {
        this.net = net;
        this.threads = threads;
    }

    public ModelDiscovery() {
        this(new UrlNet(), 48);
    }

    /** Adresses du même réseau /24 que le téléphone (hors lui-même). Toujours limité à 254 hôtes. */
    public static List<String> neighbourHosts(String ownIpv4) {
        List<String> out = new ArrayList<>();
        if (ownIpv4 == null || !ownIpv4.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")) return out;
        if (!OpenAiCompatibleModel.isPrivateHost(ownIpv4)) return out; // jamais de balayage hors réseau privé
        String prefix = ownIpv4.substring(0, ownIpv4.lastIndexOf('.') + 1);
        for (int i = 1; i <= 254; i++) {
            String h = prefix + i;
            if (!h.equals(ownIpv4)) out.add(h);
        }
        return out;
    }

    /** Cherche les serveurs ; les hôtes « préférés » (dernier serveur connu…) passent en premier. */
    public List<Server> scan(List<String> preferred, List<String> hosts, int[] ports, Progress progress) {
        List<String> all = new ArrayList<>();
        for (String h : preferred) if (h != null && !all.contains(h)) all.add(h);
        for (String h : hosts) if (!all.contains(h)) all.add(h);
        if (progress != null) progress.step("Recherche d'un serveur IA sur " + all.size() + " adresse(s) du Wi-Fi…");

        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(threads, all.size() * ports.length)));
        List<Future<Server>> futures = new ArrayList<>();
        for (String h : all) {
            for (int port : ports) {
                futures.add(pool.submit(() -> probe(h, port)));
            }
        }
        List<Server> found = new ArrayList<>();
        for (Future<Server> f : futures) {
            try {
                Server s = f.get(20, TimeUnit.SECONDS);
                if (s != null && !s.models.isEmpty()) {
                    found.add(s);
                    if (progress != null) progress.step("Trouvé : " + s.kind + " sur " + s.baseUrl);
                }
            } catch (Exception ignored) { }
        }
        pool.shutdownNow();
        return found;
    }

    private Server probe(String host, int port) {
        if (!net.portOpen(host, port, 300)) return null;
        String base = "http://" + host + ":" + port;
        String kind = port == 11434 ? "Ollama" : port == 1234 ? "LM Studio" : "serveur IA";
        List<String> models = new ArrayList<>();
        try {
            models = parseModels(net.get(base + "/v1/models", 2500));
        } catch (Exception ignored) { }
        if (models.isEmpty()) {
            try {
                models = parseModels(net.get(base + "/api/tags", 2500));
                if (!models.isEmpty()) kind = "Ollama";
            } catch (Exception ignored) { }
        }
        return new Server(base + "/v1", kind, models);
    }

    /** Lit la liste des modèles au format OpenAI ({"data":[{"id"}]}) ou Ollama ({"models":[{"name"}]}). */
    public static List<String> parseModels(String json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray data = o.optJSONArray("data");
            if (data != null) {
                for (int i = 0; i < data.length(); i++) {
                    JSONObject m = data.optJSONObject(i);
                    if (m != null && !m.optString("id", "").isEmpty()) out.add(m.optString("id"));
                }
            }
            JSONArray models = o.optJSONArray("models");
            if (models != null) {
                for (int i = 0; i < models.length(); i++) {
                    JSONObject m = models.optJSONObject(i);
                    if (m == null) continue;
                    String n = m.optString("name", m.optString("model", ""));
                    if (!n.isEmpty() && !out.contains(n)) out.add(n);
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Note un modèle pour la compréhension de commandes : plus haut = meilleur choix. */
    public static int score(String model) {
        String m = model.toLowerCase(Locale.ROOT);
        if (m.contains("embed") || m.contains("bge") || m.contains("nomic") || m.contains("whisper")
                || m.contains("vision") || m.contains("-vl") || m.contains("llava") || m.contains("rerank")) return -1000;
        int s = 0;
        if (m.contains("qwen")) s += 100;
        else if (m.contains("llama") || m.contains("mistral") || m.contains("gemma") || m.contains("phi")) s += 50;
        if (m.contains("instruct") || m.contains("chat")) s += 20;
        if (m.contains("coder")) s -= 30;
        java.util.regex.Matcher size = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)b\\b").matcher(m);
        if (size.find()) {
            double b = Double.parseDouble(size.group(1));
            // Assez grand pour bien comprendre, assez petit pour répondre vite.
            if (b < 1) s -= 40;
            else if (b <= 2) s += 0;
            else if (b <= 9) s += 30;
            else if (b <= 15) s += 20;
            else s += 5;
        }
        return s;
    }

    /** Candidats triés du meilleur au moins bon (modèles inutilisables exclus). */
    public static List<Choice> rank(List<Server> servers) {
        List<Object[]> scored = new ArrayList<>();
        for (Server srv : servers) {
            for (String m : srv.models) {
                int sc = score(m);
                if (sc > -1000) scored.add(new Object[]{sc, new Choice(srv.baseUrl, m, srv.kind, true)});
            }
        }
        Collections.sort(scored, (a, b) -> Integer.compare((Integer) b[0], (Integer) a[0]));
        List<Choice> out = new ArrayList<>();
        for (Object[] o : scored) out.add((Choice) o[1]);
        return out;
    }

    /** Fabrique de modèle, remplaçable en test. */
    public interface ModelFactory {
        LanguageModel create(Choice c, boolean jsonMode);
    }

    /**
     * Vérifie qu'un modèle comprend réellement : une demande test doit donner l'action attendue.
     * Essaie d'abord avec la sortie JSON forcée, puis sans (certains serveurs la refusent).
     */
    public static Choice verify(Choice c, ActionRegistry registry, ModelFactory factory) {
        for (boolean json : new boolean[]{true, false}) {
            try {
                ModelInterpreter mi = new ModelInterpreter(factory.create(c, json), false);
                Understanding u = mi.interpret("montre-moi les réglages bluetooth", registry);
                if (u.kind == Understanding.Kind.ACTION && StandardActions.OUVRIR_REGLAGE.equals(u.request.actionId)
                        && "bluetooth".equals(Text.normalize(String.valueOf(u.request.params.get("reglage"))))) {
                    return new Choice(c.baseUrl, c.model, c.kind, json);
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    /** Tout le réglage automatique : balayage, classement, vérification. Null si rien d'utilisable. */
    public Choice autoConfigure(List<String> preferred, List<String> hosts, ActionRegistry registry,
                                ModelFactory factory, int maxTries, Progress progress) {
        List<Server> servers = scan(preferred, hosts, DEFAULT_PORTS, progress);
        if (servers.isEmpty()) {
            if (progress != null) progress.step("Aucun serveur IA trouvé sur ce Wi-Fi.");
            return null;
        }
        int tries = 0;
        for (Choice c : rank(servers)) {
            if (tries++ >= maxTries) break;
            if (progress != null) progress.step("Test de " + c.model + "…");
            Choice ok = verify(c, registry, factory);
            if (ok != null) {
                if (progress != null) progress.step("Modèle retenu : " + ok);
                return ok;
            }
        }
        if (progress != null) progress.step("Des serveurs ont été trouvés, mais aucun modèle n'a réussi le test.");
        return null;
    }

    /** Implémentation réseau réelle. */
    public static final class UrlNet implements Net {
        @Override public boolean portOpen(String host, int port, int timeoutMs) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, port), timeoutMs);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @Override public String get(String url, int timeoutMs) throws Exception {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setRequestProperty("Accept", "application/json");
                if (c.getResponseCode() != 200) return null;
                StringBuilder sb = new StringBuilder();
                try (InputStream in = c.getInputStream();
                     BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null && sb.length() < 500_000) sb.append(line);
                }
                return sb.toString();
            } finally {
                c.disconnect();
            }
        }
    }
}
