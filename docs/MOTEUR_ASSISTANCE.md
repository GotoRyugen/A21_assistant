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

## Réglage automatique du modèle

Par défaut (Réglages › Intelligence › Réglage automatique), au lancement A21 :
1. vérifie que le téléphone est sur un Wi-Fi (jamais de recherche sur les données mobiles) ;
2. interroge les adresses de son réseau local /24 sur les ports 11434 (Ollama), 1234 (LM Studio), 8080 (llama.cpp),
   en commençant par le dernier PC connu ;
3. lit la liste des modèles (`/v1/models`, sinon `/api/tags`) ;
4. classe les modèles (`ModelDiscovery.score`) : Qwen d'abord, version instruct, taille 3 à 9 B ;
   les modèles d'embedding, de vision ou trop petits sont écartés ;
5. **teste** les meilleurs : la phrase « montre-moi les réglages bluetooth » doit donner `OUVRIR_REGLAGE{reglage=bluetooth}`,
   avec sortie JSON forcée puis sans ;
6. active le premier qui réussit. S'il ne répond plus plus tard (adresse du PC changée), la recherche est relancée.

Tests : `ModelDiscoveryTest`.

## Changer de modèle

Dans l'application : **Configurer le modèle IA**.
Tout serveur au format OpenAI `chat/completions` convient :

| Serveur | Adresse | Modèle (exemple) |
|---|---|---|
| Ollama sur le PC | `http://192.168.1.20:11434/v1` | `qwen2.5:3b-instruct`, `qwen2.5:7b-instruct` |
| LM Studio | `http://192.168.1.20:1234/v1` | nom affiché par LM Studio |
| llama.cpp `llama-server` | `http://192.168.1.20:8080/v1` | indifférent |
| Service distant | `https://…/v1` | modèle plus puissant |

HTTP n'est accepté que vers une adresse locale/privée ; ailleurs, HTTPS obligatoire.
Pour Ollama, le PC doit écouter sur le réseau (`OLLAMA_HOST=0.0.0.0`) et le pare-feu
laisser passer le port 11434. Les sorties `<think>…</think>` de Qwen3 sont ignorées.

Côté code, changer de modèle = fournir une autre implémentation de `LanguageModel`
(par exemple un modèle exécuté sur le téléphone) : rien d'autre ne change.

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
| `engine/LanguageModel`, `OpenAiCompatibleModel` | point de branchement du modèle |
| `engine/StandardActions.java` | catalogue français + règles |
| `engine/FrenchParsing`, `Text` | durées, heures, nombres, oui/non |
| `AndroidDeviceControls`, `PythonMemoryStore` | exécution Android et mémoire memoryaicm |
| `RelayCommandMapper` | le relais ChatGPT passe par le même moteur |

Le paquet `fr.a21assistant.engine` n'importe rien d'Android : il est testé sur une JVM normale.
