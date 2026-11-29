# Moteur d'assistance A21

A21 n'est pas un chatbot avec des boutons : c'est un **moteur d'assistance Android
indépendant du modèle IA**. Le modèle (Qwen aujourd'hui, un modèle plus puissant demain)
n'est qu'une pièce interchangeable qui *traduit* une phrase en demande structurée.
Le catalogue d'actions, la validation, la confirmation et l'exécution ne dépendent pas de lui.

## Le pipeline : comprendre → préparer → confirmer → exécuter

```
 voix / texte / relais
          │
          ▼
 ┌─────────────────┐  règles françaises (instantané, hors ligne, certain)
 │ 1. COMPRENDRE   │  puis, sinon, modèle IA (Qwen, autre…) via LanguageModel
 └────────┬────────┘  → ActionRequest {action, paramètres, confiance, interpréteur}
          ▼
 ┌─────────────────┐  l'action existe-t-elle dans le catalogue ?
 │ 2. PRÉPARER     │  chaque paramètre est validé (type, bornes, liste fermée)
 └────────┬────────┘  paramètre manquant → question, puis complément à la phrase suivante
          ▼           → PreparedAction {résumé lisible : « ouvrir les réglages Wi-Fi »}
 ┌─────────────────┐  décidé par ConfirmationPolicy selon le RISQUE déclaré par l'action,
 │ 3. CONFIRMER    │  l'ORIGINE et la CONFIANCE — jamais par le modèle.
 └────────┬────────┘  « oui »/« non » à la voix ou boutons ; expiration 60 s.
          ▼
 ┌─────────────────┐  ActionHandler → DeviceControls (Intents Android visibles)
 │ 4. EXÉCUTER     │  ou MemoryStore (memoryaicm). Résultat affiché, prononcé, journalisé.
 └─────────────────┘
```

Chaque étape est inscrite dans le **journal local** (bouton « Journal du moteur ») :
`REÇU → COMPRIS → PRÉPARÉ → CONFIRMATION_DEMANDÉE → CONFIRMÉ → EXÉCUTÉ`.
L'écran affiche aussi « Compris : … (par règles / par modèle:qwen…, confiance 0.87) »
et « Préparé : … » : on **vérifie ce qu'A21 a compris avant qu'il agisse**.

## Qui décide de la confirmation

| Risque déclaré | Règle locale explicite | Modèle IA | Relais distant |
|---|---|---|---|
| LECTURE (aide, état, rappeler) | non | non | non |
| OUVERTURE (réglage, minuteur, recherche) | non | si confiance < 0,85 | **oui** |
| MODIFICATION (mémoriser, alarme) | non | **oui** | **oui** |
| SUPPRESSION (oublier) | **oui** | **oui** | **oui** |
| COMMUNICATION (préparer un appel) | **oui** | **oui** | **oui** |

Mode « confirmation stricte » (réglage du modèle) : tout sauf la lecture est confirmé.

Garde-fous vis-à-vis du modèle (testés dans `AssistantEngineTest`) :
- il ne peut pas inventer d'action (`EXECUTER_SHELL` → ignoré) ;
- les paramètres non déclarés sont retirés, les valeurs sont revalidées ;
- sa confiance est plafonnée à 0,99 : il n'atteint jamais le statut d'une règle explicite ;
- les champs qu'il ajouterait (`requires_confirmation`, `risk`…) sont ignorés ;
- s'il est injoignable, les règles continuent de fonctionner.

## Qwen dans le téléphone (aucun serveur)

Le modèle tourne **dans le téléphone** avec llama.cpp (version figée `b12200`, commit `c19043f`),
compilé en bibliothèque native (`app/src/main/cpp`). Aucun serveur, aucune donnée envoyée.

- **Modèles proposés** (Réglages › Intelligence), choix automatique selon la mémoire du téléphone (★) :

  | Modèle | Fichier (Q4_K_M) | Licence | Mémoire du téléphone |
  |---|---|---|---|
  | Qwen 3.5 · 0,8 B | 533 Mo | Apache 2.0 | toutes |
  | Qwen 3.5 · 2 B | 1,3 Go | Apache 2.0 | ≥ 6 Go |
  | Qwen 3.5 · 4 B (le plus performant) | 2,7 Go | Apache 2.0 | ≥ 8 Go |
  | Phi-4-mini · 3,8 B (Microsoft) | 2,5 Go | MIT | ≥ 8 Go |

  Téléchargement unique (fichiers GGUF publiés par Unsloth sur huggingface.co), avec reprise ; ou **import
  d'un fichier GGUF** déjà présent sur le téléphone, sans Internet. Qwen 3.8 n'existe qu'en très grandes
  tailles (27 B et plus) : impossible à faire tourner dans un téléphone.
- **Carte SD** : les modèles vont par défaut sur la carte SD amovible si elle est présente
  (`getExternalFilesDirs`, dossier privé de l'application, aucune permission), sinon dans la mémoire du
  téléphone. Place libre vérifiée avant téléchargement ; un modèle installé peut être déplacé. L'APK déclare
  `installLocation="auto"` : l'application peut aussi être déplacée sur la carte depuis les paramètres Android.
- **Format de conversation** : lu dans le fichier du modèle (`llama_chat_apply_template`) ; ChatML pour Qwen,
  format Phi-4 pour Phi-4-mini. N'importe quel modèle GGUF au format reconnu par llama.cpp fonctionne.
- **Réglages automatiques** : nombre de cœurs, taille du contexte (2048) et variante processeur
  (ggml choisit au lancement la meilleure variante supportée : pas de plantage sur un ancien processeur).
- **Sortie contrainte** : `JsonGrammar` génère depuis le catalogue une grammaire GBNF ; le modèle ne peut
  produire qu'un JSON valide (actions existantes, paramètres déclarés, valeurs de la liste fermée).
  Essentiel pour un petit modèle.
- **Rapidité** : les instructions et le catalogue sont calculés une fois au chargement ; ensuite seule la
  phrase de l'utilisateur est traitée. Pour les modèles classiques, la fin du cache est effacée ; pour les
  modèles hybrides comme Qwen 3.5, un instantané de l'état après les instructions est restauré
  (`llama_state_seq_get_data` / `set_data`). Testé dans les deux modes (`A21_TEST_FORCE_SNAPSHOT=1`).
- **Téléphone 32 bits** : le modèle n'est pas disponible, A21 reste utilisable avec les commandes locales.

Tests : `JsonGrammarTest` ; `LocalLlamaModelNativeTest` exécute la vraie bibliothèque compilée pour PC
avec un modèle GGUF minuscule (même à poids aléatoires, la sortie doit rester un JSON valide du catalogue) :

```bash
A21_NATIVE_DIR=… A21_TEST_GGUF=…/modele.gguf java -Djava.library.path=… …
```

Le relais ChatGPT (serveur externe) est **désactivé par défaut** : aucune connexion tant qu'il n'est pas
activé dans les Réglages.

## Changer de modèle

Dans l'application, le modèle embarqué se change dans Réglages › Intelligence (autre taille, ou
n'importe quel fichier GGUF au format de conversation ChatML : Qwen 2.5, Qwen 3…).

Côté code, l'interface `LanguageModel` reste le point de branchement unique. `OpenAiCompatibleModel` (client
d'un serveur au format OpenAI `chat/completions`) n'est plus utilisé par l'application ; il sert au banc
d'essai sur PC pour comparer des modèles :

| Serveur | Adresse | Modèle (exemple) |
|---|---|---|
| Ollama sur le PC | `http://192.168.1.20:11434/v1` | `qwen2.5:3b-instruct`, `qwen2.5:7b-instruct` |
| LM Studio | `http://192.168.1.20:1234/v1` | nom affiché par LM Studio |
| llama.cpp `llama-server` | `http://192.168.1.20:8080/v1` | indifférent |
| Service distant | `https://…/v1` | modèle plus puissant |

Les sorties `<think>…</think>` de Qwen3 sont ignorées.

## Mesurer la compréhension d'un modèle

Le corpus `app/src/test/resources/comprehension_fr.tsv` (phrase → action attendue)
sert à deux choses :
1. `RuleComprehensionTest` vérifie que les règles le comprennent entièrement ;
2. `ModelBenchmarkTest` mesure un **vrai** modèle (ignoré si rien n'est configuré) :

```bash
A21_MODEL_URL=http://localhost:11434/v1 A21_MODEL_NAME=qwen2.5:3b-instruct \
  gradle :app:testDebugUnitTest --tests '*ModelBenchmarkTest*'
```

Sortie : chaque phrase `OK`/`ÉCART`, puis `qwen2.5:3b-instruct : 33/37 compris (89 %), 850 ms par phrase`.
Relancer avec un autre `A21_MODEL_NAME` permet de comparer objectivement deux modèles.
Une clé éventuelle se passe par `A21_MODEL_KEY` (jamais dans le code).

## Ajouter une capacité

Dans `StandardActions.install(...)` :
1. déclarer l'`ActionSpec` (identifiant, description pour le modèle, **niveau de risque**, paramètres, exemples) ;
2. écrire l'`ActionHandler` (`describe` = phrase de confirmation, `execute`) ;
3. si besoin, ajouter une méthode à `DeviceControls` et son implémentation Android ;
4. éventuellement une règle française, et des lignes dans le corpus.

Le modèle découvre la nouvelle action automatiquement (le catalogue fait partie de son prompt).

## Fichiers

| Fichier | Rôle |
|---|---|
| `engine/AssistantEngine.java` | pipeline, action en attente, précisions, expiration, journal |
| `engine/ActionSpec`, `ParamSpec`, `RiskLevel` | déclaration et validation des actions |
| `engine/ConfirmationPolicy.java` | qui confirme quoi |
| `engine/IntentInterpreter`, `RuleInterpreter`, `ModelInterpreter`, `CompositeInterpreter` | compréhension |
| `engine/LanguageModel`, `LocalLlamaModel`, `JsonGrammar` | modèle embarqué (llama.cpp) et sa grammaire |
| `cpp/a21_llama.cpp`, `cpp/CMakeLists.txt` | pont JNI vers llama.cpp |
| `LocalModelManager` | installation, choix automatique, chargement du modèle |
| `engine/StandardActions.java` | catalogue français + règles |
| `engine/FrenchParsing`, `Text` | durées, heures, nombres, oui/non |
| `AndroidDeviceControls`, `PythonMemoryStore` | exécution Android et mémoire memoryaicm |
| `RelayCommandMapper` | le relais ChatGPT passe par le même moteur |

Le paquet `fr.a21assistant.engine` n'importe rien d'Android : il est testé sur une JVM normale.
