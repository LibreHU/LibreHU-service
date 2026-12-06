# Profils de protocole MCU

Chaque modèle d'autoradio dialogue à sa façon avec sa MCU (le microcontrôleur qui gère le contact, l'alimentation,
les feux, les touches…). LibreHU-service sépare ce protocole du reste dans un **profil JSON**, importable et
exportable depuis l'onglet **MCU** de l'app (« Importer un profil », bouton d'export sur chaque profil).

- Profil intégré : **`jancar-jac-v1`** (Jancar UJC201 / AC8257, carte A0_AN). Le service l'exécute avec son
  implémentation native (`JacProtocol`) ; le même profil exporté en JSON sert de modèle pour en écrire d'autres.
- Profil intégré : **`ksw-px6`** (MCU KSW des écrans Android de BMW, Mercedes-Benz…, service v194), détaillé
  [plus bas](#ksw-ksw-px6). **Pas encore essayé sur un autoradio.**
- Profil à importer : **`jancar-jc-8227l`** (autoradios Jancar **AC8227L**, MCU JCCM10 / JCCM20 / JCMM30), fichier
  [mcu-profiles/jancar-jc-8227l.json](mcu-profiles/jancar-jc-8227l.json), détaillé [plus bas](#jancar-ac8227l-jancar-jc-8227l).
  **Pas encore essayé sur un autoradio.**
- Tout autre profil est exécuté par le moteur générique (`ProfileProtocol`). Un test unitaire vérifie que ce moteur,
  avec le profil Jancar, produit et décode exactement les mêmes trames que l'implémentation native.
- Le profil choisi s'applique au redémarrage de la liaison (bouton « Redémarrer la liaison »).

## Format (version 1)

```json
{
  "format": "librehu-mcu-profile", "version": 1,
  "id": "jancar-jac-v1",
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
             "antennaGpio": 110, "usbHubResetGpio": 174, "audioChip": "bd37534", "audioBus": 6,
             "audioAddress": "40" }
}
```

| Clé | Sens |
|---|---|
| `id` | identifiant unique (`a-z 0-9 . _ -`) ; importer un profil de même id le remplace |
| `serial` | port série de la MCU et vitesse (9600 à 921600) |
| `frame.header` | octets de synchronisation, en hexadécimal |
| `frame.lengthOffset` / `cmdOffset` | position de l'octet de longueur et de l'octet de commande (après l'en-tête) ; les données suivent le plus grand des deux |
| `frame.lengthCounts` | ce que compte la longueur : `data`, `cmd_data`, `frame` (trame entière) ou `after_length` ; `lengthAdd` est ajouté |
| `frame.checksum` | `none`, `sum8`, `xor8` ou `twos8` (complément à deux), calculé de `checksumFrom` à l'octet avant le contrôle, plus `checksumAdjust` (ex. Hiworld : `sum8`, `checksumFrom` 2, `checksumAdjust` -1) |
| `ack` | trame d'acquittement (`cmd`, octet portant la commande acquittée), commandes à renvoyer tant qu'elles ne sont pas acquittées ; absent = pas d'acquittement |
| `inputs` | signaux reçus : `acc`, `handbrake`, `headlight`, `backlight`, `reverse` (booléens : octet `byte`, `mask`, `invert`), `version` (ASCII), `date`, `time` (`fields`), `key` (canal puis valeurs), `can` (octets bruts depuis `byte` ; `"byte": -1` : **copie de la trame entière** telle que reçue, pour le moteur CAN, en plus de ce que les autres entrées en lisent — service v194). `match` filtre sur des octets de données. Le premier qui correspond gagne |
| `outputs` | trames envoyées (`pcReady`, `muteOn`/`Off`, `ampOn`/`Off`, `antennaOn`/`Off`, `date`, `time`, `can`, `queryClock`, `watchdogOff`, `resetSoc`, `sleepTimer`, `beat`) : commande puis données, avec `{yearHi} {yearLo} {month} {day} {hour} {minute} {second} {units} {data}` (`{units}` : durée de veille de la MCU, `F1 {units}` sur Jancar). Les champs d'horloge marchent dans `date` comme dans `time` (une MCU qui règle date et heure d'une seule trame n'a que `time`). Une sortie absente n'est pas envoyée |
| `beatMs` | période (100 à 60 000 ms) de la sortie `beat`, le battement que la MCU attend de la SoC ; 0 ou absent = aucun (service v194) |
| `commands` | trames nommées (`"nom": "commande données"`, comme `outputs`) que l'onglet **Outils MCU** propose en boutons quand le profil en service n'est pas le Jancar (service v194) |
| `board` | GPIO de la SoC (marche arrière, clignotants, rétroéclairage, mute ampli, antenne, `usbHubResetGpio` : reset du hub USB, impulsion basse de 20 ms) ; `null` = non câblé. `audioChip` : `bd37534`, `tm2313` ou `null` (puce audio non pilotée) ; `audioBus`, `audioAddress` (par défaut `40`, `44` pour `tm2313`) ; `audioAndroidInput`, `audioAuxInput` : entrées de la puce (TM2313 : 0 à 2 = stéréo 1 à 3) |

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

## Jancar AC8227L (`jancar-jc-8227l`)

Autoradios Jancar à SoC Autochips **AC8227L** (micrologiciel stock `JCAC10003-OC2-V1.1.80R6`, novembre 2025). Le
paquet de mise à jour (`data.7z`, dossier `mcu/`) contient quatre micrologiciels MCU, choisis par la carte
(`ivi-config.ini`, section `[McuUpdateDate]`) :

| Fichier | Puce | Version (dans le fichier) | Profil |
|---|---|---|---|
| `JCCM10`, `JCCM20` | 8051 (vecteurs `LJMP`, 10 256 octets ; les deux ne diffèrent que par le nom) | `JCCM10-0-2023.06.01_09:44` | `jancar-jc-8227l` |
| `JCMM30` | Cortex-M (application en `0x08001000`, ~1,2 Kio de RAM ; MindMotion MM32 probable) | `JCMM30-0-2024.06.09_23:12` | `jancar-jc-8227l` |
| `JCST_8229E2_8T7` | HK32C030C8T7, même code que la MCU de l'AC8257 à 96 % (répartiteur identique) | 16/11/2024 | `jancar-jac-v1` (intégré) |

Port `/dev/ttyS1` à 115200 bauds (`ivi-config.ini`, section `[Platform]`). Trame JAC_V1 : `EE FA LEN CMD D.. CS`,
LEN = données + 1, CS = somme de tous les octets précédents.

Les trois premiers partagent un même jeu de commandes, lu dans le code (répartiteur `?C?CCASE` de Keil en `0x00D9`
pour JCCM, table et chaîne de comparaisons en `0x08002320` pour JCMM30 ; fonction d'envoi `0x20A7` / `0x08001AD8`) :

| Sens | Commande | Sens lu dans le code |
|---|---|---|
| SoC → MCU | `1F 01` | prêt (PC_READY) |
| | `08 xx` | mute |
| | `09 00 SS AA MM JJ`, `09 01 hh mm ss` | règle la date (siècle, année, mois, jour), l'heure |
| | `F1 xx` | minuterie de veille (la MCU garde `xx × 6`) |
| | `01`, `0E`, `0F`, `11`, `21`, `45`, `52`, `80`, `F0` | reçues, sens non établi ; `80` = chargeur d'amorçage et `0E` = reset sur la famille JAC_V1 : **jamais à l'essai** |
| | `0A` | JCMM30 seulement |
| MCU → SoC | `C0 cmd` | acquittement : JCCM acquitte **toute** commande reçue sauf `C0` |
| | `00 xx` | contact (ACC) |
| | `09 00 …`, `09 01 …` | date, heure (même format que l'envoi) |
| | `0A` + 25 octets ASCII | version |
| | `20 canal v1..v4` (`30` en mode apprentissage) | touches : canal 2 molettes, 3 / 4 touches de façade (AD), 5 / 6 volant câblé ; `FF` de remplissage |
| | `52 x` | état à trois niveaux tiré d'une mesure analogique (seuils `0x5C`, `0x65`, `0x86`-`0x8E`, `0xF5`), sens inconnu |

Absents par rapport à `jancar-jac-v1` : relais du boîtier CAN (`10`), antenne (`43`), ampli externe (`44`), frein à
main (`04`), feux (`0B`). Le profil ne lit donc ni CAN ni frein à main.

Section `board` : seule la puce audio est renseignée. La surcouche `ODMDTBO` stock déclare deux puces sur `i2c0` :
`jancar_audio@44` (TM2313) et `bd37534@40` ; la spec Jancar AC8227L_96X V1.2 donne le choix « traitement audio
interne, TM2313 ou CSC37534 » (gamme 960 sans, 961 avec). Le profil vise le **TM2313** (961AL de l'utilisateur, puce
vue sur la carte JAC10003) :

- pilote `core/audio/Tm2313.kt`, d'après la fiche Titan Micro TM2313 V2.4 (compatible PT2313 / TDA7313) et la classe
  `AudioTM2313` de `libJanCarIVI.so` : un octet de commande par transfert I2C à l'adresse `0x44`, volume 0 à
  -78,75 dB par pas de 1,25 dB (changé pas à pas comme Jancar), haut-parleurs 0 à -37,5 dB + muet, graves et aigus
  ±14 dB par pas de 2 dB, loudness marche / arrêt, gain d'entrée 0 / 3,75 / 7,5 / 11,25 dB ;
- pas de médium, de caisson, de mixage Android sur AUX, ni de fréquences de tonalité : l'onglet Audio les cache ;
- le haut de la courbe de volume vaut 0 dB (la puce n'amplifie pas) : monter le gain d'entrée Android si le son
  est trop faible ;
- **entrées non vérifiées** : Android sur stéréo 1 (`audioAndroidInput` 0) et AUX sur stéréo 2 (`audioAuxInput` 1)
  sont des suppositions (pas d'ivi-services AC8227L analysé). Sans son : essayer 1 ou 2 dans le profil, ou tester à
  la main en root, par exemple `i2cset -y 0 0x44 0x5D` (stéréo 2, 0 dB, loudness arrêt), puis `0x5E` (stéréo 3).
- Unités avec CSC37534 : `"audioChip": "bd37534", "audioAddress": "40"`. Gamme 960 (sans puce) : `null`.

Les GPIO (marche arrière : GPIO 43 actif bas dans le device tree stock) passent sur l'AC8227L par un autre pilote
que `/dev/gpios_ioctl` de l'AC8257 : laissés à `null`.

**Limite** : le stock AC8227L tourne sous Android 8.1 (SDK 27) et le service demande Android 9 (minSdk 28) : il ne
s'installe pas sur ces unités tant que l'une des deux choses ne change pas.

