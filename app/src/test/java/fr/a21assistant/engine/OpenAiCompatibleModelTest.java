package fr.a21assistant.engine;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Le client parle bien le format « chat/completions » (Ollama, LM Studio, llama.cpp…). */
public class OpenAiCompatibleModelTest {
    private ServerSocket server;
    private Thread loop;
    private final AtomicReference<JSONObject> lastRequest = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile String answer;

    /** Mini serveur HTTP (java.base uniquement : les tests Android n'ont pas com.sun.net.httpserver). */
    @Before public void start() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        loop = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    handle(s);
                } catch (Exception ignored) { }
            }
        });
        loop.setDaemon(true);
        loop.start();
    }

    private void handle(Socket s) throws Exception {
        InputStream in = s.getInputStream();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int c, state = 0;
        while (state < 4 && (c = in.read()) >= 0) {
            head.write(c);
            state = (c == '\r' || c == '\n') ? state + 1 : 0;
        }
        int length = 0;
        String auth = null;
        for (String line : new String(head.toByteArray(), StandardCharsets.UTF_8).split("\r\n")) {
            int i = line.indexOf(':');
            if (i < 0) continue;
            String k = line.substring(0, i).trim().toLowerCase(java.util.Locale.ROOT);
            String v = line.substring(i + 1).trim();
            if (k.equals("content-length")) length = Integer.parseInt(v);
            if (k.equals("authorization")) auth = v;
        }
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(body, read, length - read);
            if (n < 0) break;
            read += n;
        }
        lastRequest.set(new JSONObject(new String(body, StandardCharsets.UTF_8)));
        lastAuth.set(auth);
        JSONObject resp = new JSONObject().put("choices", new org.json.JSONArray()
                .put(new JSONObject().put("message", new JSONObject().put("role", "assistant").put("content", answer))));
        byte[] out = resp.toString().getBytes(StandardCharsets.UTF_8);
        OutputStream os = s.getOutputStream();
        os.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        os.write(out);
        os.flush();
    }

    @After public void stop() throws Exception { server.close(); }

    private String base() { return "http://127.0.0.1:" + server.getLocalPort() + "/v1"; }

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
