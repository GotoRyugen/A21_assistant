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

## Fichiers

| Fichier | Rôle |
|---|---|
| `DevicesActivity.java` | écran Appareils : recherche, connexion, lecture, choix |
| `devices/DeviceRecognizer.java` | devine le genre d'un appareil (Java pur) |
| `devices/DeviceSheet.java` | fiche de ce qui a été lu (Java pur) |
| `devices/MoyoungFrame.java` | trame Moyoung version 2 (Java pur) |

Le paquet `fr.a21assistant.devices` n'importe rien d'Android : il est testé sur une JVM normale.

## Suite prévue

1. **Montre** : envoyer une notification à la montre. Il faut d'abord le relevé de la
   version 0.10.0 (version du protocole, services) et les numéros de commande vérifiés.
2. **Lunettes** : brancher le SDK HeyCyan (photo, audio, batterie).
3. **Seraya** : un mode « Echos local » vers le pont du PC, avec deux actions au catalogue,
   « demander à Echos » et « lire Seraya ».
4. **Tout relier** : une réponse de Seraya arrive sur la montre et se lit dans les lunettes.
