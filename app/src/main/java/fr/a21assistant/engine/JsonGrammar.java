package fr.a21assistant.engine;

import java.util.List;

/**
 * Génère, à partir du catalogue, une grammaire GBNF (format llama.cpp) qui n'autorise
 * QUE les réponses valides : identifiants d'action existants, paramètres déclarés
 * pour cette action, valeurs de la liste fermée pour les choix, chiffres pour les nombres.
 * Le modèle ne peut physiquement pas produire autre chose.
 */
public final class JsonGrammar {
    private JsonGrammar() { }

    public static String forCatalogue(ActionRegistry registry, boolean allowConversation) {
        StringBuilder g = new StringBuilder();
        g.append("root ::= action | clarification | inconnu").append(allowConversation ? " | reponse" : "").append('\n');
        g.append("inconnu ::= \"{\\\"type\\\":\\\"inconnu\\\"}\"\n");
        g.append("clarification ::= \"{\\\"type\\\":\\\"clarification\\\",\\\"question\\\":\" text \"}\"\n");
        if (allowConversation) g.append("reponse ::= \"{\\\"type\\\":\\\"reponse\\\",\\\"texte\\\":\" text \"}\"\n");
        g.append("text ::= \"\\\"\" char* \"\\\"\"\n");
        g.append("char ::= [^\"\\\\\\n\\r] | \"\\\\\" [\"\\\\/nrt]\n");
        g.append("digits ::= [0-9] [0-9]? [0-9]? [0-9]? [0-9]? [0-9]?\n");
        g.append("conf ::= \"0.\" [0-9] [0-9]? | \"1.0\"\n");

        List<ActionSpec> specs = registry.all();
        StringBuilder action = new StringBuilder("action ::=");
        for (int a = 0; a < specs.size(); a++) {
            ActionSpec s = specs.get(a);
            action.append(a == 0 ? " " : " | ").append("act-").append(a);
            g.append("act-").append(a).append(" ::= \"{\\\"type\\\":\\\"action\\\",\\\"action\\\":\\\"")
                    .append(s.id).append("\\\",\\\"params\\\":{\" params-").append(a)
                    .append(" \"},\\\"confiance\\\":\" conf \"}\"\n");
            int n = s.params.size();
            // Paramètres facultatifs, chacun au plus une fois, dans l'ordre déclaré.
            StringBuilder params = new StringBuilder("params-" + a + " ::= \"\"");
            for (int i = 0; i < n; i++) params.append(" | v-").append(a).append('-').append(i).append(tail(a, i, n));
            g.append(params).append('\n');
            for (int i = 0; i < n; i++) {
                if (i < n - 1) {
                    StringBuilder rest = new StringBuilder("rest-" + a + "-" + i + " ::= \"\"");
                    for (int j = i + 1; j < n; j++) rest.append(" | \",\" v-").append(a).append('-').append(j).append(tail(a, j, n));
                    g.append(rest).append('\n');
                }
                ParamSpec p = s.params.get(i);
                g.append("v-").append(a).append('-').append(i).append(" ::= \"\\\"").append(p.name).append("\\\":\" ")
                        .append(value(p)).append('\n');
            }
        }
        g.append(action).append('\n');
        return g.toString();
    }

    private static String tail(int a, int i, int n) {
        return i < n - 1 ? " rest-" + a + "-" + i : "";
    }

    private static String value(ParamSpec p) {
        switch (p.type) {
            case CHOIX: {
                StringBuilder sb = new StringBuilder("(");
                for (int i = 0; i < p.choices.size(); i++) {
                    sb.append(i == 0 ? "" : " | ").append("\"\\\"").append(p.choices.get(i)).append("\\\"\"");
                }
                return sb.append(")").toString();
            }
            case ENTIER:
            case DUREE_SECONDES:
                return "\"\\\"\" digits \"\\\"\"";
            case TEXTE:
            default:
                return "text";
        }
    }
}
