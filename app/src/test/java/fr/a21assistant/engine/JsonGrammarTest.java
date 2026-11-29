package fr.a21assistant.engine;

import org.junit.Test;

import static org.junit.Assert.*;

public class JsonGrammarTest {
    @Test public void grammaireCouvreLeCatalogueEtLesChoix() {
        Fakes.Rig rig = new Fakes.Rig(false);
        String g = JsonGrammar.forCatalogue(rig.registry, true);
        for (ActionSpec s : rig.registry.all()) assertTrue(s.id, g.contains("\\\"" + s.id + "\\\""));
        assertTrue(g.contains("\"\\\"mode_avion\\\"\""));
        assertTrue(g.contains("reponse ::="));
        assertFalse(JsonGrammar.forCatalogue(rig.registry, false).contains("reponse"));
        assertFalse("aucune action inventable", g.contains("EXECUTER"));
    }

    @Test public void modeleContraintRecoitLaGrammaire() throws Exception {
        Fakes.Rig rig = new Fakes.Rig(false);
        final String[] seen = new String[1];
        ConstrainedLanguageModel m = new ConstrainedLanguageModel() {
            @Override public String name() { return "local"; }
            @Override public String complete(String s, String u, String g) { seen[0] = g; return "{\"type\":\"inconnu\"}"; }
            @Override public String complete(String s, String u, boolean j) { throw new AssertionError("chemin non contraint"); }
        };
        new ModelInterpreter(m, false).interpret("bonjour", rig.registry);
        assertNotNull(seen[0]);
        assertTrue(seen[0].startsWith("root ::="));
    }
}
