A21 ASSISTANT — prototype local 0.11.0
=======================================

OBJECTIF
A21 est un assistant Android local, conçu pour fonctionner sans abonnement API
supplémentaire. La mémoire est fournie par le projet memoryaicm intégré à
l'application et stockée dans l'espace privé de l'application sur le téléphone.

NOUVEAU EN 0.11.0 : OPTIONS DES LUNETTES, ÉCOUTE DE LA MONTRE
- Réglages › Appareils › « Mes lunettes » : A21 se relie aux lunettes HeyCyan
  sans leur appli et donne leurs options : batterie, versions, médias en
  attente, volume, mise à l'heure, photo, vidéo, enregistrement audio.
  Les photos, vidéos et sons restent dans les lunettes pour l'instant.
- Réglages › Appareils › « Ma montre » : A21 se relie à la montre (famille
  GloryFit Pro, par exemple OUKITEL BT12) et note tout ce qu'elle annonce.
  Il ne lui envoie encore aucune commande : leur liste n'est pas connue.
- A21 reconnaît les familles Moyoung (Da Fit), GloryFit Pro et HeyCyan.

NOUVEAU EN 0.10.1 : RECHERCHE DES APPAREILS PLUS CLAIRE
- La liste distingue les appareils réellement entendus pendant la recherche
  de ceux qui sont seulement associés au téléphone (et qui ne répondront pas).
- Les appareils sans nom sont affichés ; une adresse voisine de celle d'un
  appareil associé est signalée (même objet, autre liaison).
- Un second essai de connexion est fait tout seul ; en cas d'échec, le message
  dit quoi faire.
- Après la lecture, l'écran rappelle qu'A21 n'a fait que lire, et comment
  lui faire retenir la montre ou les lunettes.
- Le journal A21Appareils note ce que chaque appareil annonce.

NOUVEAU EN 0.10.0 : APPAREILS (MONTRE, LUNETTES)
- Réglages › Appareils : A21 cherche la montre et les lunettes en Bluetooth,
  s'y connecte lui-même (sans Da Fit ni HeyCyan) et lit leur état : fabricant,
  logiciel interne, batterie, services.
- Lecture seule : cette version n'envoie rien aux appareils.
- Tu désignes toi-même « ma montre » et « mes lunettes » ; A21 les retient.
- Détail et suite prévue : docs/APPAREILS.md.
- Signature fixe : à partir de cette version, toutes les constructions sont
  signées avec la même clé de débogage (app/a21-debug.keystore). Une nouvelle
  version s'installe donc par-dessus l'ancienne, sans effacer le modèle ni la
  mémoire. Le passage depuis une version plus ancienne demande une dernière
  désinstallation : sauvegarder d'abord le modèle et la mémoire.

NOUVEAU EN 0.9.0 : CARTE SD
- Les modèles sont enregistrés automatiquement sur la carte SD amovible quand
  elle est présente (réglable dans Réglages › Intelligence), avec contrôle de
  la place libre et déplacement d'un modèle déjà installé.
- L'application elle-même peut être déplacée sur la carte SD :
  Paramètres Android › Applications › A21 Assistant › Stockage › Modifier.
- Si la carte SD est retirée, A21 continue avec les commandes locales et
  retrouve le modèle quand elle est remise.

NOUVEAU EN 0.8.0 : MODÈLES PLUS PERFORMANTS
- Qwen 3.5 (0,8 B, 2 B, 4 B ; licence Apache 2.0) et Phi-4-mini 3,8 B
  (Microsoft, licence MIT). Le plus performant que la mémoire du téléphone
  supporte est conseillé automatiquement.
- Chaque modèle est utilisé avec son propre format de conversation.
- Réponses rapides aussi avec l'architecture hybride de Qwen 3.5.

NOUVEAU EN 0.7.0 : QWEN DANS LE TÉLÉPHONE, SANS SERVEUR
- Le modèle Qwen tourne dans le téléphone (llama.cpp intégré). Aucun serveur,
  aucune donnée envoyée. Installation en un geste (taille choisie selon la
  mémoire du téléphone), ou import d'un fichier GGUF sans Internet.
- La réponse du modèle est contrainte par une grammaire : il ne peut produire
  qu'une demande valide du catalogue.
- Le relais ChatGPT est désactivé par défaut.
- La recherche d'un serveur sur le Wi-Fi (version 0.6.0) est retirée.

NOUVEAU EN 0.6.0 : NOUVELLE INTERFACE ET RÉGLAGES AUTOMATIQUES
- Écran en conversation : bulles, gros bouton micro, suggestions en un geste,
  confirmations sous forme de cartes (Confirmer / Annuler, ou « oui »/« non »).
- Écran Réglages : intelligence, sécurité, relais, mémoire, journal.

NOUVEAU EN 0.5.0 : MOTEUR D'ASSISTANCE INDÉPENDANT DU MODÈLE
- Toute demande suit le même chemin : comprendre → préparer → confirmer → exécuter.
- Compréhension par règles françaises, puis, si configuré, par un modèle IA
  (Qwen via Ollama/LM Studio sur le PC, ou tout autre modèle compatible OpenAI).
  Changer de modèle ne change ni les actions ni les règles de confirmation.
- A21 affiche ce qu'il a compris et ce qu'il va faire ; les actions sensibles
  attendent « oui » (voix ou bouton), et expirent après 60 secondes.
- Nouvelles actions : minuteur, alarme, préparer un appel (sans le lancer),
  recherche web, réglages son/affichage/localisation/mode avion.
- Saisie au clavier, journal local du moteur, mode « confirmation stricte ».
- Une phrase non reconnue n'est plus mémorisée automatiquement : utiliser
  « souviens-toi que… ».
- « Oublie … » demande désormais une confirmation.
- Détails : docs/MOTEUR_ASSISTANCE.md

CE QUI EST DISPONIBLE DANS CETTE VERSION
- Interface Android native.
- Reconnaissance vocale à la demande (l'utilisateur appuie sur le bouton).
- Réponse vocale en français.
- Mémoire locale memoryaicm : mémoriser, rappeler et oublier.
- Commande « aide » pour afficher les commandes disponibles.
- Ouverture de certains réglages Android par la voix :
  Wi-Fi, Bluetooth, batterie, applications et paramètres généraux.
- Les actions d'ouverture sont lancées par Android et restent visibles.

COMMANDES VOCALES
- « Aide »
- « Souviens-toi que ... »
- « Mémorise que ... »
- « Rappelle-moi ... »
- « Que sais-tu sur ... »
- « Oublie ... »
- « Ouvre le Wi-Fi »
- « Ouvre le Bluetooth »
- « Ouvre la batterie »
- « Ouvre les applications »
- « Ouvre les paramètres »
- « Mets un minuteur de 10 minutes pour les pâtes »
- « Réveille-moi à 7h30 »
- « Compose le 06 12 34 56 78 » (le numéro est affiché, l'appel n'est pas lancé)
- « Cherche sur internet la météo à Lyon »
- « Oui » / « Non » pour répondre à une demande de confirmation

CONFIDENTIALITÉ ET LIMITES
- La mémoire fonctionne localement, dans le stockage privé de l'application.
- Cette version n'envoie pas les souvenirs vers un serveur.
- Aucun micro n'est écouté en permanence : la reconnaissance démarre après
  une action explicite sur le bouton.
- Le service d'accessibilité est uniquement un point d'extension : il ne lit
  pas l'écran et n'effectue aucune action pour le moment.
- Aucune connexion directe à la conversation ChatGPT actuelle n'est présente.
  Une application Android ne peut pas recevoir automatiquement les messages
  de cette conversation sans intégration autorisée dédiée.
- Pas d'API OpenAI ni de clé API dans cette version.
- Sans modèle IA configuré, seules les commandes explicites sont comprises.
  Avec un modèle, les demandes libres sont traduites vers le même catalogue
  fermé d'actions : le modèle ne peut ni inventer une action ni éviter une
  confirmation.

PLAN DU FUTUR CONNECTEUR CHATGPT
- Le plan technique et les exigences de sécurité sont décrits dans
  docs/CONNECTEUR_CHATGPT_A21.md.
- Cette documentation ne signifie pas que le connecteur est déjà opérationnel.
- La liaison nécessitera un service MCP HTTPS et un agent Android qui récupère
  les commandes par connexion sortante ; la compatibilité dépendra aussi des
  fonctions de connecteurs disponibles sur le compte ChatGPT utilisé.

PROCHAINES ÉTAPES POSSIBLES
1. Tester l'installation sur le Samsung et vérifier les commandes vocales.
2. Ajouter des actions Android simples, une par une, avec confirmation visible
   avant toute action qui modifie des données ou envoie un message.
3. Étudier une passerelle gratuite et autorisée entre ChatGPT et A21, sans
   promettre un accès direct à cette conversation tant qu'une intégration
   compatible n'est pas réellement disponible.

COMPILATION
Le workflow GitHub Actions du dépôt peut produire un APK de test.
Après un commit, ouvrir l'onglet Actions, attendre la fin de « Build A21
Assistant APK », puis télécharger l'artefact « A21-Assistant-debug-apk ».
Ne publiez jamais de clé API, mot de passe ou donnée personnelle dans GitHub.
