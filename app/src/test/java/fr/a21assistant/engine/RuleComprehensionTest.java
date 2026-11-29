package fr.a21assistant.engine;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

/** Étape 1 — COMPRENDRE : les règles reconnaissent tout le corpus explicite, sans faux positif. */
public class RuleComprehensionTest {
    @Test public void reglesComprennentLeCorpus() throws Exception {
        Fakes.Rig rig = new Fakes.Rig(false);
        List<String> errors = new ArrayList<>();
        int n = 0;
        for (ComprehensionCorpus.Case c : ComprehensionCorpus.load()) {
            n++;
            String err = CorpusCheck.check(c, rig.rules.interpret(c.utterance, rig.registry), rig.registry);
            if (err != null) errors.add(c + " : " + err);
        }
        assertTrue(n >= 30);
        assertTrue("Erreurs de compréhension :\n" + String.join("\n", errors), errors.isEmpty());
    }
}
