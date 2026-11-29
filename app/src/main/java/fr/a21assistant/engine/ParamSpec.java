package fr.a21assistant.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** Déclaration et validation d'un paramètre d'action. */
public final class ParamSpec {
    public enum Type { TEXTE, CHOIX, ENTIER, DUREE_SECONDES }

    public final String name;
    public final Type type;
    public final boolean required;
    public final String description;
    /** Question posée à l'utilisateur quand le paramètre manque. */
    public final String question;
    public final List<String> choices;
    public final long min;
    public final long max;
    public final int maxLength;
    private final Pattern pattern;

    private ParamSpec(Builder b) {
        this.name = b.name;
        this.type = b.type;
        this.required = b.required;
        this.description = b.description;
        this.question = b.question != null ? b.question : "Peux-tu préciser « " + b.name + " » ?";
        this.choices = Collections.unmodifiableList(new ArrayList<>(b.choices));
        this.min = b.min;
        this.max = b.max;
        this.maxLength = b.maxLength;
        this.pattern = b.pattern;
    }

    public static Builder texte(String name) { return new Builder(name, Type.TEXTE); }
    public static Builder choix(String name, String... values) {
        Builder b = new Builder(name, Type.CHOIX);
        b.choices.addAll(Arrays.asList(values));
        return b;
    }
    public static Builder entier(String name, long min, long max) {
        Builder b = new Builder(name, Type.ENTIER);
        b.min = min;
        b.max = max;
        return b;
    }
    public static Builder duree(String name, long minSeconds, long maxSeconds) {
        Builder b = new Builder(name, Type.DUREE_SECONDES);
        b.min = minSeconds;
        b.max = maxSeconds;
        return b;
    }

    /**
     * Valide et normalise une valeur brute.
     * @return la valeur canonique, ou null si la valeur est absente et le paramètre facultatif.
     */
    public String validate(String raw) throws ValidationException {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            if (required) throw new ValidationException(name, question);
            return null;
        }
        switch (type) {
            case TEXTE:
                if (value.length() > maxLength) {
                    throw new ValidationException(name, "Le texte est trop long (" + maxLength + " caractères maximum).");
                }
                if (pattern != null && !pattern.matcher(value).matches()) {
                    throw new ValidationException(name, question);
                }
                return value;
            case CHOIX: {
                String n = Text.normalize(value).replaceAll("[\\s_\\-']", "");
                for (String c : choices) {
                    if (c.replace("_", "").equals(n)) return c;
                }
                throw new ValidationException(name, "Valeur non prise en charge pour « " + name
                        + " ». Possibles : " + String.join(", ", choices) + ".");
            }
            case ENTIER: {
                long v;
                try {
                    v = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    Long words = FrenchParsing.parseNumber(Text.normalize(value));
                    if (words == null) throw new ValidationException(name, question);
                    v = words;
                }
                if (v < min || v > max) {
                    throw new ValidationException(name, "« " + name + " » doit être entre " + min + " et " + max + ".");
                }
                return Long.toString(v);
            }
            case DUREE_SECONDES: {
                Long seconds;
                try {
                    seconds = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    seconds = FrenchParsing.parseDuration(Text.normalize(value));
                }
                if (seconds == null) throw new ValidationException(name, question);
                if (seconds < min || seconds > max) {
                    throw new ValidationException(name, "La durée doit être comprise entre "
                            + FrenchParsing.formatDuration(min) + " et " + FrenchParsing.formatDuration(max) + ".");
                }
                return Long.toString(seconds);
            }
            default:
                throw new ValidationException(name, question);
        }
    }

    /** Description compacte pour le catalogue envoyé au modèle. */
    public String describeForModel() {
        StringBuilder sb = new StringBuilder(name).append(" (");
        switch (type) {
            case TEXTE: sb.append("texte"); break;
            case CHOIX: sb.append("un parmi : ").append(String.join(" | ", choices)); break;
            case ENTIER: sb.append("entier ").append(min).append("..").append(max); break;
            case DUREE_SECONDES: sb.append("durée en secondes, entier"); break;
        }
        sb.append(required ? ", obligatoire" : ", facultatif").append(")");
        if (description != null && !description.isEmpty()) sb.append(" : ").append(description);
        return sb.toString();
    }

    public static final class Builder {
        private final String name;
        private final Type type;
        private boolean required = true;
        private String description = "";
        private String question;
        private final List<String> choices = new ArrayList<>();
        private long min = Long.MIN_VALUE;
        private long max = Long.MAX_VALUE;
        private int maxLength = 500;
        private Pattern pattern;

        private Builder(String name, Type type) {
            this.name = name;
            this.type = type;
        }

        public Builder optional() { this.required = false; return this; }
        public Builder description(String d) { this.description = d; return this; }
        public Builder question(String q) { this.question = q; return this; }
        public Builder maxLength(int n) { this.maxLength = n; return this; }
        public Builder pattern(String regex) { this.pattern = Pattern.compile(regex); return this; }
        public ParamSpec build() { return new ParamSpec(this); }
    }
}
