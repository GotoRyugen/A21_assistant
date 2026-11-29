package fr.a21assistant.engine;

import org.junit.Assume;
import org.junit.Test;

/**
 * Mesure la compréhension d'un VRAI modèle sur le corpus (hors règles).
 * Ignoré sauf si A21_MODEL_URL est défini, par exemple pour Qwen sous Ollama sur le PC :
 *
 *   A21_MODEL_URL=http://localhost:11434/v1 A21_MODEL_NAME=qwen2.5:3b-instruct \
 *     gradle :app:testDebugUnitTest --tests '*ModelBenchmarkTest*' -i
 *
 * Clé éventuelle par la variable d'environnement A21_MODEL_KEY (jamais dans le code).
 * Comparer deux modèles = lancer deux fois avec un A21_MODEL_NAME différent.
 */
public class ModelBenchmarkTest {
    @Test public void mesurerLeModele() throws Exception {
        String url = System.getenv("A21_MODEL_URL");
        Assume.assumeTrue("A21_MODEL_URL non défini : banc d'essai ignoré", url != null && !url.isEmpty());
        String name = System.getenv("A21_MODEL_NAME") == null ? "qwen2.5:3b-instruct" : System.getenv("A21_MODEL_NAME");
        LanguageModel model = new OpenAiCompatibleModel(url, name, System.getenv("A21_MODEL_KEY"), 120_000, true);
        Fakes.Rig rig = new Fakes.Rig(false);
        ModelInterpreter mi = new ModelInterpreter(model, true);
        int ok = 0, total = 0;
        long t0 = System.currentTimeMillis();
        for (ComprehensionCorpus.Case c : ComprehensionCorpus.load()) {
            total++;
            String err;
            try {
                err = CorpusCheck.check(c, mi.interpret(c.utterance, rig.registry), rig.registry);
            } catch (Exception e) {
                err = "exception : " + e.getMessage();
            }
            if (err == null) ok++;
            System.out.println((err == null ? "OK    " : "ÉCART ") + c + (err == null ? "" : "  — " + err));
        }
        long ms = System.currentTimeMillis() - t0;
        System.out.printf("%n%s : %d/%d compris (%.0f %%), %d ms par phrase en moyenne%n",
                name, ok, total, 100.0 * ok / total, ms / Math.max(1, total));
    }
}
