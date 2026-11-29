package fr.a21assistant.engine;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Outils de texte pour le français parlé. */
public final class Text {
    private static final Pattern YES = Pattern.compile(
            "^(oui|ouais|ok|okay|d'accord|daccord|vas-y|vas y|go|confirme|je confirme|c'est bon|valide|"
            + "oui vas-y|oui confirme|oui merci|exactement|parfait|fais-le|fais le)[ .!]*$");
    private static final Pattern NO = Pattern.compile(
            "^(non|non merci|annule|annuler|stop|arrete|laisse tomber|pas maintenant|surtout pas|refuse|"
            + "non annule|ne fais rien|oublie ca)[ .!]*$");

    private Text() { }

    /**
     * Minuscules, sans accents, apostrophes typographiques remplacées.
     * La longueur est conservée caractère pour caractère (hors cas exotiques),
     * ce qui permet d'utiliser les positions trouvées dans le texte normalisé
     * pour extraire le texte original.
     */
    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '’' || c == '‘' || c == '`' || c == '´') {
                out.append('\'');
                continue;
            }
            if (c == ' ' || c == ' ') {
                out.append(' ');
                continue;
            }
            String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
            char base = d.isEmpty() ? c : d.charAt(0);
            out.append(Character.toLowerCase(base));
        }
        return out.toString();
    }

    public static boolean isYes(String utterance) {
        return YES.matcher(normalize(utterance).trim()).matches();
    }

    public static boolean isNo(String utterance) {
        return NO.matcher(normalize(utterance).trim()).matches();
    }

    public static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
