# Profils de protocole MCU

Profils intégrés : un fichier par MCU dans `core/src/main/resources/org/librehu/core/mcu/`, listés dans `index.json`.

Chaque modèle d'autoradio dialogue à sa façon avec sa MCU (le microcontrôleur qui gère le contact, l'alimentation,
les feux, les touches…). LibreHU-service sépare ce protocole du reste dans un **profil JSON**, importable et
exportable depuis l'onglet **MCU** de l'app (« Importer un profil », bouton d'export sur chaque profil).

- Profil intégré : **`jancar-jac-v1`** (Jancar UJC201 / AC8257, carte A0_AN). Moteur `jac`
  (`JacProtocol`) : le moteur générique, plus ce qu'un profil JSON ne sait pas dire. Exporté, il sert de modèle pour en
  écrire d'autres.
- Profil intégré : **`ksw-px6`** (MCU KSW des écrans Android de BMW, Mercedes-Benz…, service v194), détaillé
  [plus bas](#ksw-ksw-px6). **Pas encore essayé sur un autoradio.**
- Profils intégrés **expérimentaux** `qf-uis7862` (QF / Qianfeng, Unisoc UIS7862), `fyt-uis7862` (FYT / Joying) et
  `ts-junsun` (firmware « TS » de Junsun, AC8227L / AC8257), détaillés
  [plus bas](#autres-autoradios-qf-uis7862-fyt-uis7862-ts-junsun). QF : démarrage, veille, réveil, ACK, son et touches
  repris du framework de QF (`QfProtocol`) ; FYT : démarrage et veille repris de `com.syu.ms` (`FytProtocol`) ; pour
  **remplacer** ces services (voir [Remplacer le service du fabricant](#remplacer-le-service-du-fabricant)). **Jamais essayés sur un
  autoradio** ; sur leur ROM d'origine, le port de la MCU est tenu par le service du fabricant.
- Profil intégré **expérimental** `jancar-jc-8227l` (Jancar AC8227L, carte JAC10003, MCU JCCM10 / JCCM20 / JCMM30) :
  mêmes trames que `jancar-jac-v1` (`EE FA`), jeu de commandes réduit (contact, version, date / heure, touches ;
  sorties PC_READY, sourdine, horloge, minuterie de veille ; pas de relais CAN `10`, d'antenne `43` ni d'ampli `44`).
  Port `/dev/ttyMT1` à 115200, vérifié avec le TWRP LibreHU et sous LineageOS (version du MCU, contact et heure lus ;
  réponse réelle dans `McuProfileTest`) ; droits de ce port sur une ROM : voir [platforms.md](platforms.md). Moteur
  générique ; puce de son cherchée à chaque démarrage, sourdine de l'ampli sur le GPIO 26, voir
  [Son des cartes AC8227L](#son-des-cartes-ac8227l). Sur le firmware d'origine, `com.jancar.services` tient le
  port. **Service pas encore essayé sur l'unité.**
- La clé `engine` choisit le moteur ; sans elle, c'est le moteur générique (`ProfileProtocol`), qui suffit à la plupart
  des MCU. Un test vérifie que le profil Jancar produit et décode exactement les trames relevées sur l'unité.
- Le profil choisi s'applique au redémarrage de la liaison (bouton « Redémarrer la liaison »).

## Choisir le port à la main

Onglet **MCU** (mode avancé), liste **Port de la MCU**. **Automatique** par défaut : port du profil, ou port trouvé par
le service. À changer seulement quand la MCU est introuvable.

- La liste montre les ports série de l'autoradio (`/dev/ttyS…`, `/dev/ttyMT…`, `/dev/ttyHS…`, USB). Le port réservé au
  boîtier CAN n'y est pas : un port n'a qu'un seul lecteur.
- Le choix remplace le **port** seulement. La vitesse et les trames restent celles du profil.
- La liaison redémarre aussitôt et la carte dit le résultat : « répond », « attente », « ne répond pas », « gardé par la
  ROM » (droits refusés) ou « ne s'ouvre pas ».
- Port refusé par la ROM : avec le root, le service se donne ce port jusqu'au prochain démarrage (aucune autre appli n'y
  gagne d'accès). Sans root, il faut une ROM qui ouvre ce port à LibreHU.
- **Pas de mise en veille sur un mauvais port** : d'habitude, une MCU muette veut dire « contact coupé ». Sur un port
  choisi à la main où la MCU n'a jamais répondu, le service le signale et laisse l'écran allumé.
- Un mauvais port peut gêner le GPS ou le Bluetooth jusqu'au redémarrage : ils utilisent aussi des ports série.
- Le choix ne lève aucune protection : sans profil d'autoradio, sans l'accord demandé pour une liaison expérimentale, ou
  tant que le service du fabricant tient la MCU, le port reste fermé.

Vérifié par des tests et des rendus d'écran. **Pas encore essayé sur un autoradio.**

## Format (version 1)

```json
{
  "format": "librehu-mcu-profile", "version": 1,
  "id": "jancar-jac-v1", "engine": "jac",
  "name": "Jancar JAC_V1 (UJC201, AC8257)",
  "description": "…",
  "serial": { "port": "/dev/ttyS1", "baud": 115200 },
  "frame": {
    "header": "EE FA",
    "lengthOffset": 2, "lengthCounts": "cmd_data", "lengthAdd": 0,
    "cmdOffset": 3,
    "checksum": "sum8", "checksumFrom": 0, "checksumAdjust": 0,
    "maxData": 130
  },
  "ack": { "cmd": "C0", "ackedByte": 0, "needs": ["01", "08", "1F", "80", "F1"], "timeoutMs": 500, "tries": 5 },
  "inputs": [
    { "signal": "acc", "cmd": "00" },
    { "signal": "date", "cmd": "09", "match": { "0": "00" }, "fields": { "yearHi": 1, "yearLo": 2, "month": 3, "day": 4 } }
  ],
  "outputs": {
    "pcReady": "1F 01", "muteOn": "08 01", "muteOff": "08 00",
    "date": "09 00 {yearHi} {yearLo} {month} {day}", "can": "10 {data}"
  },
  "board": { "reverseGpio": 2, "turnLeftGpio": 7, "turnRightGpio": 6, "backlightGpio": 5, "ampMuteGpio": 166,
             "antennaGpio": 110, "usbHubResetGpio": 174, "audioTable": "jancar-ac8257" }
}
```

| Clé | Sens |
|---|---|
| `id` | identifiant unique (`a-z 0-9 . _ -`) ; importer un profil de même id le remplace |
| `engine` | moteur de protocole : `jac`, `qf`, `fyt`, `ts` ; absent = générique. Un nom inconnu fait refuser le profil |
| `serial` | port série de la MCU (obligatoire) et vitesse (9600 à 921600) ; `variants` : autre port ou autre vitesse selon une propriété d'Android (`{"prop": "ro.qf.platform", "equals": …, "port": …}`), la première qui correspond gagne |
| `frame.header` | octets de synchronisation, en hexadécimal |
| `frame.lengthOffset` / `cmdOffset` | position de l'octet de longueur et de l'octet de commande (après l'en-tête) ; les données suivent le plus grand des deux |
| `frame.lengthCounts` | ce que compte la longueur : `data`, `cmd_data`, `frame` (trame entière) ou `after_length` ; `lengthAdd` est ajouté |
| `frame.checksum` | `none`, `sum8`, `xor8` ou `twos8` (complément à deux), calculé de `checksumFrom` à l'octet avant le contrôle, plus `checksumAdjust` (ex. Hiworld : `sum8`, `checksumFrom` 2, `checksumAdjust` -1) |
| `frame.txHeader` | en-tête écrit par l'autoradio quand celui de la MCU diffère (QF : `FF FE FD` reçu, `FF FD FE` envoyé), de même taille que `header` ; absent = le même dans les deux sens |
| `frame.fixed` | octets constants entre l'en-tête et les données, `{"position": "valeur"}`, écrits mais pas vérifiés (ex. un type de trame constant `{"4": "01"}`) ; jamais sur la longueur ni la commande |
| `frame.trailer` | octets après la somme de contrôle (QF : `FF`), écrits et vérifiés ; 4 au plus |
| `frame.lengthBytes` | taille du champ de longueur à partir de `lengthOffset` : 1 (défaut) ou 2, lus en gros-boutiste (FYT : `88 55 LEN_HI LEN_LO`) |
| `ack` | trame d'acquittement (`cmd`, octet portant la commande acquittée), commandes à renvoyer tant qu'elles ne sont pas acquittées ; absent = pas d'acquittement |
| `inputs` | signaux reçus : `acc`, `handbrake`, `headlight`, `backlight`, `reverse` (booléens : octet `byte`, `mask`, `invert`), `version` (ASCII), `date`, `time` (`fields`), `key` (canal puis valeurs), `can` (octets bruts depuis `byte` ; `"byte": -1` : **copie de la trame entière** telle que reçue, pour le moteur CAN, en plus de ce que les autres entrées en lisent — service v194). `match` filtre sur des octets de données. Le premier qui correspond gagne |
| `outputs` | trames envoyées (`pcReady`, `muteOn`/`Off`, `ampOn`/`Off`, `antennaOn`/`Off`, `date`, `time`, `can`, `queryClock`, `watchdogOff`, `resetSoc`, `sleepTimer`, `beat`, `volume`, `frontLed`, `frontPwm1`, `frontPwm2` : LED de façade) : commande puis données, avec `{yearHi} {yearLo} {month} {day} {hour} {minute} {second} {units} {level} {data}` (`{level}` : volume du service ; avec une sortie `volume`, la MCU porte le son : volume et sourdine lui sont envoyés) (`{units}` : durée de veille de la MCU, `F1 {units}` sur Jancar). Les champs d'horloge marchent dans `date` comme dans `time` (une MCU qui règle date et heure d'une seule trame n'a que `time`). Une sortie absente n'est pas envoyée |
| `beatMs` | période (100 à 60 000 ms) de la sortie `beat`, le battement que la MCU attend de la SoC ; 0 ou absent = aucun (service v194) |
| `vendorPackages` | paquets du fabricant qui tiennent le port de la MCU sur la ROM d'origine (QF `com.qf.framework`, FYT `com.syu.ms`, KSW `com.wits.pms`) : tant que l'un d'eux est actif, le lien attend (« le service du fabricant tient la MCU ») ; voir [Remplacer le service du fabricant](#remplacer-le-service-du-fabricant) |
| `commands` | trames nommées (`"nom": "commande données"`, comme `outputs`) que l'onglet **Outils MCU** propose en boutons quand le profil en service n'est pas le Jancar (service v194) |
| `canRelay` | `true` : la MCU transmet aussi vers le boîtier CAN (réponses et commandes de clim) ; sinon LibreHU ne fait que lire |
| `notes` | texte libre : d'où viennent les valeurs |
| `board` | GPIO de la SoC (marche arrière, clignotants, rétroéclairage, mute ampli, antenne, `usbHubResetGpio` : reset du hub USB, impulsion basse de 20 ms) ; `null` = non câblé. Son : `audioTable` (id d'une [table de cartes son](#cartes-son-audio)) **ou** `audioChip` (`bd37534`, `tm2313`) ; aucun des deux = pas de puce pilotée. `audioBus`, `audioAddress` : remplacent ceux de la table ou de la puce ; `audioAndroidInput`, `audioAuxInput` : entrées de la puce (TM2313 : 0 à 2 = stéréo 1 à 3). Ancien nom accepté : `"audioChip": "ac8227l"` = `"audioTable": "jancar-ac8227l"` |

Un profil invalide est refusé avec la raison (champ manquant, hexadécimal faux, sortie inconnue…).

Sans entrée `time` ni sortie `queryClock` (horloge de la MCU illisible), le service n'attend plus l'heure de la MCU
avant de lui envoyer celle d'Android (service v194).

## KSW (`ksw-px6`)

MCU des écrans Android KSW posés devant le système d'origine de la voiture (BMW, Mercedes-Benz…). Le protocole vient
de trois sources, recoupées octet par octet :

- **« KSW API – Commands » v2.12** de VincentZ4 (19/06/2020, CC BY-NC ; PX6, Android 9, BMW F1x 2011-2012 CIC
  8.8/10.25") : port `/dev/ttyS3` sur PX6, trame, somme de contrôle, commandes `60` à `79` et leurs exemples encadrés ;
- **McuCommunicator** (<https://github.com/KswCarProject/McuCommunicator>, GPL-3.0, d'après le travail de
  VincentZ4) : battement, événements de la MCU (`A1` : touches, données voiture, clim, frein à main, portes) ;
- le **service central de KSW** tel que KswCarProject l'a publié (<https://github.com/KswCarProject/KswCenterService>,
  lu seulement) : 115200 bauds, ports des unités Snapdragon, battement `68 08 00` chaque seconde, `61 00` envoyé au
  démarrage, contact (`10 xx`, `11 05 xx`), marche arrière (`11 01 xx`), version (`12`, 40 octets), écran
  (`69 12 01` Android, `69 12 02` système de la voiture : le PDF nomme ces deux-là à l'envers), écran allumé / éteint
  (`6C 02 xx`), commande vocale (`69 13 xx 00`).

| | |
|---|---|
| Trame (dans les deux sens) | `F2 00 CMD LEN D0..Dn-1 SUM`, LEN = n, SUM = (octets 1 à Dn-1) xor `FF` ; ex. `F2 00 6A 02 0D 00 86` |
| Port, vitesse | `/dev/ttyS3` (PX6), 115200 ; unités Snapdragon : `/dev/ttyMSM1`, `/dev/ttyHSL1` (MSM8937), `/dev/ttyHS1` (M600, Android 11 et plus) : exporter le profil, changer `port` et `id`, l'importer |
| Démarrage | `61 00` (demande de version) jusqu'à la réponse `12` |
| Battement | `68 08 00` toutes les 1000 ms (`beat`, `beatMs`) |
| Heure | `64 AA MM JJ hh mm ss 00` (année − 2000, 24 h), chaque minute comme les autres MCU |
| Entrées | contact `10 xx` et `11 05 xx`, marche arrière `11 01 xx`, version `12`, frein à main `A1 10` (D1 bit 3) |
| Données voiture | chaque trame `A1` (sous-commande en D0 : `17` touches, `19` données, `1C` clim, `10` frein à main / ceinture / clignotants, `12` portes) est copiée entière au moteur CAN (`"byte": -1`), lue par un profil de voiture KSW (type de boîtier `ksw-mcu`, moteur 2.8 pour les touches) ; réglage CAN « par le MCU » |
| Commandes (onglet Outils MCU) | écran Android / voiture, son de la voiture / musique Android, écran allumé / éteint, commande vocale, lecture en cours, clim + / −, caméra avant (le PDF la dit inutilisée en 2019) |

Laissés de côté exprès : les réglages que la MCU garde (type de voiture, protocole CAN, caméras, ampli… : une mauvaise
valeur peut couper le lien avec la voiture), le mode mise à jour de la MCU et l'extinction (`69 10 01`) ; un profil
importé peut les ajouter. Pas de puce audio ni de GPIO pilotés : la MCU KSW s'en charge.

**Le port est aussi celui du service de KSW** (`com.wits.pms`, appli système) : comme ivi-services sur Jancar,
un seul des deux doit lire la MCU (deux lecteurs sur un même port série se partagent les octets au hasard et
cassent les trames des deux). Rien n'est encore essayé sur un autoradio KSW.

## Cartes son (`audio/`)

Un même autoradio existe avec plusieurs puces de son. Une **table** (`audio/<id>.json`, format `librehu-audio-boards`)
donne le câblage de chaque carte ; le profil MCU la nomme dans `board.audioTable`.

- `boards` : lignes lues dans l'ordre, la première qui convient gagne. `id` = expression régulière sur l'identifiant de
  carte (absente = toutes) ; `ifAnswers` = seulement si la puce répond sur le bus. La dernière ligne convient à tous.
- `use` : modèle de `templates` (puce, broche de reset, entrées, gains), que la ligne peut compléter.
- `bus` : bus I2C de la table ; une ligne peut en donner un autre.
- `tuners` : lettre de l'identifiant → tuner ; `unreadable` : valeurs qui veulent dire « pas lu ».
- `driven: false` : puce connue, mais pas encore pilotée.

L'identifiant de carte est lu dans les fichiers de `detect/fingerprint.json` (`boardId`).

Tables intégrées : `jancar-ac8257` et `jancar-ac8227l`.

## Son des cartes AC8227L

Table [`jancar-ac8227l`](#cartes-son-audio).

Il existe beaucoup de cartes JCAC10003 différentes, avec quatre puces de son possibles ou aucune. Le service choisit donc
à chaque démarrage, avec la règle de l'appli d'origine (ivi-services 3.0.0 du firmware V1.1.21R7) : d'abord
l'identifiant de carte donné par le noyau (`jancar_board_id`), puis, s'il ne suffit pas, la puce qui répond sur le bus.

| Identifiant | Puce | Bus | Entrées Android / AUX | Pilotée par LibreHU |
|---|---|---|---|---|
| `E0…` (sauf `E0_E`, `E0_F`) | BD37534 (`0x40`) | `/dev/i2c-3` | 11 / 0 | oui |
| `E1…` | BD37534 | `/dev/i2c-3` | 11 / 1 | oui |
| `D1…`, `AA…` | BD37534 | `/dev/i2c-3` | 11 / 0 | oui |
| `D0…`, `30…`, `M1` à `M4` | TM2313 (`0x44`) | `/dev/i2c-3` | 0 / 2 | oui |
| `E0_E…` | BU32107 | `/dev/i2c-3` | 16 / 4 | non (broche d'alimentation à confirmer) |
| `E0_F…` | AK7604 | `/dev/i2c-1` | 16 / 1 | non (broche de reset à confirmer) |
| tout le reste, ou illisible | TM2313 s'il répond, sinon aucune | `/dev/i2c-3` | 0 / 2 | oui / son d'Android seul |

- Sourdine de l'ampli : GPIO 26 (1 = coupé) sur toutes ces cartes.
- TM2313, pilote `core/audio/Tm2313.kt` (fiche Titan Micro TM2313 V2.4 et appli d'origine) : volume 0 à -78,75 dB par
  pas de 1,25 dB, haut-parleurs 0 à -37,5 dB, graves et aigus ±14 dB, loudness marche / arrêt, gain d'entrée jusqu'à
  +11,25 dB. Pas de médium, de caisson, de mixage ni de fréquences de tonalité : l'onglet Audio les cache. La puce
  n'amplifie pas : monter le gain d'entrée Android si le son est trop faible.
- Aucune puce ne répond, ou puce pas encore pilotée : le service n'envoie rien. Les touches de volume règlent alors le
  volume d'Android, et l'onglet Audio ne montre que ce qui marche encore.
- La ROM doit laisser le service ouvrir `/dev/i2c-3` et `/dev/gpios_ioctl`, voir [platforms.md](platforms.md).
- Pour forcer une puce : importer un profil avec `"audioChip": "tm2313"` ou `"bd37534"` et son `audioBus`.
- **Pas encore essayé sur un autoradio** : règle et câblage lus dans l'appli d'origine.

## Autres autoradios (`qf-uis7862`, `fyt-uis7862`, `ts-junsun`)

Trois profils **expérimentaux**, jamais essayés sur un autoradio par LibreHU. Le but est le même que sur Jancar :
**remplacer** le service du fabricant, pas lui parler. Sur la ROM d'origine, ce service tient le port de la MCU (comme
ivi-services sur Jancar) ; il doit être désactivé (root) avant que LibreHU prenne le port, sinon les deux lecteurs se
volent les octets.

| Profil | Autoradios | Port | Trame | Source |
|---|---|---|---|---|
| `qf-uis7862` | QF / Qianfeng sur Unisoc UIS7862 (Roco K706…) | `/dev/ttyS0` à 115200 ; `/dev/ttyS2` sur les plates-formes 8581 et 7861, `/dev/ttyHS3` sur 6125, `/dev/ttySPRD0` sur 786212yk | MCU → autoradio `FF FE FD LEN TYPE ID valeurs XOR FF`, autoradio → MCU `FF FD FE …` ; `TYPE` 0 commande, 1 message, 2 ACK (octet « commande » du profil) ; `LEN` compte type + id + valeurs ; XOR du type à la dernière valeur | Framework de QF (`QF_Framework.apk`, décompilé : `McuManagerService`, `protocol/CarsysoSystemFactory`, `DefaultMcuStateListener`) ; [mason-coks/qf-headunit-notes](https://github.com/mason-coks/qf-headunit-notes) (deux trames vérifiées sur un K706) |
| `fyt-uis7862` | FYT / Joying (UIS7862, SC9853i…) | `/dev/ttyS2` par défaut (`/dev/ttyS3` ou `/dev/ttyS0` selon la famille de plate-forme : importer un profil pour changer) ; 115200 si `ro.fyt.mcu_type` = 1, sinon 38400 | `88 55 LEN_HI LEN_LO charge XOR`, même forme dans les deux sens ; XOR de la longueur et de la charge ; 1er octet de la charge = commande (`01` carte principale, `E3` boîtier CAN) | Service de FYT `com.syu.ms` ([PimpinPumpkin/fyt7862-mods](https://github.com/PimpinPumpkin/fyt7862-mods), `artifacts/apps/`, décompilé : `z/k.b`, `z/i.j`, `t0/a`, `t0/d`) ; [cssbruno/cabin](https://github.com/cssbruno/cabin) (`JoyingSerialConfig`, `PowerSequence`, trames de test) |
| `ts-junsun` | Firmware « TS » de Junsun (`com.ts.MainUI`, `libts70xhw.so`) sur AC8227L et AC8257, vendu aussi sous Tmotec, Alps, Radical… | `/dev/ttyMT2` à 38400 sur la Junsun V1 (`/dev/ttyMT0` vu sur une FF5000) ; DSP sur `/dev/ttyMT3` (trames `8A A8`) | `23 CMD LEN données XOR` dans les deux sens, XOR de CMD, LEN et des données ; `43` boîtier CAN, `4B` touche, `53` état, `56` version, `47` identifiant | [iscle/MainUI](https://github.com/iscle/MainUI) (`app/src/main/jni/mcu.c`, réécriture de `libts70xhw.so` d'après son désassemblage) ; [ebjerk01/android-headunit-re](https://github.com/ebjerk01/android-headunit-re) |

### QF : ce que LibreHU fait à la place de `com.qf.framework`

Pilote `QfProtocol` (profil + ce qu'un profil JSON ne sait pas dire) :

| Moment | Trame envoyée | Fin |
|---|---|---|
| Démarrage | `FF FD FE 03 01 10 00 11 FF` (message système 10, valeur 00 « démarrage normal »), renvoyée toutes les 4 s, 5 fois au plus | ACK de la MCU `FF FE FD 03 02 10 00 …` |
| Avant la veille | `FF FD FE 03 01 10 01 10 FF` (valeur 01 « veille ») | — |
| Réveil | `FF FD FE 03 01 10 02 13 FF` (valeur 02 « réveil »), renvoyée comme au démarrage | ACK de la MCU `… 02 10 02 …` |
| Chaque message de la MCU | ACK `FF FD FE 02 02 ID XOR FF` (ex. contact : `FF FD FE 02 02 24 26 FF`) | sauf ids `17`, `19`, `29`, `31`, `41`, `B0`, `B1`, `C1`, que QF n'acquitte pas non plus |

Signaux lus (ids en hexadécimal, valeur au 1er octet après l'id) : `22` phares (1 = allumés), `23` frein à main, `24`
contact (**inversé : 1 = coupé**), `25` version (texte ASCII), `28` marche arrière (1 = engagée), `29` tension
batterie (échelle inconnue), `41` trame du boîtier CAN (Hiworld `5A A5…`, lue par le moteur CAN). Vers la MCU : `40` =
trame pour le boîtier CAN.

**Jamais envoyés** : ids `11` (arrêt), `12` (recovery), `30` / `33` (mise à jour de la MCU) ; valeurs système `05`
(mise à jour) à `08` (réinitialisation, redémarrage, arrêt). Le framework d'origine met aussi
`persist.sys.poweron=true` au démarrage : pas encore repris (rôle inconnu).

Son et touches (`CarsysoSoundEffectFactory`) : sourdine `01 82 on durée`, volume `01 83 niveau` (0 à 32, mis à
l'échelle du volume du service), ampli `01 87 01/00`. Volume et sourdine partent après la réponse de la MCU au
démarrage, puis à chaque changement. Touches `20` et `27` : transmises brutes aux applis (canal = l'id, valeurs =
le reste ; BtnRemap peut les apprendre) : la table touche → Android de QF est dans des fichiers XML de l'unité, pas
dans son framework. Port selon `ro.qf.platform` (`McuManagerService.initSerialPort`).

### FYT : ce que LibreHU fait à la place de `com.syu.ms`

Pilote `FytProtocol` :

| Moment | Trame | Rôle |
|---|---|---|
| Démarrage, réveil | `88 55 00 03 01 AA 55 FD` renvoyée jusqu'à la 1ʳᵉ trame de la MCU, puis `88 55 00 03 01 AA 56 FE` | « SoC pas prêt », puis « SoC prêt » (`t0/a`, `t0/d.b`) |
| MCU `01 00 89 53` (répété) | `01 AA 55`, puis `01 AA 5F` dès la 5ᵉ | préparation de la veille |
| MCU `01 00 89 54` | `88 55 00 03 01 AA 61 C9` | étape 3 de la veille |
| MCU `01 00 89 55` | `88 55 00 03 01 AA 62 CA` | veille (Android se met en veille) |
| MCU `01 00 00 21` | `88 55 00 03 01 AA 60 C8`, une fois par 2 s au plus | rôle pas établi (réveil probable) |

Signaux lus (codes `FinalMain` de FYT) : contact `01 00 00 31` (mis) / `32` ou `22` (coupé), phares `01 00 00 13` /
`12`, frein à main `01 00 06 xx` (à confirmer), boîtier CAN `E3 …` (dans les deux sens). Pas d'ACK des messages de la
MCU dans `com.syu.ms`. La MCU mène la veille : pas de minuterie à envoyer. Marche arrière : côté noyau chez FYT (module
caméra, `sys.car.reverse`), pas par la MCU ; son : puce DSP sur I2C pilotée par la SoC, pas encore reprise.

## Remplacer le service du fabricant

Onglet **MCU**, carte « Service du fabricant » (profil avec `vendorPackages`) :

1. **Preuve** (root) : un processus du fabricant tient bien le port du profil (lien `-> /dev/ttyS…` dans
   `/proc/*/fd`). Sinon rien n'est fait et la carte dit qui tient le port (ou que personne ne le tient : mauvais port).
2. Confirmation de l'utilisateur (ce que le service d'origine faisait et que LibreHU ne fait pas encore s'arrête).
3. `pm disable` des paquets, `am force-stop`, puis le lien redémarre et LibreHU prend le port.
4. **Retour arrière** (`TakeoverGuard`) : chaque démarrage de l'autoradio compte comme raté tant que la MCU n'a pas
   répondu ; après 2 démarrages ratés de suite, le suivant réactive les paquets (`pm enable`) avant d'ouvrir le port.
   La MCU muette après tous les essais d'un démarrage : réactivation tout de suite. Le service d'origine reprend la
   main au redémarrage suivant de l'autoradio.
5. « Le rendre » : réactivation à la demande, puis redémarrer l'autoradio.

Secours manuel (adb, PowerShell) : `adb shell su -c 'pm enable com.qf.framework'` (ou `com.syu.ms`, `com.wits.pms`).

### TS / Junsun : pilote `TsProtocol`

D'après la réécriture de `libts70xhw.so` par iscle/MainUI (`mcu.c`) :

| Moment | Trames |
|---|---|
| Un essai de démarrage | état de l'autoradio `53` (9 octets : `10 88 63 00 FF FF FF 4B 00` au départ : sourdine, ampli, rétroéclairage jour 6 / nuit 3), table du volant `50` (60 octets à zéro), 2ᵉ trame d'init `4B` (46 octets à zéro) |
| Fin du démarrage | la MCU a envoyé son état `53` (bit 0 du 1er octet à 1), sa version `56` et son identifiant `47` ; l'autoradio renvoie alors son état avec `0A` (« en marche ») |
| Ensuite | état renvoyé toutes les 700 ms (battement) ; sourdine = bit 4 de l'octet 0, ampli = bit 7 de l'octet 1 |

Touches : `4B type valeur mode`, transmises brutes aux applis. **Pas encore connus** : les bits de l'état de la MCU qui
portent le contact et la marche arrière (marqués « à corriger » dans la réécriture), la veille. Tant qu'ils manquent,
LibreHU ne propose pas de remplacer MainUI sur ces autoradios (pas de `vendorPackages` dans le profil) ; le profil sert
sur une ROM sans MainUI, ou pour relever les trames dans l'onglet **MCU**.
