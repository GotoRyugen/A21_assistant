package fr.a21assistant.engine;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Moteur d'assistance : COMPRENDRE → PRÉPARER → CONFIRMER → EXÉCUTER.
 *
 * <ul>
 *   <li>Comprendre : un {@link IntentInterpreter} (règles, Qwen, autre modèle) produit une demande.</li>
 *   <li>Préparer : le moteur vérifie que l'action existe, valide chaque paramètre et rédige un résumé.</li>
 *   <li>Confirmer : la {@link ConfirmationPolicy} décide ; l'action attend un « oui » explicite.</li>
 *   <li>Exécuter : le {@link ActionHandler} agit ; le résultat est journalisé.</li>
 * </ul>
 *
 * Toutes les méthodes publiques sont synchronisées ; elles peuvent appeler un modèle
 * distant et doivent donc être appelées hors du thread d'interface Android.
 */
public final class AssistantEngine {
    public static final long LOCAL_CONFIRMATION_TIMEOUT_MS = 60_000L;
    public static final long CLARIFICATION_TIMEOUT_MS = 90_000L;

    private final ActionRegistry registry;
    private final LongSupplier clock;
    private final EngineJournal journal;
    private volatile IntentInterpreter interpreter;
    private volatile ConfirmationPolicy policy;

    private PreparedAction pending;
    /** Demande incomplète en attente d'une précision (remplissage de paramètre). */
    private ActionRequest partial;
    private String partialParam;
    private Origin partialOrigin;
    private long partialExpiresAt;

    public AssistantEngine(ActionRegistry registry, IntentInterpreter interpreter,
                           ConfirmationPolicy policy, LongSupplier clock, EngineJournal journal) {
        this.registry = registry;
        this.interpreter = interpreter;
        this.policy = policy;
        this.clock = clock;
        this.journal = journal;
    }

    public AssistantEngine(ActionRegistry registry, IntentInterpreter interpreter) {
        this(registry, interpreter, ConfirmationPolicy.standard(), System::currentTimeMillis, new EngineJournal(200));
    }

    public ActionRegistry registry() { return registry; }
    public EngineJournal journal() { return journal; }
    public IntentInterpreter interpreter() { return interpreter; }

    /** Remplace l'interpréteur (ex. passer de Qwen à un modèle plus puissant) sans rien d'autre à changer. */
    public void setInterpreter(IntentInterpreter i) { this.interpreter = i; }
    public void setPolicy(ConfirmationPolicy p) { this.policy = p; }

    public synchronized PreparedAction pending() {
        expireIfNeeded();
        return pending;
    }

    /** Point d'entrée pour une phrase (voix ou texte). */
    public synchronized EngineResponse handle(String utterance, Origin origin) {
        String text = utterance == null ? "" : utterance.trim();
        long now = clock.getAsLong();
        log("REÇU", origin + " « " + text + " »");
        if (text.isEmpty()) return respond(EngineResponse.Status.NON_COMPRISE, "Je n'ai rien entendu.", null, null);

        expireIfNeeded();
        if (pending != null) {
            if (Text.isYes(text)) return confirm(pending.id);
            if (Text.isNo(text)) return cancel(pending.id);
            log("ANNULÉ", pending.spec.id + " remplacée par une nouvelle demande");
            pending = null;
        } else if (partial != null && Text.isNo(text)) {
            log("REFUSÉ", partial.actionId + " (précision abandonnée)");
            clearPartial();
            return respond(EngineResponse.Status.ANNULEE, "D'accord, je laisse tomber.", null, null);
        } else if (Text.isYes(text) || Text.isNo(text)) {
            if (partial == null) {
                return respond(EngineResponse.Status.NON_COMPRISE, "Il n'y a aucune action en attente de confirmation.", null, null);
            }
        }

        Understanding u;
        try {
            u = interpreter.interpret(text, registry);
        } catch (Exception e) {
            log("ERREUR_COMPRÉHENSION", interpreter.name() + " : " + e.getMessage());
            return respond(EngineResponse.Status.ECHEC,
                    "Je n'ai pas pu analyser la demande (" + e.getMessage() + ").", "Je n'ai pas pu analyser la demande.", null);
        }

        // Une précision était attendue : si la phrase n'est pas une nouvelle action, elle complète l'ancienne.
        if (partial != null && now <= partialExpiresAt && u.kind != Understanding.Kind.ACTION) {
            ActionRequest completed = partial.withParam(partialParam, text);
            Origin o = partialOrigin;
            clearPartial();
            log("PRÉCISION", completed.toString());
            return submit(completed, o, 0L);
        }
        clearPartial();

        switch (u.kind) {
            case ACTION:
                log("COMPRIS", u.request + " par " + u.request.interpreter
                        + (u.request.confidence < 1.0 ? String.format(java.util.Locale.ROOT, " (%.2f)", u.request.confidence) : ""));
                return submit(u.request, origin, 0L);
            case CLARIFICATION:
                log("QUESTION", u.text);
                return respond(EngineResponse.Status.PRECISION_DEMANDEE, u.text, null, null);
            case REPONSE:
                log("RÉPONSE", u.interpreter);
                return respond(EngineResponse.Status.REPONSE, u.text, null, null);
            case INCONNU:
            default:
                log("NON_COMPRIS", u.interpreter);
                return respond(EngineResponse.Status.NON_COMPRISE,
                        "Je n'ai pas compris cette demande. Dis « aide » pour connaître ce que je sais faire.",
                        "Je n'ai pas compris. Dis aide pour connaître mes commandes.", null);
        }
    }

    /**
     * Point d'entrée pour une demande déjà structurée (relais distant, bouton…).
     * @param deadline instant au-delà duquel l'action ne doit plus être exécutée (0 = défaut).
     */
    public synchronized EngineResponse submit(ActionRequest request, Origin origin, long deadline) {
        long now = clock.getAsLong();
        ActionSpec spec = registry.spec(request.actionId);
        ActionHandler handler = registry.handler(request.actionId);
        if (spec == null || handler == null) {
            log("REJETÉ", "action inconnue : " + request.actionId);
            return respond(EngineResponse.Status.REJETEE, "Action non prise en charge : " + request.actionId + ".",
                    "Je ne sais pas faire cette action.", null);
        }

        // PRÉPARER : seuls les paramètres déclarés sont conservés, chacun est validé.
        Map<String, String> clean = new LinkedHashMap<>();
        for (ParamSpec p : spec.params) {
            String v;
            try {
                v = p.validate(request.params.get(p.name));
            } catch (ValidationException e) {
                boolean missing = request.params.get(p.name) == null || request.params.get(p.name).trim().isEmpty();
                if (origin != Origin.RELAIS_DISTANT) {
                    partial = request;
                    partialParam = p.name;
                    partialOrigin = origin;
                    partialExpiresAt = now + CLARIFICATION_TIMEOUT_MS;
                }
                log(missing ? "PARAMÈTRE_MANQUANT" : "PARAMÈTRE_INVALIDE", spec.id + "." + p.name);
                return respond(origin == Origin.RELAIS_DISTANT ? EngineResponse.Status.REJETEE
                        : EngineResponse.Status.PRECISION_DEMANDEE, e.getMessage(), null, null);
            }
            if (v != null) clean.put(p.name, v);
        }
        for (String k : request.params.keySet()) {
            if (spec.param(k) == null) log("PARAMÈTRE_IGNORÉ", spec.id + "." + k);
        }

        String summary;
        try {
            summary = handler.describe(clean);
        } catch (Exception e) {
            summary = spec.title;
        }
        boolean confirm = policy.requiresConfirmation(spec, request, origin);
        long expires = now + LOCAL_CONFIRMATION_TIMEOUT_MS;
        if (deadline > 0) expires = Math.min(expires, deadline);
        if (expires <= now) {
            log("EXPIRÉ", spec.id + " avant préparation");
            return respond(EngineResponse.Status.REJETEE, "Demande expirée.", null, null);
        }
        PreparedAction prepared = new PreparedAction(UUID.randomUUID().toString(), spec, clean, summary,
                origin, request, confirm, now, expires);
        log("PRÉPARÉ", spec.id + clean + " → " + summary + (confirm ? " [confirmation requise]" : ""));

        if (confirm) {
            pending = prepared;
            log("CONFIRMATION_DEMANDÉE", prepared.id);
            return respond(EngineResponse.Status.CONFIRMATION_DEMANDEE,
                    "Je vais " + summary + ".\nTu confirmes ?",
                    "Je vais " + summary + ". Tu confirmes ?", prepared);
        }
        return execute(prepared);
    }

    /** L'utilisateur confirme l'action en attente (bouton ou « oui »). */
    public synchronized EngineResponse confirm(String preparedId) {
        if (expireIfNeeded() && pending == null && preparedId != null) {
            return respond(EngineResponse.Status.REJETEE, "Le délai de confirmation est dépassé : rien n'a été fait.",
                    "Délai dépassé, rien n'a été fait.", null);
        }
        if (pending == null || !pending.id.equals(preparedId)) {
            log("REJETÉ", "confirmation sans action correspondante");
            return respond(EngineResponse.Status.REJETEE, "Aucune action correspondante n'attend de confirmation.", null, null);
        }
        PreparedAction p = pending;
        pending = null;
        log("CONFIRMÉ", p.spec.id);
        return execute(p);
    }

    /** L'utilisateur refuse l'action en attente. */
    public synchronized EngineResponse cancel(String preparedId) {
        if (pending != null && pending.id.equals(preparedId)) {
            PreparedAction p = pending;
            pending = null;
            log("REFUSÉ", p.spec.id);
            return respond(EngineResponse.Status.ANNULEE, "D'accord, je ne fais rien.", null, p);
        }
        return respond(EngineResponse.Status.ANNULEE, "Rien à annuler.", null, null);
    }

    private EngineResponse execute(PreparedAction p) {
        long now = clock.getAsLong();
        if (now > p.expiresAt) {
            log("EXPIRÉ", p.spec.id);
            return respond(EngineResponse.Status.REJETEE, "Demande expirée : rien n'a été fait.", null, p);
        }
        ActionHandler handler = registry.handler(p.spec.id);
        try {
            ActionResult r = handler.execute(p.params);
            if (r == null) r = ActionResult.ok("C'est fait.");
            log(r.success ? "EXÉCUTÉ" : "ÉCHEC", p.spec.id + " : " + r.display);
            return respond(r.success ? EngineResponse.Status.EXECUTEE : EngineResponse.Status.ECHEC, r.display, r.spoken, p);
        } catch (Exception e) {
            log("ÉCHEC", p.spec.id + " : " + e.getMessage());
            return respond(EngineResponse.Status.ECHEC, "Impossible de " + p.summary + " : " + e.getMessage(),
                    "L'action a échoué.", p);
        }
    }

    private boolean expireIfNeeded() {
        long now = clock.getAsLong();
        if (pending != null && now > pending.expiresAt) {
            log("EXPIRÉ", pending.spec.id + " non confirmée à temps");
            pending = null;
            return true;
        }
        if (partial != null && now > partialExpiresAt) clearPartial();
        return false;
    }

    private void clearPartial() {
        partial = null;
        partialParam = null;
        partialOrigin = null;
        partialExpiresAt = 0L;
    }

    private EngineResponse respond(EngineResponse.Status s, String display, String spoken, PreparedAction a) {
        return new EngineResponse(s, display, spoken, a);
    }

    private void log(String stage, String detail) {
        journal.add(clock.getAsLong(), stage, detail);
    }
}
