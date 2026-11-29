package fr.a21assistant.engine;

import com.sun.net.httpserver.HttpServer;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Le client parle bien le format « chat/completions » (Ollama, LM Studio, llama.cpp…). */
public class OpenAiCompatibleModelTest {
    private HttpServer server;
    private final AtomicReference<JSONObject> lastRequest = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile String answer;

    @Before public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", ex -> {
            try (InputStream in = ex.getRequestBody()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                lastRequest.set(new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8)));
            }
            lastAuth.set(ex.getRequestHeaders().getFirst("Authorization"));
            JSONObject resp = new JSONObject().put("choices", new org.json.JSONArray()
                    .put(new JSONObject().put("message", new JSONObject().put("role", "assistant").put("content", answer))));
            byte[] out = resp.toString().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(out); }
        });
        server.start();
    }

    @After public void stop() { server.stop(0); }

    private String base() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1"; }

    @Test public void finDeChaineAvecQwenSimule() throws Exception {
        answer = "{\"type\":\"action\",\"action\":\"MINUTEUR\",\"params\":{\"duree\":\"1200\"},\"confiance\":0.9}";
        Fakes.Rig rig = new Fakes.Rig(false);
        LanguageModel qwen = new OpenAiCompatibleModel(base(), "qwen2.5:3b-instruct", "", 5000, true);
        rig.engine.setInterpreter(new CompositeInterpreter(rig.rules, new ModelInterpreter(qwen, true)));

        EngineResponse r = rig.engine.handle("concentre-moi vingt minutes", Origin.VOIX_LOCALE);

        assertEquals(EngineResponse.Status.EXECUTEE, r.status);
        assertEquals("timer:1200:null", rig.device.calls.get(0));
        JSONObject req = lastRequest.get();
        assertEquals("qwen2.5:3b-instruct", req.getString("model"));
        assertEquals(0, req.getInt("temperature"));
        assertEquals("json_object", req.getJSONObject("response_format").getString("type"));
        assertTrue(req.getJSONArray("messages").getJSONObject(0).getString("content").contains("OUVRIR_REGLAGE"));
        assertEquals("Demande : concentre-moi vingt minutes",
                req.getJSONArray("messages").getJSONObject(1).getString("content"));
        assertNull("pas de clé envoyée si aucune n'est configurée", lastAuth.get());
    }

    @Test public void cleEtModeJsonDesactivable() throws Exception {
        answer = "{\"type\":\"inconnu\"}";
        new OpenAiCompatibleModel(base(), "autre-modele", "secret-test", 5000, false).complete("s", "u", true);
        assertEquals("Bearer secret-test", lastAuth.get());
        assertFalse(lastRequest.get().has("response_format"));
    }
}
