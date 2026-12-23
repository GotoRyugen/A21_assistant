# Appareils : une seule appli pour l'assistant, la montre et les lunettes

But : qu'A21 Assistant soit l'unique application reliée à la montre et aux lunettes,
puis qu'elle soit reliée à Seraya (Echos, sur le PC).

## Ce que fait la version 0.10 (0.10.0, puis 0.10.1)

Réglages › Appareils › « Chercher mes appareils ».

1. A21 cherche pendant 12 secondes les appareils Bluetooth basse consommation proches,
   et ajoute ceux déjà associés au téléphone.
2. Il devine le genre de chacun (montre, lunettes, autre) d'après son nom et ses services.
   Ce n'est qu'une supposition : c'est toi qui désignes ta montre et tes lunettes.
3. Quand tu touches un appareil, A21 s'y connecte, lit ses services, son fabricant,
   son logiciel interne et sa batterie, affiche la fiche, puis coupe la liaison.

Cette version est en **lecture seule** : elle n'écrit rien vers les appareils.

Un appareil ne parle qu'à une appli à la fois. S'il n'apparaît pas ou ne répond pas,
ferme son appli d'origine (Da Fit pour la montre, HeyCyan pour les lunettes).

Tout ce qui est lu est inscrit dans le journal Android sous l'étiquette `A21Appareils`
(`adb logcat -s A21Appareils`) : c'est ce relevé qui prépare l'étape suivante.

## Ce qu'on sait des appareils d'origine du projet

| Appareil | Nom Bluetooth | Protocole |
|---|---|---|
| Montre ZL54CJ | `ZL54CJ` | Moyoung (celui des montres pilotées par Da Fit) |
| Lunettes M02S | `M02S_xxxx` | HeyCyan (SDK Android du fabricant : `glasses_sdk_20250723_v01.aar`) |

Le protocole Moyoung est décrit par le projet Gadgetbridge :
https://gadgetbridge.org/internals/specifics/moyoung-protocol/

- service Bluetooth `0xFEEA` ;
- la version se lit dans le nom du fabricant : `MOYOUNG` (version 1) ou `MOYOUNG-V2` ;
- trame de la version 2 : `fe ea`, taille (octet haut + 32, octet bas), commande, données.

`devices/MoyoungFrame.java` code et décode cette trame ; son test rejoue l'exemple publié.
Le code d'A21 est écrit d'après cette description, sans reprendre le code de Gadgetbridge
(qui est sous licence AGPL).

## Premier essai sur le téléphone (22/12/2026)

- **Lunettes M02S** : A21 s'y connecte et lit leur logiciel interne (`A02S_1.00.37_261016`).
  Services vus : `0xAE30`, `0x3802`, `0xAE3A`, `0x180A`, `0xFEE1`,
  `6e40fff0-b5a3-f393-e0a9-e50e24dcca9e`, `de5bf728-d711-4e47-af26-65e3012a5dc7`.
  Pas de service de batterie standard : la batterie passera par le SDK HeyCyan.
- **Montre ZL54CJ** : jamais entendue pendant les recherches. L'entrée touchée venait de la
  liste des appareils associés au téléphone (liaison audio des appels) ; la connexion a
  échoué avec le code 133. La version 0.10.1 sépare donc « entendu » et « associé »,
  et affiche les appareils sans nom.

## Version 0.11.0 : les options des lunettes, l'écoute de la montre

### Lunettes HeyCyan (M02S)

Réglages › Appareils › « Mes lunettes ». A21 passe par le SDK Android du fabricant
(`glasses_sdk_20250723_v01.aar`), comme l'exemple officiel :

| Option | Commande du SDK |
|---|---|
| batterie et charge | `syncBattery`, plus les rapports spontanés des lunettes |
| versions | `syncDeviceInfo` |
| médias en attente | `glassesControl` `02 04` |
| mise à l'heure | `syncTime` |
| photo | `glassesControl` `02 01 01` |
| vidéo | `02 01 02` pour démarrer, `02 01 03` pour arrêter |
| enregistrement audio | `02 01 08` pour démarrer, `02 01 0c` pour arrêter |

Les photos, vidéos et sons restent dans les lunettes : le transfert (par Wi-Fi direct) n'est pas encore fait.

#### Version 0.11.1 : l'arrêt de l'appli à la lecture du volume

Premier essai sur le téléphone, le 22/12 : la liaison s'ouvre, la batterie et les versions se lisent,
puis l'appli s'arrête. Les M02S (logiciel `A02S_1.00.37`) répondent à `getVolumeControl` par une
trame de 7 octets ; le SDK la lit jusqu'à l'octet 19 sans vérifier sa longueur
(`VolumeControlResponse.acceptData`), sur le fil de l'écran, hors de portée du code d'A21.

- A21 ne demande plus le volume.
- `VendorGuard` retient les erreurs nées dans le code du SDK (`VendorFault.fromVendor`) : la
  réponse illisible est notée dans le journal de l'écran Lunettes, l'appli reste ouverte. Après
  huit réponses illisibles, A21 coupe la liaison. Une erreur du code d'A21 n'est jamais retenue.
- Essai de la garde sur un téléphone branché : `adb shell run-as fr.a21assistant touch files/essai_garde`,
  puis « Relier les lunettes ». A21 donne au SDK la trame courte du 22/12 ; le journal doit dire
  « essai de la garde réussi ». Le fichier est effacé dès qu'il est lu, rien n'est envoyé aux lunettes.
- Chaque trame reçue des lunettes est notée telle quelle dans le journal Android
  (`trame f729 : bc …`), pour comprendre les réponses que le SDK ne reconnaît pas — par
  exemple celle de `02 04`, revenue avec le type 0 au lieu de 4.

Relevé du 23/12 : à `02 04`, les M02S répondent `bc 41 01 00 ff 41 03`, un seul octet de données (03)
au lieu du compte. Le SDK ne sait pas lire cette réponse ; la 0.12.0 l'affiche comme « code 3 »
(`devices/HeyCyanFrame.java`). Le sens de ce code n'est pas établi.
Journal Android : `adb logcat -s A21Lunettes`.

Le fichier du SDK n'est pas dans ce dépôt. La chaîne de construction le télécharge depuis
`ebowwa/HeyCyanSmartGlassesSDK` (version figée, empreinte vérifiée). Pour construire à la main,
le poser dans `app/libs/`.

### Montre OUKITEL BT12 (famille GloryFit Pro)

La montre du projet s'annonce « BT12 », modèle interne « lark ». Elle ne parle pas Moyoung :
ses services sont ceux de la famille GloryFit Pro (puce Actions ATS3085L).

Version 0.11 : A21 l'écoutait sans rien lui envoyer. Version 0.12.0 : A21 lui parle.

Réglages › Appareils › « Ma montre : état et commandes ».

| Option | Trame envoyée |
|---|---|
| batterie | `01 a4 aa 16` |
| fiche de la montre (modèle, versions, batterie) | `01 a4 aa aa` |
| résumé du jour (pas, kcal, distance) | `01 c3 aa aa` |
| mise à l'heure | `01 a3 01 04 <secondes depuis 1970> 10 02 <fuseau> <minutes>` |
| faire sonner la montre, arrêt seul après 5 s | `01 a5 ab 04 01 01`, puis `… 00` |
| afficher un texte (notification) | réglage `01 b2 ab ab …`, puis `01 b0 ab ab …` en morceaux |
| mesures de santé du jour | index `01 c5 aa 01 08 …`, puis `01 c6 aa 01 0a …` |
| phases de sommeil | `01 c6 aa 04 08 …` |

- Les commandes partent par le service `0x56FF`, caractéristique `0x34F1`, en écriture sans réponse.
  La montre répond sur `0x34F2`. A21 écoute aussi `0x35F2` (service `0x55FF`).
- Commande courte : `01 | groupe | mode | opération | longueur | valeur`, mode `aa` lire, `ab` écrire,
  `ac` annonce venue de la montre.
- Commande ou réponse longue : morceaux `01 | groupe | mode mode | numéro | données`, puis
  `01 | groupe | mode mode | fd | ou-exclusif de tous les octets des morceaux`.
- Nombres : octet fort en premier. Textes : UTF-16, octet fort en premier.
- A21 traduit aussi ce que la montre annonce d'elle-même : batterie, « chercher le téléphone »,
  boutons musique, déclencheur photo. Le reste s'affiche en hexadécimal.
- Les mesures de santé (groupe `0xC6`) : pas, calories, distance, fréquence cardiaque, SpO₂,
  tension, VFC par minute, et phases de sommeil.
  - Lecture : `01 c5 aa 01 08 <début> <fin>` donne le numéro de la dernière trame, puis
    `01 c6 aa 01 0a <début> <fin> <trame>` pour chaque trame (une par jour sur la BT12).
    Réponse en morceaux : `numéro de trame (2) | début (4) | enregistrements`, chaque enregistrement
    étant `décalage en minutes (2) | masque de champs | champs`.
  - En direct : la montre pousse d'elle-même la minute en cours, `01 c6 ac 01 00 | longueur |
    instant (4) | masque | champs`, puis `01 c6 ac 01 fd | contrôle`.
  - Sommeil : `01 c6 aa 04 08 <début> <fin>` ; morceaux numérotés sur deux octets, fin `fd fd`.
    Sans sommeil enregistré, la montre répond `01 c6 aa 04 fd fd 00`.
  - Vérifié sur la BT12 le 23/12 : les pas, les calories, la distance et la fréquence cardiaque se
    relisent à la main dans les trames. Pas encore vus sur cette montre : sommeil, SpO₂, tension, VFC.
  - L'horloge interne de la BT12 comptait en heure de Chine (UTC+8) alors que son écran affichait
    l'heure juste : ses instants avaient sept heures de retard. A21 mesure cet écart sur ce que la
    montre pousse (`WatchLink.clockSkew`) et recale les heures affichées. Après « Mettre la montre
    à l'heure », les anciennes mesures gardent leur ancien décalage.
  - Écran « Mesures » (`HealthActivity`) : fréquence en direct, chiffres d'ensemble, courbe
    (`HeartChartView`), sommeil, détail minute par minute (`devices/HealthLog`). Les mesures
    restent en mémoire vive : rien n'est écrit sur disque ni envoyé. Aucune donnée de santé réelle
    ne figure dans ce dépôt : les tests utilisent des valeurs inventées.
  - A21 ne touche jamais aux services de mise à jour du logiciel (`e49a…`), ne remet rien à zéro
    et ne change aucune identité.

Sources des trames, trois projets publics qui se recoupent, sur des montres de la même famille
(même puce, mêmes services, modèle interne « lark ») :

- [tcsenpai/ht36](https://github.com/tcsenpai/ht36) (licence MIT) : trames essayées sur une HT36 ;
- [kenyob/HT36-Smart-Watch](https://github.com/kenyob/HT36-Smart-Watch) (licence MIT), `docs/06` : carte du protocole ;
- [rodgon/vwar-trex3](https://github.com/rodgon/vwar-trex3) : mêmes trames, essayées sur une DM58.

Aucun code n'en est repris : seules les valeurs des octets viennent de là. Sur la BT12 elle-même,
rien n'a encore été essayé. Journal Android : `adb logcat -s A21Montre`.

## Liaison automatique (version 0.15.0)

Jusqu'à la 0.14, il fallait toucher « Relier » à chaque ouverture d'A21, pour la montre comme pour
les lunettes. Depuis la 0.15.0 :

- à l'ouverture d'A21, `DeviceAutoLink` relie la montre et les lunettes choisies, sans passer par
  leurs écrans (réglage « Relier automatiquement », Réglages › Appareils, activé par défaut) ;
- quand une liaison tombe ou ne se fait pas, A21 se remet en attente tout seul : pour la montre,
  Android attend qu'elle revienne à portée (`connectGatt` en mode automatique) ; pour les lunettes,
  A21 réessaie après 5 s, 20 s, 1 min, puis toutes les 2 min ;
- « Couper la liaison » arrête ces essais jusqu'au prochain « Relier » ou à la prochaine ouverture ;
- garde-fou : si A21 s'est arrêté pendant la liaison automatique précédente, la suivante est sautée
  une fois, pour que l'appli reste ouvrable.

Limite : tout cela vit tant qu'A21 tourne. Si Android ferme l'appli en arrière-plan, les liaisons
tombent, et reviennent à la prochaine ouverture. Les garder en permanence demanderait un service
au premier plan, avec sa notification fixe : pas encore fait.

## Echos et Seraya, par le câble ou par internet (version 0.18.0)

Trois onglets, les mêmes sur chaque écran principal (`Tabs`) : **A21** (l'assistant du téléphone, avec
la montre et les lunettes : trois tuiles Montre / Mesures / Lunettes sous les onglets, depuis la 0.18.2),
puis **Echos** et **Seraya** (le PC, par le pont). Echos et Seraya portent les noms et les teintes des
onglets de la fenêtre Echos du PC, et l'appli a pris sa palette (`Ui` et le thème `A21`, repris de
`echos/verre_hud.py`) : fond nuit, cartes, accent violet, rose pour Seraya. La recherche d'appareils
et les réglages de liaison restent dans Réglages › Appareils.

- **Echos** (`EchosActivity`) : le fil du téléphone avec l'Echos du PC (`/api/conversation?session=tinyechos`)
  et une saisie (`/api/ask`). Les tours signés par Seraya s'affichent sous son nom.
- **Seraya** (`SerayaActivity`) : sa boîte de dialogue (tout ce qu'on lui dit et tout ce qu'elle dit, quelle que
  soit sa porte de sortie sur le PC — depuis la 0.18.3), ses réponses en entier, son journal, ses objectifs et ses procédures
  (éditables), un cycle à la demande, le réglage de ses notifications Windows, et une demande à déposer —
  tout par `/api/seraya`. Le propriétaire a choisi « tout piloter » le 23/12 ; le pont du PC
  (`F:\Echos\echos\pont.py`) a été élargi en conséquence. Confirmer une action reste au clavier du PC.
- **La liaison** (`BridgeScreen`, `EchosClient`) : le câble d'abord (`http://127.0.0.1:8791`, par adb
  reverse), sinon l'adresse « par internet » que le propriétaire saisit — celle que Tailscale donne au PC
  sur son réseau privé, en https (`devices/BridgeAddress` refuse tout le reste). Le pont, lui, n'écoute
  toujours que sur le 127.0.0.1 du PC : c'est `tailscale serve`, sur le PC, qui renvoie vers lui.
  La voie est choisie avant chaque requête par un « ping » sans jeton : une demande ne part jamais deux fois.

Ce qui suit décrit la première version (0.16.0), dont l'appairage n'a pas changé.

## Echos et Seraya (version 0.16.0)

A21 parle au PC par le **pont local d'Echos** (`F:\Echos\echos\pont.py`), sans rien y changer :

- le pont n'écoute que sur le `127.0.0.1` du PC ; le téléphone l'atteint par le câble USB, quand
  `Appairer.cmd` pose `adb reverse tcp:8791 tcp:8791`. A21 ne parle donc qu'à
  `http://127.0.0.1:8791`, et `res/xml/network_security_config.xml` lui interdit toute autre
  adresse en clair ;
- appairage : le PC affiche un code à six chiffres, à usage unique ; le propriétaire le tape dans
  A21, qui reçoit le jeton du pont (`/appairer?code=…`) et le range dans son stockage privé. Le
  jeton n'est jamais journalisé ni affiché ;
- « Demander à Echos » : `POST /api/ask {"text": …}`. Echos peut répondre et proposer ; confirmer
  une action reste au clavier du PC, le pont ne le laisse pas passer ;
- Seraya : `GET /api/seraya` (son journal, ses demandes en attente) et `POST /api/seraya
  {"demande": …}`. Le service d'Echos sait le faire, mais la liste blanche du pont ne contient pas
  encore ce chemin : tant qu'il n'y est pas, l'écran le dit (il lit `/diag`) au lieu d'essayer.
  L'ajouter est une décision du propriétaire, sur le PC.

Écran : `EchosActivity` (onglet « Seraya » de l'accueil, ou Réglages › Appareils). Client :
`EchosClient`. Rien de tout cela n'a encore tourné contre un vrai pont.

L'accueil porte quatre onglets de même largeur sous le titre : Montre, Mesures, Lunettes,
Seraya. Montre et Lunettes passent au vert quand ils sont reliés ; une ligne, dessous, donne
l'état et la batterie de chacun (depuis la 0.17.1 : avec la batterie dans les libellés, la
rangée débordait de l'écran).

## Liaison gardée quand A21 est fermée (version 0.17.0)

`LinkService` est un service « au premier plan » (type `connectedDevice`) : il garde A21 en vie
quand on quitte l'appli, donc les liaisons avec lui. Android exige une notification permanente ;
elle dit où en est chaque appareil (« Montre reliée, 95 % · Lunettes reliées, 100 % ») et
rouvre A21 quand on la touche.

- Il démarre quand A21 est à l'écran (`MainActivity.onResume`) : Android refuse ce démarrage à
  une appli en arrière-plan. Il ne démarre pas tout seul au démarrage du téléphone.
- Les liaisons restent tenues par `WatchLink` et `GlassesLink`, qui se relient seules sans
  limite de temps ; le service ne fait que les écouter (second écouteur, `setWatcher`).
- La batterie est relue toutes les trente minutes, pour que la notification reste juste.
- Si Android arrête A21 malgré tout, il relance le service, mais Android 12 et après lui
  refusent alors le premier plan (sauf si A21 est retiré de l'optimisation de la batterie) : le
  service s'arrête proprement, et reprend à la prochaine ouverture d'A21.
- Réglage : Réglages › Appareils › « Garder la liaison quand A21 est fermée », activé par défaut.
- Le journal des mesures ne garde que les sept derniers jours (`HealthLog.MAX_MINUTES`).

## Fichiers

| Fichier | Rôle |
|---|---|
| `DevicesActivity.java` | écran Appareils : recherche, connexion, lecture, choix |
| `devices/DeviceRecognizer.java` | devine le genre d'un appareil (Java pur) |
| `devices/DeviceSheet.java` | fiche de ce qui a été lu (Java pur) |
| `devices/MoyoungFrame.java` | trame Moyoung version 2 (Java pur) |
| `devices/GloryFitProCommands.java` | commandes GloryFit Pro (Java pur) |
| `devices/GloryFitProReassembler.java` | rassemble les réponses en morceaux (Java pur) |
| `devices/GloryFitProReading.java` | traduit les réponses de la montre (Java pur) |
| `devices/GloryFitProHealth.java` | mesures de santé de la montre (Java pur) |
| `devices/HealthLog.java` | mesures rangées minute par minute, chiffres d'ensemble (Java pur) |
| `HealthActivity.java`, `HeartChartView.java` | écran Mesures et courbe de fréquence cardiaque |
| `devices/HeyCyanFrame.java` | réponses courtes des lunettes (Java pur) |
| `devices/VendorFault.java`, `VendorGuard.java` | retiennent les erreurs du SDK des lunettes |
| `GlassesLink.java`, `GlassesActivity.java` | liaison et écran des lunettes (SDK HeyCyan) |
| `WatchLink.java`, `WatchActivity.java` | liaison et écran de la montre |
| `DeviceAutoLink.java` | liaison automatique à l'ouverture d'A21 |
| `LinkService.java`, `devices/LinkStatus.java` | liaison gardée quand A21 est fermée, et sa notification |
| `EchosClient.java`, `BridgeScreen.java`, `devices/BridgeAddress.java` | pont d'Echos : les deux voies, l'appairage, la carte de liaison |
| `Tabs.java`, `EchosActivity.java`, `SerayaActivity.java` | les onglets A21 / Echos / Seraya |

Le paquet `fr.a21assistant.devices` n'importe rien d'Android : il est testé sur une JVM normale.

## Suite prévue

1. **Montre** : essayer les commandes de la 0.12.0 sur la BT12 ; puis les réveils, la météo,
   « chercher le téléphone » et les boutons de la montre branchés sur l'assistant.
2. **Lunettes** : récupérer les photos, vidéos et sons ; régler le volume ; brancher le bouton
   des lunettes sur l'assistant.
3. **Seraya** : un mode « Echos local » vers le pont du PC, avec deux actions au catalogue,
   « demander à Echos » et « lire Seraya ».
4. **Tout relier** : une réponse de Seraya arrive sur la montre et se lit dans les lunettes.
