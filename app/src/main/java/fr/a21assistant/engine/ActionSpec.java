package fr.a21assistant.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Déclaration d'une action : ce qu'elle fait, ses paramètres, son niveau de risque. */
public final class ActionSpec {
    public final String id;
    public final String title;
    public final String description;
    public final RiskLevel risk;
    public final List<ParamSpec> params;
    /** Exemples de phrases, utilisés pour l'aide et pour guider le modèle. */
    public final List<String> examples;

    public ActionSpec(String id, String title, String description, RiskLevel risk,
                      List<ParamSpec> params, List<String> examples) {
        if (id == null || !id.matches("[A-Z][A-Z0-9_]{1,40}")) {
            throw new IllegalArgumentException("Identifiant d'action invalide : " + id);
        }
        this.id = id;
        this.title = title;
        this.description = description;
        this.risk = risk;
        this.params = Collections.unmodifiableList(new ArrayList<>(params));
        this.examples = Collections.unmodifiableList(new ArrayList<>(examples));
    }

    public static ActionSpec of(String id, String title, String description, RiskLevel risk,
                                ParamSpec[] params, String... examples) {
        return new ActionSpec(id, title, description, risk, Arrays.asList(params), Arrays.asList(examples));
    }

    public ParamSpec param(String name) {
        for (ParamSpec p : params) if (p.name.equals(name)) return p;
        return null;
    }
}
