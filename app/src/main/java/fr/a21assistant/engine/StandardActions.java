package fr.a21assistant.engine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Catalogue standard d'A21 : déclarations, exécutions et règles françaises.
 * Ajouter une capacité = ajouter une entrée ici ; le modèle la découvre
 * automatiquement via le catalogue, sans changement du moteur.
 */
public final class StandardActions {
    public static final String AIDE = "AIDE";
    public static final String ETAT = "ETAT";
    public static final String OUVRIR_REGLAGE = "OUVRIR_REGLAGE";
    public static final String MINUTEUR = "MINUTEUR";
    public static final String ALARME = "ALARME";
    public static final String COMPOSER_NUMERO = "COMPOSER_NUMERO";
    public static final String RECHERCHE_WEB = "RECHERCHE_WEB";
    public static final String MEMORISER = "MEMORISER";
    public static final String RAPPELER = "RAPPELER";
    public static final String OUBLIER = "OUBLIER";

    /** Réglages Android ouvrables, avec leur libellé. */
    public static final Map<String, String> SETTINGS = new LinkedHashMap<>();
    static {
        SETTINGS.put("wifi", "les réglages Wi-Fi");
        SETTINGS.put("bluetooth", "les réglages Bluetooth");
        SETTINGS.put("batterie", "les réglages de batterie");
        SETTINGS.put("applications", "les réglages des applications");
        SETTINGS.put("son", "les réglages du son");
        SETTINGS.put("affichage", "les réglages d'affichage");
        SETTINGS.put("localisation", "les réglages de localisation");
        SETTINGS.put("mode_avion", "les réglages du mode avion");
        SETTINGS.put("parametres", "les paramètres Android");
    }

    private StandardActions() { }

    /** Enregistre les actions dans le catalogue et renvoie l'interpréteur à règles correspondant. */
    public static RuleInterpreter install(ActionRegistry reg, DeviceControls device,
                                          Supplier<MemoryStore> memory, Supplier<String> statusText) {
        reg.register(ActionSpec.of(AIDE, "Aide", "Expliquer ce qu'A21 sait faire.", RiskLevel.LECTURE,
                new ParamSpec[0], "aide", "qu'est-ce que tu sais faire"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "présenter mes capacités"; }
            @Override public ActionResult execute(Map<String, String> p) {
                StringBuilder sb = new StringBuilder("Voici ce que je sais faire :");
                for (ActionSpec s : reg.all()) {
                    if (s.id.equals(AIDE)) continue;
                    sb.append("\n• ").append(s.title);
                    if (!s.examples.isEmpty()) sb.append(" — « ").append(s.examples.get(0)).append(" »");
                }
                sb.append("\nLes actions sensibles me demandent toujours ton accord.");
                return ActionResult.ok(sb.toString(),
                        "Je peux ouvrir des réglages, lancer un minuteur ou une alarme, préparer un appel, "
                        + "chercher sur le web, et gérer ma mémoire. Le détail est affiché à l'écran.");
            }
        });

        reg.register(ActionSpec.of(ETAT, "État d'A21", "Indiquer si A21 est prêt et avec quel moteur de compréhension.",
                RiskLevel.LECTURE, new ParamSpec[0], "est-ce que tu es prêt"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "donner mon état"; }
            @Override public ActionResult execute(Map<String, String> p) { return ActionResult.ok(statusText.get()); }
        });

        reg.register(ActionSpec.of(OUVRIR_REGLAGE, "Ouvrir un réglage Android",
                "Ouvrir une page des réglages du téléphone (l'utilisateur garde la main).", RiskLevel.OUVERTURE,
                new ParamSpec[]{ParamSpec.choix("reglage", SETTINGS.keySet().toArray(new String[0]))
                        .question("Quel réglage veux-tu ouvrir ? Wi-Fi, Bluetooth, batterie, son, affichage… ")
                        .build()},
                "ouvre le Wi-Fi", "montre-moi la batterie"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "ouvrir " + SETTINGS.get(p.get("reglage")); }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                device.openSetting(p.get("reglage"));
                return ActionResult.ok("J'ouvre " + SETTINGS.get(p.get("reglage")) + ".");
            }
        });

        reg.register(ActionSpec.of(MINUTEUR, "Minuteur", "Lancer un minuteur dans l'application Horloge.",
                RiskLevel.OUVERTURE,
                new ParamSpec[]{
                        ParamSpec.duree("duree", 1, 24 * 3600).question("Pour combien de temps ?").build(),
                        ParamSpec.texte("libelle").optional().maxLength(60).description("nom du minuteur").build()},
                "mets un minuteur de 10 minutes"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) {
                String d = FrenchParsing.formatDuration(Long.parseLong(p.get("duree")));
                return "lancer un minuteur de " + d + (p.containsKey("libelle") ? " (« " + p.get("libelle") + " »)" : "");
            }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                device.startTimer(Integer.parseInt(p.get("duree")), p.get("libelle"));
                return ActionResult.ok("Minuteur de " + FrenchParsing.formatDuration(Long.parseLong(p.get("duree"))) + " lancé.");
            }
        });

        reg.register(ActionSpec.of(ALARME, "Alarme", "Créer une alarme dans l'application Horloge.",
                RiskLevel.MODIFICATION,
                new ParamSpec[]{
                        ParamSpec.entier("heure", 0, 23).question("À quelle heure ?").build(),
                        ParamSpec.entier("minute", 0, 59).optional().build(),
                        ParamSpec.texte("libelle").optional().maxLength(60).build()},
                "réveille-moi à 7h30"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) {
                return "créer une alarme à " + FrenchParsing.formatClock(Integer.parseInt(p.get("heure")), minute(p))
                        + (p.containsKey("libelle") ? " (« " + p.get("libelle") + " »)" : "");
            }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                int h = Integer.parseInt(p.get("heure"));
                device.setAlarm(h, minute(p), p.get("libelle"));
                return ActionResult.ok("Alarme préparée pour " + FrenchParsing.formatClock(h, minute(p)) + ".");
            }
        });

        reg.register(ActionSpec.of(COMPOSER_NUMERO, "Préparer un appel",
                "Afficher un numéro dans le téléphone ; l'utilisateur appuie lui-même sur Appeler. Pas de contacts.",
                RiskLevel.COMMUNICATION,
                new ParamSpec[]{ParamSpec.texte("numero").pattern("\\+?[0-9]{3,15}")
                        .question("Quel numéro ? Dis les chiffres.").description("chiffres uniquement").build()},
                "compose le 0612345678"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "préparer un appel vers le " + p.get("numero"); }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                device.openDialer(p.get("numero"));
                return ActionResult.ok("Numéro affiché. Appuie sur Appeler si tu veux lancer l'appel.");
            }
        });

        reg.register(ActionSpec.of(RECHERCHE_WEB, "Recherche web", "Lancer une recherche sur le web dans le navigateur.",
                RiskLevel.OUVERTURE,
                new ParamSpec[]{ParamSpec.texte("requete").maxLength(200).question("Que veux-tu chercher ?").build()},
                "cherche sur internet la météo à Lyon"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "chercher « " + p.get("requete") + " » sur le web"; }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                device.webSearch(p.get("requete"));
                return ActionResult.ok("Recherche lancée : « " + p.get("requete") + " ».", "Recherche lancée.");
            }
        });

        reg.register(ActionSpec.of(MEMORISER, "Mémoriser", "Enregistrer une information dans la mémoire locale.",
                RiskLevel.MODIFICATION,
                new ParamSpec[]{ParamSpec.texte("texte").maxLength(500).question("Que dois-je retenir ?").build()},
                "souviens-toi que mon code de vélo est au garage"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "mémoriser : « " + p.get("texte") + " »"; }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                String summary = memory.get().remember(p.get("texte"));
                return ActionResult.ok("Souvenir : " + summary, "J'ai enregistré cette information.");
            }
        });

        reg.register(ActionSpec.of(RAPPELER, "Retrouver un souvenir", "Chercher dans la mémoire locale.",
                RiskLevel.LECTURE,
                new ParamSpec[]{ParamSpec.texte("sujet").optional().maxLength(200).build()},
                "que sais-tu sur mon vélo"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "chercher dans ma mémoire"; }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                String q = p.containsKey("sujet") ? p.get("sujet") : "souvenirs récents";
                List<String> found = memory.get().recall(q);
                if (found.isEmpty()) return ActionResult.ok("Je n'ai pas trouvé de souvenir correspondant.");
                StringBuilder sb = new StringBuilder();
                for (String f : found) sb.append(sb.length() == 0 ? "" : "\n").append("• ").append(f);
                return ActionResult.ok("Souvenirs :\n" + sb, sb.toString().replace("• ", ""));
            }
        });

        reg.register(ActionSpec.of(OUBLIER, "Oublier", "Effacer un souvenir de la mémoire locale.",
                RiskLevel.SUPPRESSION,
                new ParamSpec[]{ParamSpec.texte("sujet").maxLength(200).question("Quel souvenir dois-je oublier ?").build()},
                "oublie mon code de vélo"), new ActionHandler() {
            @Override public String describe(Map<String, String> p) { return "oublier ce qui concerne « " + p.get("sujet") + " »"; }
            @Override public ActionResult execute(Map<String, String> p) throws Exception {
                return ActionResult.ok("Oubli : " + memory.get().forget(p.get("sujet")), "C'est oublié.");
            }
        });

        return rules();
    }

    private static int minute(Map<String, String> p) {
        return p.containsKey("minute") ? Integer.parseInt(p.get("minute")) : 0;
    }

    // ---------------------------------------------------------------- règles françaises

    private static final Pattern HELP = Pattern.compile(
            "^(aide|a l'aide|help|que (peux|sais)-tu faire|qu'est-ce que tu (peux|sais) faire|tu sais faire quoi|"
            + "quelles sont tes commandes)\\s*[?.!]*$");
    private static final Pattern STATUS = Pattern.compile(
            "^(etat|statut|status|(est-ce que )?tu es pret|es-tu pret|tu fonctionnes)\\s*[?.!]*$");
    private static final Pattern OPEN = Pattern.compile("\\b(ouvre|ouvrir|ouvres|affiche|montre|va dans|vas dans|lance les|acces aux?)\\b");
    private static final Pattern REMEMBER = Pattern.compile(
            "^(souviens[- ]toi que|souviens[- ]toi de|souviens[- ]toi|memorise que|memorise|retiens que|retiens|note que|"
            + "n'oublie pas que)\\s+(.+)$");
    private static final Pattern RECALL = Pattern.compile(
            "^(rappelle[- ]moi|rappelle|que sais-tu (sur|de)|qu'est-ce que tu sais (sur|de)|tu te souviens de|"
            + "que sais-tu)\\s*(.*?)\\s*[?.!]*$");
    private static final Pattern FORGET = Pattern.compile(
            "^(oublie[- ]moi|oublie|efface le souvenir|efface|supprime le souvenir)\\s+(.+?)\\s*[.!]*$");
    private static final Pattern TIMER = Pattern.compile("\\b(minuteur|timer|compte a rebours)\\b");
    private static final Pattern TIMER_LABEL = Pattern.compile("\\bpour (les |le |la |l')?([^0-9].{1,58})$");
    private static final Pattern ALARM = Pattern.compile("\\b(alarme|reveil|reveille[- ]moi)\\b");
    private static final Pattern DIAL = Pattern.compile(
            "^(appelle|compose|composer|telephone au|telephone a|appeler)\\s+(le\\s+|au\\s+)?(\\+?[0-9][0-9 .-]{2,20})\\s*[.!]*$");
    private static final Pattern SEARCH = Pattern.compile(
            "^(cherche|recherche|google)(\\s+sur\\s+(internet|le web|google))?\\s+(.+?)\\s*[.!?]*$");

    public static RuleInterpreter rules() {
        RuleInterpreter r = new RuleInterpreter();
        r.add((o, n) -> HELP.matcher(n.trim()).matches() ? ActionRequest.rule(AIDE) : null);
        r.add((o, n) -> STATUS.matcher(n.trim()).matches() ? ActionRequest.rule(ETAT) : null);
        r.add((o, n) -> {
            Matcher m = REMEMBER.matcher(n);
            return m.matches() ? ActionRequest.rule(MEMORISER, "texte", o.substring(m.start(2)).trim()) : null;
        });
        r.add((o, n) -> {
            Matcher m = FORGET.matcher(n);
            return m.matches() ? ActionRequest.rule(OUBLIER, "sujet", o.substring(m.start(2), m.end(2)).trim()) : null;
        });
        r.add((o, n) -> {
            if (!TIMER.matcher(n).find()) return null;
            Long d = FrenchParsing.parseDuration(n);
            String label = null;
            Matcher lm = TIMER_LABEL.matcher(n);
            if (lm.find()) label = o.substring(lm.start(2)).trim();
            return ActionRequest.rule(MINUTEUR, "duree", d == null ? null : Long.toString(d), "libelle", label);
        });
        r.add((o, n) -> {
            if (!ALARM.matcher(n).find() || n.contains("minuteur")) return null;
            int[] t = FrenchParsing.parseClockTime(n);
            if (t == null) return ActionRequest.rule(ALARME);
            return ActionRequest.rule(ALARME, "heure", Integer.toString(t[0]), "minute", Integer.toString(t[1]));
        });
        r.add((o, n) -> {
            Matcher m = DIAL.matcher(n.trim());
            return m.matches() ? ActionRequest.rule(COMPOSER_NUMERO, "numero", m.group(3).replaceAll("[ .-]", "")) : null;
        });
        r.add((o, n) -> {
            if (!OPEN.matcher(n).find()) return null;
            String key = settingKey(n);
            return key == null ? null : ActionRequest.rule(OUVRIR_REGLAGE, "reglage", key);
        });
        r.add((o, n) -> {
            Matcher m = RECALL.matcher(n);
            if (!m.matches()) return null;
            String subject = o.substring(m.start(4), m.end(4)).trim();
            return ActionRequest.rule(RAPPELER, "sujet", subject.isEmpty() ? null : subject);
        });
        r.add((o, n) -> {
            Matcher m = SEARCH.matcher(n.trim());
            if (!m.matches() || n.contains("souvenir") || n.contains("memoire")) return null;
            String t = o.trim();
            return ActionRequest.rule(RECHERCHE_WEB, "requete", t.substring(m.start(4), m.end(4)).trim());
        });
        return r;
    }

    static String settingKey(String n) {
        if (n.matches(".*\\bwi[- ]?fi\\b.*")) return "wifi";
        if (n.contains("bluetooth")) return "bluetooth";
        if (n.contains("batterie")) return "batterie";
        if (n.contains("mode avion")) return "mode_avion";
        if (n.matches(".*\\b(applications|applis|apps)\\b.*")) return "applications";
        if (n.matches(".*\\b(son|volume|sonnerie)\\b.*")) return "son";
        if (n.matches(".*\\b(affichage|luminosite|ecran)\\b.*")) return "affichage";
        if (n.matches(".*\\b(localisation|gps|position)\\b.*")) return "localisation";
        if (n.matches(".*\\b(parametres|reglages|configuration)\\b.*")) return "parametres";
        return null;
    }
}
