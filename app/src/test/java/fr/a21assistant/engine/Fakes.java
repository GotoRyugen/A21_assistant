package fr.a21assistant.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Doublures de test : téléphone, mémoire, horloge et modèle scriptés. */
final class Fakes {
    static final class Device implements DeviceControls {
        final List<String> calls = new ArrayList<>();
        boolean fail;
        @Override public void openSetting(String key) throws Exception { record("openSetting:" + key); }
        @Override public void startTimer(int seconds, String label) throws Exception { record("timer:" + seconds + ":" + label); }
        @Override public void setAlarm(int h, int m, String label) throws Exception { record("alarm:" + h + ":" + m); }
        @Override public void openDialer(String number) throws Exception { record("dial:" + number); }
        @Override public void webSearch(String q) throws Exception { record("search:" + q); }
        private void record(String c) throws Exception {
            if (fail) throw new IllegalStateException("appareil indisponible");
            calls.add(c);
        }
    }

    static final class Memory implements MemoryStore {
        final List<String> facts = new ArrayList<>();
        @Override public String remember(String text) { facts.add(text); return "1 souvenir écrit"; }
        @Override public List<String> recall(String q) {
            List<String> out = new ArrayList<>();
            for (String f : facts) if (f.toLowerCase().contains(q.toLowerCase())) out.add(f);
            return out;
        }
        @Override public String forget(String q) {
            int before = facts.size();
            facts.removeIf(f -> f.toLowerCase().contains(q.toLowerCase()));
            return (before - facts.size()) + " souvenir(s) oublié(s)";
        }
    }

    static final class Clock {
        long now = 1_700_000_000_000L;
        long get() { return now; }
    }

    /** Modèle qui renvoie des réponses écrites à l'avance et retient ce qu'on lui a envoyé. */
    static final class ScriptedModel implements LanguageModel {
        final List<String> replies = new ArrayList<>();
        final List<String> prompts = new ArrayList<>();
        boolean down;
        ScriptedModel reply(String... r) { Collections.addAll(replies, r); return this; }
        @Override public String name() { return "faux-qwen"; }
        @Override public String complete(String system, String user, boolean jsonOnly) {
            if (down) throw new IllegalStateException("connexion refusée");
            prompts.add(user);
            return replies.isEmpty() ? "{\"type\":\"inconnu\"}" : replies.remove(0);
        }
    }

    static final class Rig {
        final Device device = new Device();
        final Memory memory = new Memory();
        final Clock clock = new Clock();
        final ScriptedModel model = new ScriptedModel();
        final ActionRegistry registry = new ActionRegistry();
        final RuleInterpreter rules;
        final AssistantEngine engine;

        Rig(boolean withModel) {
            rules = StandardActions.install(registry, device, () -> memory, () -> "A21 est prêt.");
            IntentInterpreter i = withModel
                    ? new CompositeInterpreter(rules, new ModelInterpreter(model, true)) : rules;
            engine = new AssistantEngine(registry, i, ConfirmationPolicy.standard(), clock::get, new EngineJournal(500));
        }
    }

    private Fakes() { }
}
