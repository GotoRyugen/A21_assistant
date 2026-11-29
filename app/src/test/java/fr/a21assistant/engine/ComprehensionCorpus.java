package fr.a21assistant.engine;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lecture du corpus comprehension_fr.tsv. */
final class ComprehensionCorpus {
    static final class Case {
        final String utterance;
        final String action;
        final Map<String, String> params;
        Case(String u, String a, Map<String, String> p) { utterance = u; action = a; params = p; }
        boolean expectsNothing() { return "-".equals(action); }
        @Override public String toString() { return "« " + utterance + " » → " + action + params; }
    }

    static List<Case> load() throws Exception {
        InputStream in = ComprehensionCorpus.class.getClassLoader().getResourceAsStream("comprehension_fr.tsv");
        if (in == null) throw new IllegalStateException("corpus introuvable");
        List<Case> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                String[] cols = line.split("\t", -1);
                Map<String, String> params = new LinkedHashMap<>();
                if (cols.length > 2 && !cols[2].trim().isEmpty()) {
                    for (String kv : cols[2].split(";")) {
                        int eq = kv.indexOf('=');
                        params.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
                    }
                }
                out.add(new Case(cols[0], cols[1].trim(), params));
            }
        }
        return out;
    }

    private ComprehensionCorpus() { }
}
