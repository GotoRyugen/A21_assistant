package fr.a21assistant.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Action validée et décrite, prête à être confirmée puis exécutée. Immuable. */
public final class PreparedAction {
    public final String id;
    public final ActionSpec spec;
    public final Map<String, String> params;
    public final String summary;
    public final Origin origin;
    public final ActionRequest request;
    public final boolean confirmationRequired;
    public final long preparedAt;
    public final long expiresAt;

    PreparedAction(String id, ActionSpec spec, Map<String, String> params, String summary, Origin origin,
                   ActionRequest request, boolean confirmationRequired, long preparedAt, long expiresAt) {
        this.id = id;
        this.spec = spec;
        this.params = Collections.unmodifiableMap(new LinkedHashMap<>(params));
        this.summary = summary;
        this.origin = origin;
        this.request = request;
        this.confirmationRequired = confirmationRequired;
        this.preparedAt = preparedAt;
        this.expiresAt = expiresAt;
    }

    /** Ce que le moteur a compris, pour vérification par l'utilisateur. */
    public String understoodBy() {
        String conf = request.confidence >= 1.0 ? "" : String.format(java.util.Locale.ROOT, ", confiance %.2f", request.confidence);
        return spec.title + " (compris par " + request.interpreter + conf + ")";
    }
}
