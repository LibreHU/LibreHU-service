# Plateformes : plusieurs autoradios, un seul service

LibreHU-service ne vise plus seulement le Jancar UJC201. Au démarrage il relève l'**empreinte** de l'autoradio
(quelques propriétés système, fichiers et paquets connus), en déduit la **plateforme** (SoC, MCU, port série,
fabricant) et n'active que ce qui marche dessus (les **capacités**). Un autoradio inconnu reçoit le profil
**générique** : fonctions d'Android seulement, port de la MCU jamais ouvert.

Code : `core/src/main/kotlin/org/librehu/core/platform/` (logique pure, testée sur JVM), profils intégrés dans
`core/src/main/resources/org/librehu/core/platform/*.json`, côté Android `app/.../platform/PlatformStore.kt` et
`AndroidFingerprint.kt`. Page **Plateforme** de l'appli (rubrique Autoradio).

## Ajouter un autoradio

**Rien de propre à un autoradio n'est écrit dans le code : un autoradio de plus = des fichiers de données en plus.** Le
code sait seulement *comment* parler à une puce ou à un programme ; *où* et *avec quoi* vient des fichiers. C'est le
principe du [devicetree de Linux](https://docs.kernel.org/devicetree/usage-model.html) : les données décrivent le
matériel, et une clé choisit le pilote.

| Fichiers (`core/src/main/resources/org/librehu/core/`) | Contenu |
|---|---|
| `platform/<id>.json` | l'autoradio : comment le reconnaître, ce qu'il sait faire, son matériel ([`hardware`](#matériel-hardware)) |
| `mcu/<id>.json` | la MCU : port, trames, broches ([mcu-profiles.md](mcu-profiles.md)) |
| `audio/<id>.json` | les cartes son d'une famille, selon l'identifiant de carte ([mcu-profiles.md](mcu-profiles.md#cartes-son-audio)) |
| `detect/fingerprint.json` | ce que l'empreinte relève : propriétés, fichiers, ports série, paquets, identifiant de carte |
| `detect/socs.json` | nom de chaque SoC, d'après les valeurs qu'Android donne |

Chaque dossier a un `index.json` : la liste des fichiers, dans l'ordre. Un profil d'autoradio et un profil MCU
s'importent aussi depuis l'appli, sans nouvelle version. Il faut du code dans deux cas seulement : une puce ou un
protocole que LibreHU ne pilote pas encore, ou une fonction nouvelle.

`NothingHardCodedTest` relit le code à chaque compilation : il refuse le nom, le fichier, le port ou la broche d'un
autoradio écrit dans un fichier Kotlin. Les rares lignes permises (pilote d'un programme utilisé seulement s'il est
installé) y sont listées avec leur raison.

## Ordre de choix

1. **Choix manuel** dans l'appli (page Plateforme, « Choisir l'autoradio »), s'il existe encore.
2. **Déclaration de la ROM**, dans cet ordre :
   1. propriété `ro.librehu.platform` (et `ro.librehu.mcu` pour imposer un profil MCU) ;
   2. surcouche RRO sur les chaînes `librehu_rom_platform` / `librehu_rom_mcu` du service ;
   3. fichier `/vendor/etc/librehu/platform.json`, puis `/system/etc/librehu/platform.json` (profil complet).

   La déclaration n'est crue que si les conditions `all` du profil (celles du SoC) tiennent : une ROM construite
   pour un autre autoradio ne trompe pas le service.
3. **Détection** : tous les profils dont les conditions tiennent, triés par `priority`, puis nombre de
   conditions, puis id. Plusieurs ex aequo : le premier est pris, les autres sont affichés (« Aussi possible »).
4. **Générique** sinon.

Le résultat est gardé par empreinte (stockage « device protected », lisible avant le premier déverrouillage) : une
nouvelle ROM refait le choix. Un choix manuel ou une nouvelle plateforme s'applique au redémarrage de la liaison.

## Déclarer la plateforme dans une ROM

### Propriété (méthode des ROM LibreHU)

Les 12 branches de `android_device_alps_ac8257_demo` (LineageOS 16.0 à 21.0, crDroid 9.0 à 14.0) ont, dans
`device.mk` :

```make
PRODUCT_PROPERTY_OVERRIDES += \
    ro.librehu.platform=jancar-ujc201 \
    ro.librehu.mcu=jancar-jac-v1
```

Le service prend alors directement le profil Jancar testé, sans détection.

Les 3 branches de `android_device_alps_8227l_demo` (LineageOS 15.1, 16.0, 17.1 pour le Jancar JCAC10003, AC8227L)
déclarent de la même façon `ro.librehu.platform=jancar-jcac10003` et `ro.librehu.mcu=jancar-jc-8227l`. Ce profil est
**expérimental** : le service le prend sans détection, mais la liaison MCU (`/dev/ttyMT1`, 115200) attend la
confirmation de l'utilisateur sur la page Plateforme, tant qu'il n'a pas été essayé sur l'unité.

### Droit d'ouvrir le port de la MCU

Le service n'est pas une appli `system` : si le port de la MCU est réservé au système (`0660 system system`), la liaison
échoue avec « errno 13 ». La ROM donne alors à ce port un groupe à lui, et accorde ce groupe au service par
l'autorisation `org.librehu.permission.MCU_PORT` (niveau signature, demandée par le service seul), sans root :

```
# init .rc, après les droits posés par le vendor
chown system oem_2950 /dev/ttyMT1
chmod 0660 /dev/ttyMT1
```

```xml
<!-- /system/etc/permissions/librehu-mcu-port.xml -->
<permissions>
    <permission name="org.librehu.permission.MCU_PORT">
        <group gid="oem_2950"/>
    </permission>
</permissions>
```

Même groupe pour la puce de son et la sourdine de l'ampli des cartes AC8227L : `/dev/i2c-3` et `/dev/gpios_ioctl`, sans
retirer l'accès de ceux qui les utilisent déjà (la puce d'authentification Apple est aussi sur `/dev/i2c-3`).

Le service doit être dans l'image système (`/system/priv-app`) : Android ne garde ce groupe pour une autorisation
déclarée par une appli que si c'est une appli du système.

### Surcouche RRO

Pour une ROM qui ne peut pas ajouter de propriété, un paquet de surcouche (RRO) visant `org.librehu.service` peut
remplacer les chaînes `librehu_rom_platform` (id du profil) et `librehu_rom_mcu` (id du profil MCU, facultatif).
Attention : une surcouche **statique** de l'arbre device (`PRODUCT_PACKAGE_OVERLAYS`) ne s'applique qu'aux paquets
construits avec la ROM ; le service est installé à part (APK), il faut donc un vrai paquet RRO
(`runtime_resource_overlay`, cible `org.librehu.service`). C'est pourquoi les ROM LibreHU utilisent la propriété.

### Fichier de profil

Un profil complet (format ci-dessous) dans `/vendor/etc/librehu/platform.json` ou
`/system/etc/librehu/platform.json`. Il est ajouté à la liste des profils et déclaré à la fois. Fichier invalide :
ignoré et noté dans le journal.

## Format d'un profil (`librehu-platform-profile`, version 1)

```json
{
  "format": "librehu-platform-profile",
  "version": 1,
  "id": "mon-autoradio",
  "name": "Mon autoradio (SoC)",
  "soc": "unisoc-uis7862",
  "vendor": "fabricant",
  "mcuProfile": "fyt-uis7862",
  "mcuMode": "NATIVE",
  "serial": [{"port": "/dev/ttyS2", "bauds": [115200, 38400]}],
  "priority": 50,
  "level": "EXPERIMENTAL",
  "match": {
    "all": [{"prop": "ro.board.platform", "equals": "ums512"}],
    "any": [{"pkg": "com.syu.ms"}, {"prop": "ro.fyt.mcu_type", "matches": ".+"}]
  },
  "capabilities": {"mcu.link": "EXPERIMENTAL", "sound.volume": "AVAILABLE"},
  "hardware": {"usbRole": ["/sys/class/dual_role_usb/*/data_role"]},
  "drivers": {},
  "notes": "D'où viennent les informations.",
  "sources": ["firmware analysé hors ligne", "dépôt public"]
}
```

| Clé | Rôle |
|---|---|
| `id` | `[a-z0-9][a-z0-9._-]{0,63}` ; un id intégré est refusé à l'import |
| `soc`, `vendor` | obligatoires (1 à 64 caractères) |
| `mcuProfile` | id d'un profil MCU connu ([mcu-profiles.md](mcu-profiles.md)) ou absent |
| `mcuMode` | `NATIVE` (LibreHU pilote la MCU), `LISTEN` (lecture du port sur demande seulement), `OFF` |
| `serial` | ports à essayer (`/dev/tty…`) et vitesses ; plusieurs vitesses : départagées par écoute |
| `match` | `all` : toutes vraies ; `any` : au moins une. Condition = une cible (`prop`, `file`, `pkg`, `board`) et, pour `prop` / `board`, `equals` ou `matches` (expression régulière sur toute la valeur) |
| `level` | `OFFICIAL` (testé), `COMMUNITY` (validé par un testeur), `EXPERIMENTAL`, `GENERIC` |
| `capabilities` | clé → `AVAILABLE`, `EXPERIMENTAL`, `NEEDS_ROOT`, `NEEDS_SYSTEM`, `BLOCKED_BY_VENDOR`, `ABSENT` (absente = `ABSENT`) |
| `hardware` | matériel propre à l'autoradio, voir ci-dessous |

Taille maximale : 64 Kio. Import et export : page Plateforme (« Importer un profil », « Exporter l'empreinte »).

## Matériel (`hardware`)

Tout est facultatif. Une partie absente = LibreHU n'y touche pas.

| Clé | Contenu | Sert à |
|---|---|---|
| `makerApps` | programmes du fabricant : `service` (celui qui tient la MCU), `headlights` (pilote pour y lire les feux : `jancar-icar`), `bluetooth`, `cameras` | laisser la MCU, le Bluetooth ou la caméra au fabricant tant que son programme est actif |
| `bootCounter` | compteur du chargeur : `access` (`framework` ou `ioctl`), `address` (`0x…`), `max`, `overflow` (`update` ou `recovery` : ce que fait le démarrage d'après) | `boot.counter` |
| `touchPanel` | dalle tactile : `device` (nom de l'entrée, obligatoire), `matrix`, `panelId`, `calibration` (fichiers du fabricant, `{w}` et `{h}` = taille de l'écran), `calibrationSkip`, `retryProbe`, `keysFile`, `keys` (boutons de façade : `name`, `x`, `y`, `radius`, `click`, `long`, `repeat`, `longMs`) | `keys.touch` |
| `usbRole` | fichiers `data_role` du port USB, le premier qui existe est pris | `usb.role` |
| `microphoneGain` | propriété où le fabricant garde le gain des micros | `audio.microphone` |
| `twrpCan` | fichier du boîtier CAN que lit la TWRP de cet autoradio, dans `TWRP/` | `twrp.can` |
| `canPort` | port série d'un boîtier CAN relié à la SoC | port proposé d'office |
| `videoSwitch` | commutateur vidéo : `gpios`, `camera` (id Android), `positions` (`av`, `unused`, `front`, `rear` : niveau de chaque broche) | `video.input` |
| `rearCameras` | caméras de recul câblées, par type (`cvbs`, `ahd`), dans l'ordre d'essai | recul automatique |
| `cameraRoles` | id Android → rôle (`rear_cvbs`, `rear_ahd`, `rear_ahd_dvr`, `rear_ahd_9963`, `front`, `front_9963`, `left`, `right`, `usb`) | noms affichés |

Règles :

- **Tout est vérifié à la lecture** : ces valeurs finissent dans des programmes lancés en root. Un chemin hors de sa
  place, une adresse de la MetaZone déjà connue pour autre chose ou une clé inconnue fait refuser le profil, avec la
  raison.
- **Une fonction sans ses données** (`usb.role` sans `usbRole`…) fait refuser l'import ; dans un profil déjà importé ou
  fourni par une ROM, elle est seulement grisée.
- **Profil écrit avant `hardware`** : il prend le matériel du profil intégré de même `soc` et de même `vendor`.
- **Compteur de démarrages importé** : la remise à 0 à chaque démarrage reste éteinte tant que l'utilisateur ne
  l'active pas ; elle n'est d'office que pour les valeurs d'un profil intégré.

## Capacités

| Clé | Fonction |
|---|---|
| `mcu.link` | liaison avec la MCU (contact, alimentation, feux, touches) |
| `vehicle.signals` | contact, marche arrière, frein à main, feux reçus de la MCU |
| `sound.processor` | puce audio pilotée (BD37534, BU32107, AK7604…) |
| `sound.volume` | volume d'Android |
| `display.brightness` | luminosité |
| `display.picture` | réglages d'image de la dalle |
| `camera.reverse` | caméra de recul |
| `camera.fast_reverse` | recul rapide (passage par le second cœur ARM2 au démarrage) |
| `video.input` | entrée vidéo CVBS |
| `radio.tuner` | tuner radio |
| `radio.antenna_power` | alimentation de l'antenne |
| `audio.amplifier` | amplificateur (sourdine) |
| `keys.steering`, `keys.panel`, `keys.touch` | touches au volant, façade, tactiles |
| `boot.logo` | logo de démarrage |
| `power.quickboot` | démarrage rapide (QuickBoot) |
| `power.standby_timer` | minuterie de veille de la MCU |
| `usb.hub_reset` | reset du hub USB |
| `usb.role` | rôle du port USB OTG (hôte ou périphérique) |
| `usb.mtp` | mode MTP |
| `mcu.watchdog` | chien de garde de la MCU (redémarre l'autoradio figé) |
| `audio.microphone` | gain matériel et annulation d'écho du micro |
| `vehicle.turn_wires` | fils des clignotants sur le faisceau (GPIO), pour les OSD |
| `twrp.can` | TWRP de LibreHU qui lit le boîtier CAN (fichier `hardware.twrpCan`) |
| `car.front_led` | LED de façade |
| `can.box` | boîtier CAN |
| `clock.sync` | heure de la MCU |
| `boot.counter` | compteur de démarrages du chargeur, remis à 0 après chaque démarrage (intégré pour les Jancar UJC201 et JCAC10003, voir [atc.md](atc.md#compteur-de-démarrages)) |

Le rapport combine le profil et les droits du moment : `boot.logo`, `boot.counter`, `power.quickboot`, `display.picture`,
`camera.fast_reverse` et `mcu.link` demandent root (ou, pour `mcu.link`, une appli système) ; sinon
`NEEDS_ROOT`. Le service vérifie la capacité avant de lancer une fonction propre à un fabricant (passage ARM2,
image de la dalle, MTP, garde QuickBoot…).

### Ce que l'autoradio n'a pas

Un réglage propre à une carte ou à une puce (Jancar, Autochips, MediaTek…) reste visible mais **grisé, avec la raison**,
quand l'autoradio reconnu ou choisi ne l'a pas. Un seul état par réglage sert à la page, à la recherche et à l'appli
téléphone, qui ne peut pas le changer non plus :

- `PlatformStore.absent(capacité)` : la raison, ou null. Capacité du profil, ou apportée par la MCU choisie à la main
  (`Capability.ofMcu` : par exemple la puce audio nommée par le profil MCU) ;
- pages : `Card(titre, needs = capacité)`, `NeedsUnit`, `Greyed(raison)` (`ui/UnitGate.kt`) ;
- téléphone et recherche : `needs(raison) { … }` (`bridge/`) ;
- le moteur refuse aussi (GPIO des entrées CVBS, partitions et rôle USB Autochips, gain du micro, touches tactiles) : un
  réglage importé d'un autre autoradio ne pilote rien ici.

Selon la ROM et non le profil : appli de la ROM d'origine absente (enregistreur du fabricant, `makerApps.cameras`), pas de
décodeur MediaTek (basse latence d'Android Auto et de CarPlay) (`platform/Present.kt`).

**Son** : sans puce audio dans le profil de la MCU, le service n'en pilote aucune et les touches de volume règlent le
volume d'Android ; si la MCU porte le volume (sortie `volume`), il lui est envoyé.

## Sécurité

- Profil générique : le port de la MCU n'est **jamais** ouvert, même choisi à la main (voir
  [Choisir le port à la main](mcu-profiles.md#choisir-le-port-à-la-main)).
- Liaison MCU `EXPERIMENTAL` : aucune trame avant que l'utilisateur active « Laisser LibreHU piloter la MCU ».
- `LISTEN` : le service du fabricant garde le port ; LibreHU ne fait que lire, sur demande, pour une capture.
- L'empreinte exportée ne contient ni numéro de série, ni IMEI, ni adresse MAC : seulement des propriétés de
  modèle et de build, la présence de fichiers et de paquets connus.

## API

AIDL `ILibreHuService` (API 11) : `getPlatformInfo()` et `getCapabilities()` (Bundle), puis
`getCarControls()` / `setCarControl(id, value)` pour la clim (voir ci-dessous). Pont téléphone : `hello` renvoie
`platform` (`id`, `level`, `kind`).

## Clim, portes et autres infos du boîtier CAN

Le service lit les valeurs du boîtier CAN par rôle (`door.*`, `hvac.*`, `tpms.*`, `inside.temp`…, noms alignés
sur COVESA VSS quand il existe un équivalent) : page **Voiture**, panneau d'état (porte ouverte, alerte si la
voiture roule porte ouverte), diffusion `org.librehu.action.CAR_DATA`.

Commandes de clim : seulement si le profil de voiture a, dans `link.commands`, des commandes **relevées sur une
capture ou dans la doc du boîtier** (jamais inventées, voir `PORTING.md` de LibreHU-car-profiles). Noms attendus :

| Commande | Effet |
|---|---|
| `hvac.power`, `hvac.ac`, `hvac.auto`, `hvac.recirculation`, `hvac.dual`, `hvac.defrost_front`, `hvac.defrost_rear` | valeur 1 / 0 (`{value}`) |
| `<nom>.toggle` | inverse l'état ; envoyé seulement si l'état actuel est connu |
| `hvac.temp_left`, `hvac.temp_right` | consigne en °C (16 à 30, pas de 0,5) |
| `hvac.fan`, `hvac.seat_heat_left`, `hvac.seat_heat_right` | niveau (0–8, 0–3) |
| `<nom>.up`, `<nom>.down` | un cran ; la suite de crans n'est envoyée que si la valeur actuelle est connue (28 au plus, 150 ms entre deux) |

Sans ces commandes, la page Voiture affiche la clim en lecture seule. Aucun profil de voiture n'en a encore.
