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
Journal Android : `adb logcat -s A21Lunettes`.

Le fichier du SDK n'est pas dans ce dépôt. La chaîne de construction le télécharge depuis
`ebowwa/HeyCyanSmartGlassesSDK` (version figée, empreinte vérifiée). Pour construire à la main,
le poser dans `app/libs/`.

### Montre OUKITEL BT12 (famille GloryFit Pro)

La montre du projet s'annonce « BT12 », modèle interne « lark ». Elle ne parle pas Moyoung :
ses services sont ceux de la famille GloryFit Pro (puce Actions ATS3085L), décrite par la
demande de fusion n° 6401 de Gadgetbridge.

- commandes : service `0x55FF`, écriture `0x35F1`, notification `0x35F2` ;
- données : service `0x56FF`, écriture `0x34F1`, notification `0x34F2` ;
- trame : `01 | commande | mode | champ | longueur | valeur`, mode `aa` lire, `ab` écrire, `ac` rapport ;
- fin d'une réponse en plusieurs paquets : `01 | commande | mode | fd | ou-exclusif`.

Réglages › Appareils › « Ma montre » : A21 se relie, demande à recevoir les annonces de la montre
et les affiche trame par trame (`devices/GloryFitProFrame.java`). Il ne lui envoie aucune commande :
les numéros de commande ne sont pas dans le texte public lu ; ils sont dans le document
`DM58-GloryFitPro-BLE-Protocol.md` joint à cette demande de fusion.
Journal Android : `adb logcat -s A21Montre`.

## Fichiers

| Fichier | Rôle |
|---|---|
| `DevicesActivity.java` | écran Appareils : recherche, connexion, lecture, choix |
| `devices/DeviceRecognizer.java` | devine le genre d'un appareil (Java pur) |
| `devices/DeviceSheet.java` | fiche de ce qui a été lu (Java pur) |
| `devices/MoyoungFrame.java` | trame Moyoung version 2 (Java pur) |
| `devices/GloryFitProFrame.java` | trame GloryFit Pro (Java pur) |
| `GlassesLink.java`, `GlassesActivity.java` | liaison et écran des lunettes (SDK HeyCyan) |
| `WatchActivity.java` | écran de la montre : écoute |

Le paquet `fr.a21assistant.devices` n'importe rien d'Android : il est testé sur une JVM normale.

## Suite prévue

1. **Montre** : avec la liste des commandes GloryFit Pro, lire la batterie, mettre à l'heure,
   envoyer une notification, puis les autres réglages.
2. **Lunettes** : récupérer les photos, vidéos et sons ; régler le volume ; brancher le bouton
   des lunettes sur l'assistant.
3. **Seraya** : un mode « Echos local » vers le pont du PC, avec deux actions au catalogue,
   « demander à Echos » et « lire Seraya ».
4. **Tout relier** : une réponse de Seraya arrive sur la montre et se lit dans les lunettes.
