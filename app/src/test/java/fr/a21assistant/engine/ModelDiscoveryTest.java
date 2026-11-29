package fr.a21assistant.engine;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Réglage automatique du modèle, sans réseau réel. */
public class ModelDiscoveryTest {

    /** Faux réseau : quelques machines avec des ports ouverts et des réponses. */
    static final class FakeNet implements ModelDiscovery.Net {
        final Map<String, String> pages = new HashMap<>();
        final List<String> open = new ArrayList<>();
        @Override public boolean portOpen(String host, int port, int t) { return open.contains(host + ":" + port); }
        @Override public String get(String url, int t) { return pages.get(url); }
    }

    @Test public void voisinsDuMemeReseauPriveSeulement() {
        List<String> h = ModelDiscovery.neighbourHosts("192.168.1.42");
        assertEquals(253, h.size());
        assertTrue(h.contains("192.168.1.1"));
        assertFalse(h.contains("192.168.1.42"));
        assertTrue("jamais de balayage d'un réseau public", ModelDiscovery.neighbourHosts("8.8.8.8").isEmpty());
        assertTrue(ModelDiscovery.neighbourHosts(null).isEmpty());
    }

    @Test public void lectureDesListesDeModeles() {
        assertEquals(Arrays.asList("qwen2.5:7b-instruct", "llama3.2:3b"),
                ModelDiscovery.parseModels("{\"object\":\"list\",\"data\":[{\"id\":\"qwen2.5:7b-instruct\"},{\"id\":\"llama3.2:3b\"}]}"));
        assertEquals(Collections.singletonList("qwen3:8b"),
                ModelDiscovery.parseModels("{\"models\":[{\"name\":\"qwen3:8b\",\"size\":1}]}"));
        assertTrue(ModelDiscovery.parseModels("pas du json").isEmpty());
    }

    @Test public void qwenInstructDeTaillePratiqueEnPremier() {
        List<String> models = Arrays.asList("nomic-embed-text", "llama3.2:3b", "qwen2.5-coder:7b",
                "qwen2.5:0.5b", "qwen2.5:7b-instruct", "qwen2.5:72b-instruct");
        ModelDiscovery.Server s = new ModelDiscovery.Server("http://192.168.1.20:11434/v1", "Ollama", models);
        List<ModelDiscovery.Choice> r = ModelDiscovery.rank(Collections.singletonList(s));
        assertEquals("qwen2.5:7b-instruct", r.get(0).model);
        for (ModelDiscovery.Choice c : r) assertNotEquals("les modèles d'embedding sont exclus", "nomic-embed-text", c.model);
    }

    @Test public void reglageAutomatiqueCompletAvecRepliSansJson() {
        FakeNet net = new FakeNet();
        net.open.add("192.168.1.20:11434");
        net.pages.put("http://192.168.1.20:11434/v1/models",
                "{\"data\":[{\"id\":\"nomic-embed-text\"},{\"id\":\"qwen2.5:3b-instruct\"}]}");
        Fakes.Rig rig = new Fakes.Rig(false);
        List<String> log = new ArrayList<>();
        // Ce serveur refuse le mode JSON forcé, mais comprend sans.
        ModelDiscovery.ModelFactory factory = (c, json) -> new LanguageModel() {
            @Override public String name() { return c.model; }
            @Override public String complete(String s, String u, boolean j) {
                if (json) throw new IllegalStateException("HTTP 400");
                return "{\"type\":\"action\",\"action\":\"OUVRIR_REGLAGE\",\"params\":{\"reglage\":\"bluetooth\"},\"confiance\":0.95}";
            }
        };
        ModelDiscovery.Choice c = new ModelDiscovery(net, 8).autoConfigure(
                Collections.<String>emptyList(), ModelDiscovery.neighbourHosts("192.168.1.42"),
                rig.registry, factory, 3, log::add);
        assertNotNull(c);
        assertEquals("http://192.168.1.20:11434/v1", c.baseUrl);
        assertEquals("qwen2.5:3b-instruct", c.model);
        assertFalse(c.jsonMode);
        assertTrue(String.join("\n", log), log.get(log.size() - 1).startsWith("Modèle retenu"));
    }

    @Test public void modeleQuiNeComprendPasEstRefuse() {
        FakeNet net = new FakeNet();
        net.open.add("192.168.1.30:1234");
        net.pages.put("http://192.168.1.30:1234/v1/models", "{\"data\":[{\"id\":\"qwen2.5:1.5b\"}]}");
        Fakes.Rig rig = new Fakes.Rig(false);
        ModelDiscovery.ModelFactory bavard = (c, json) -> new Fakes.ScriptedModel().reply(
                "Bien sûr ! Je vais ouvrir le Bluetooth pour vous.", "Avec plaisir.");
        assertNull(new ModelDiscovery(net, 4).autoConfigure(Collections.<String>emptyList(),
                Collections.singletonList("192.168.1.30"), rig.registry, bavard, 3, null));
    }

    @Test public void repliSurLApiOllamaEtAucunServeur() {
        FakeNet net = new FakeNet();
        net.open.add("10.0.0.5:11434");
        net.pages.put("http://10.0.0.5:11434/api/tags", "{\"models\":[{\"name\":\"qwen3:4b\"}]}");
        List<ModelDiscovery.Server> s = new ModelDiscovery(net, 4).scan(Collections.<String>emptyList(),
                Collections.singletonList("10.0.0.5"), ModelDiscovery.DEFAULT_PORTS, null);
        assertEquals(1, s.size());
        assertEquals("Ollama", s.get(0).kind);
        assertTrue(new ModelDiscovery(new FakeNet(), 4).scan(Collections.<String>emptyList(),
                Arrays.asList("10.0.0.6", "10.0.0.7"), ModelDiscovery.DEFAULT_PORTS, null).isEmpty());
    }
}
