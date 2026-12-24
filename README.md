# LibreHU-service

Service libre de gestion des autoradios Android : MCU, alimentation, puce audio, radio, touches, caméra, boîtier
CAN. Né sur le Jancar / Autochips AC8257 (UJC201), où il vise à remplacer `com.jancar.services` (ivi-services), il
reconnaît maintenant d'autres autoradios (SoC, MCU, port série) et n'active que ce qui marche sur chacun (voir
[Autoradios reconnus](#autoradios-reconnus)). Il expose une API propre aux apps LibreHU (MCU Toolkit, fork
ViPER4Android, radio, caméra…).

État : **premières bases (v0, non testée sur l'appareil)**. Le protocole MCU et le pilote audio sont couverts par
des tests unitaires ; le comportement réel sur l'UJC201 reste à valider.

## Captures d'écran

| | |
|---|---|
| ![Accueil](docs/screenshots/home.png)<br>Accueil | ![Accueil (2)](docs/screenshots/home-2.png)<br>Accueil (2) |
| ![Véhicule](docs/screenshots/vehicle.png)<br>Véhicule | ![Véhicule (2)](docs/screenshots/vehicle-2.png)<br>Véhicule (2) |
| ![Véhicule (3)](docs/screenshots/vehicle-3.png)<br>Véhicule (3) | ![Caméra de recul](docs/screenshots/reverse.png)<br>Caméra de recul |
| ![Caméra de recul (2)](docs/screenshots/reverse-2.png)<br>Caméra de recul (2) | ![Caméra de recul (3)](docs/screenshots/reverse-3.png)<br>Caméra de recul (3) |
| ![Caméra de recul (4)](docs/screenshots/reverse-4.png)<br>Caméra de recul (4) | ![Entrées vidéo](docs/screenshots/video.png)<br>Entrées vidéo |
| ![Entrées vidéo (2)](docs/screenshots/video-2.png)<br>Entrées vidéo (2) | ![OBD](docs/screenshots/obd.png)<br>OBD |
| ![OBD (2)](docs/screenshots/obd-2.png)<br>OBD (2) | ![OBD (3)](docs/screenshots/obd-3.png)<br>OBD (3) |
| ![OBD (4)](docs/screenshots/obd-4.png)<br>OBD (4) | ![Boîtier CAN](docs/screenshots/can.png)<br>Boîtier CAN |
| ![Boîtier CAN (2)](docs/screenshots/can-2.png)<br>Boîtier CAN (2) | ![Audio](docs/screenshots/audio.png)<br>Audio |
| ![Audio (2)](docs/screenshots/audio-2.png)<br>Audio (2) | ![Audio (3)](docs/screenshots/audio-3.png)<br>Audio (3) |
| ![Audio (4)](docs/screenshots/audio-4.png)<br>Audio (4) | ![Bluetooth](docs/screenshots/bluetooth.png)<br>Bluetooth |
| ![Bluetooth (2)](docs/screenshots/bluetooth-2.png)<br>Bluetooth (2) | ![Téléphone](docs/screenshots/phone.png)<br>Téléphone |
| ![Téléphone (2)](docs/screenshots/phone-2.png)<br>Téléphone (2) | ![Android Auto](docs/screenshots/android-auto.png)<br>Android Auto |
| ![Android Auto (2)](docs/screenshots/android-auto-2.png)<br>Android Auto (2) | ![Android Auto (3)](docs/screenshots/android-auto-3.png)<br>Android Auto (3) |
| ![CarPlay](docs/screenshots/carplay.png)<br>CarPlay | ![CarPlay (2)](docs/screenshots/carplay-2.png)<br>CarPlay (2) |
| ![Affichage](docs/screenshots/display.png)<br>Affichage | ![Affichage (2)](docs/screenshots/display-2.png)<br>Affichage (2) |
| ![Dalle tactile](docs/screenshots/touch.png)<br>Dalle tactile | ![Dalle tactile (2)](docs/screenshots/touch-2.png)<br>Dalle tactile (2) |
| ![Lumières](docs/screenshots/lights.png)<br>Lumières | ![Lumières (2)](docs/screenshots/lights-2.png)<br>Lumières (2) |
| ![Système](docs/screenshots/system.png)<br>Système | ![Système (2)](docs/screenshots/system-2.png)<br>Système (2) |
| ![Système (3)](docs/screenshots/system-3.png)<br>Système (3) | ![GPS et heure](docs/screenshots/gps.png)<br>GPS et heure |
| ![Réseau](docs/screenshots/network.png)<br>Réseau | ![Réseau (2)](docs/screenshots/network-2.png)<br>Réseau (2) |
| ![Tweaks](docs/screenshots/tweaks.png)<br>Tweaks | ![Tweaks (2)](docs/screenshots/tweaks-2.png)<br>Tweaks (2) |
| ![Tweaks (3)](docs/screenshots/tweaks-3.png)<br>Tweaks (3) | ![Tweaks (4)](docs/screenshots/tweaks-4.png)<br>Tweaks (4) |
| ![MCU](docs/screenshots/advanced.png)<br>MCU | ![MCU (2)](docs/screenshots/advanced-2.png)<br>MCU (2) |
| ![Outils MCU](docs/screenshots/mcu-tools.png)<br>Outils MCU | ![Outils MCU (2)](docs/screenshots/mcu-tools-2.png)<br>Outils MCU (2) |
| ![Diag audio](docs/screenshots/audio-diag.png)<br>Diag audio | ![Diag audio (2)](docs/screenshots/audio-diag-2.png)<br>Diag audio (2) |
| ![Autochips](docs/screenshots/atc.png)<br>Autochips | ![Autochips (2)](docs/screenshots/atc-2.png)<br>Autochips (2) |
| ![Diagnostic](docs/screenshots/diag.png)<br>Diagnostic | ![Diagnostic (2)](docs/screenshots/diag-2.png)<br>Diagnostic (2) |
| ![Style Modularer Infotainment-Baukasten](docs/screenshots/style-mib.png)<br>Style Modularer Infotainment-Baukasten | ![Style LHU-Link](docs/screenshots/style-lhu-link.png)<br>Style LHU-Link |

Captures sur l'émulateur Android 11 (1280×720, 160 dpi comme l'autoradio), sans autoradio branché : les valeurs du véhicule et de la MCU sont vides. Refaites-les avec l'action **Screenshots** de [LibreHU-OTA-app](https://github.com/LibreHU/LibreHU-OTA-app/tree/main/screenshots). Galerie : [librehu.github.io/screenshots/service.html](https://librehu.github.io/screenshots/service.html).

## Ce qui est implémenté

| Module | Contenu | Où |
|---|---|---|
| Transport MCU | trame `JAC_V1` (`EE FA LEN CMD DATA CS`), ACK `C0`, renvoi 500 ms × 5 pour `1F 08 01 F1 80`, trames longues (CAN, LEN ≥ 0x80) | `core/.../mcu` |
| Véhicule | ACC, frein à main, feux, version MCU (trames MCU) ; marche arrière et clignotants (GPIO 2 / 7 / 6, actifs bas ; clignotants filtrés comme ivi-services, entrée bloquée à 0 sans clignoter = non branchée, désactivables) | `core/.../unit/HeadUnit.kt` |
| Alimentation | `1F 01` au démarrage ; ACC on : démute (MCU `08 00`, GPIO 166, puce), rétroéclairage GPIO 5 après 800 ms, ampli externe `44` ; ACC off : mute, rétroéclairage coupé, `44 00` | idem |
| Horloge | heure Android réglée depuis la RTC de la MCU une fois par démarrage (si `SET_TIME`), puis heure Android envoyée à la MCU chaque minute ; heure GPS périodique (15 min à 12 h, activée par défaut) ; chaque sens activable, synchro manuelle. Voir [docs/gps-time.md](docs/gps-time.md) | `HeadUnit.kt`, `time/TimeController.kt` |
| Audio | pilote **ROHM BD37534** (I2C 6 @0x40) : séquence d'init de Jancar, source Android ou **AUX** (entrée 0, +5 dB ; onglet Audio, API 6, intent `org.librehu.service.AUDIO_SOURCE`) ; carte détectée par le noyau (`jancar_board_id`) et profil d'ivi-services (`BoardProfile.kt`), une puce autre que BD37534 (BU32107, AK7604) n'est pas pilotée ; gain de l'entrée Android réglable, 0 dB par défaut (Jancar : +4 dB A0, +5 dB A1 ; API 9 `get/setAndroidInputGain`, `getBoardInfo`) ; pendant l'AUX, le son d'Android ajouté par l'entrée de mixage de la puce comme le fait ivi-services (mono, niveau suivant le volume, réglable), volume (courbe 0..40) et **volume maximal**, mute doux, graves/médiums/aigus **par pas de 1 dB avec fréquence centrale et largeur (Q) au choix**, balance/fader 4 voies **+ niveau de chaque haut-parleur**, loudness (**fréquence et coupe-aigus**), caisson on/off + niveau, **coupure 55/85/120/160 Hz ou sans filtre, phase 0/180°, sortie filtrée ou copie avant/arrière** (Jancar : 120 Hz fixe), gain d'entrée jusqu'à +20 dB, « tonalité gérée par ViPER4Android » ; API 10 `get/setAudioAdvanced` ; réglages mémorisés ; voir [docs/audio.md](docs/audio.md) | `core/.../audio/Bd37534.kt` |
| Menu son avancé | option de l'onglet Audio, **désactivée par défaut** : les touches de volume (façade, volant, BtnRemap) ouvrent un menu par-dessus les applis qui liste les volumes — autoradio (puce audio), média, appels, sonnerie, notifications, alarme, système (au choix) ; tant qu'il est affiché, ▶▶ / ◀◀ (molette, bouton rotatif) choisissent le volume, les touches de volume le règlent, ▶‖ ferme ; au toucher, une ligne choisit et glisser sur sa barre règle ; fermeture après 2,5 à 10 s, retour au volume de l'autoradio à chaque ouverture (option). API 7 `runKeyAction(name)` : une appli de boutons (BtnRemap) fait passer ses actions par le service (Android Auto, sélecteur EasySource, menu son) | `overlay/SoundOsd.kt`, Audio → Menu son avancé ; Material 3 Expressive (liste segmentée, un curseur par volume) ; un appui ailleurs sur l'écran le ferme |
| Android Auto | pilotage d'[Open Headunit](https://github.com/andreknieriem/headunit-revived) ou de son fork LibreHU (`org.librehu.headunit`) par son interface d'automatisation : état de la session (aussi sur le launcher), ouvrir / chercher le téléphone en USB / déconnecter / relancer le son, **jour / nuit selon les phares**, **ses réglages modifiables depuis LibreHU-service** (fork : sans interrupteur, par signature) ; avec le fork : **infos de la voiture** (frein à main, vitesse, régime, carburant, phares…) envoyées au téléphone, **touches volant** vers Android Auto (Assistant vocal compris), retour à la projection après la caméra de recul, export du journal, **vidéo basse latence** (réglage `debug-video-low-latency` d'Open Headunit). Voir [docs/android-auto.md](docs/android-auto.md) | `projection/AndroidAuto.kt`, onglet Android Auto |
| Téléphone | page Bluetooth → Téléphone et widget : téléphone Bluetooth (nom, batterie en 5 paliers, signal, opérateur) et **iPhone** par l'appli CarPlay LibreHU (nom, modèle, iOS, batterie, charge, **cycles, température, capacités, tension, courant** lus par Lockdown et les diagnostics d'iOS en CarPlay filaire ; en sans fil : nom, modèle, batterie, charge ; dernier relevé gardé) ; **iPhone branché : Bluetooth activé et appairage demandé** ; **pendant CarPlay filaire, mains libres et musique Bluetooth de l'iPhone coupés** (CarPlay a les appels et le son) — voir [docs/phone.md](docs/phone.md) | `phone/PhoneInfo.kt`, `phone/PhoneWidget.kt`, Bluetooth → Téléphone |
| Appels entrants, modem 4G MediaTek | cartes avec SIM : le RIL MediaTek attend une autorisation (`setCallIndication`) avant de faire sonner un appel, que la téléphonie de LineageOS n'envoie pas ; un assistant root (`app_process`, HIDL) l'envoie pour les appels hors IMS. **Expérimental, non testé avec une SIM.** Interrupteur onglet Téléphone (actif par défaut, sans effet sans modem) | `ril/MtkCallHelper.kt`, `ril/MtkIncomingCalls.kt`, [docs/ril-mtk.md](docs/ril-mtk.md) |
| CarPlay | [xcertplay](https://github.com/shilapi/xcertplay) en fork LibreHU (`org.librehu.carplay`) : état de la session (diffusion `org.librehu.carplay.SESSION_STATE`), ouvrir, **jour / nuit selon les phares** envoyé à l'iPhone (`SET_NIGHT_MODE`, permission signature du fork), **ouverture au branchement de l'iPhone** (appareil USB Apple `05ac` : l'appli ne se connecte que son écran ouvert, une fois par branchement, pas pendant une session), **vidéo basse latence** (`vdec-lowlatency` du décodeur MediaTek, Android 9 n'ayant pas la clé officielle ; colonne `carplay_video_low_latency` du fournisseur véhicule) ; l'appli suit aussi le thème et l'accent du launcher. Onglet Projection → CarPlay | `projection/CarPlay.kt`, Projection → CarPlay |
| Tweaks | réglages du noyau façon SmartPack Kernel (root) : par groupe de cœurs, gouverneur (interactive, ondemand, conservative, schedutil, powersave, userspace du noyau stock) et fréquences min / max ; GPU PowerVR gardé sur un palier MediaTek (`/proc/gpufreq`, 390 / 500 / 660 MHz selon la puce, pas de surcadençage) ou automatique ; ordonnanceur d'E/S et lecture anticipée de l'eMMC ; swappiness (zram) ; contrôle de congestion TCP ; températures. Appliqués tout de suite, et au démarrage si demandé, avec protection contre une boucle de redémarrage (90 s) ; retour aux valeurs d'origine. **Accélérer le processeur au toucher** (désactivé par défaut) : dès qu'un doigt touche la dalle (événements bruts `mtk-tpd`), la fréquence minimale de chaque groupe de cœurs passe à sa maximale, puis revient au minimum choisi 1,5 s après le dernier toucher, comme le « input boost » des téléphones, absent du noyau AC8257 ; écritures par un shell root gardé ouvert | `tweaks/Tweaks.kt`, `tweaks/TouchBoost.kt`, Système → Tweaks |
| Microphone | réglages usine de Jancar sans ivi-settings : **gain matériel** 1 / 2 / 3 (`MIC1_HW_GAIN` / `MIC2_HW_GAIN` = 3 / 4 / 5 du HAL audio, réappliqué à chaque démarrage, gardé dans `persist.jancar.mic.hw.gain` avec root) et **ECNR** (annulation d'écho / réduction de bruit, `persist.audiohal.third_ecnr_lib.enable` / `vendor.…`, root) ; « ROM » laisse la valeur en place. Voir `docs/projection_stock.md` du dépôt device. **ECNR WebRTC de LibreHU** (bibliothèque `libEcnrForCustomer.so` de [LibreHU-flashablesZips](https://github.com/LibreHU/LibreHU-flashablesZips/tree/main/native/ecnr-webrtc), posée par la ROM LineageOS LibreHU ou le zip `ecnr-webrtc`) : état détecté (WebRTC / autre bibliothèque / aucune / HAL sans point d'accroche `libecnrhelper.so`), puis annulation d'écho (coupée / AEC3 / AECM), réduction du bruit (5 niveaux), gain automatique, voie du micro (moyenne des deux entrées par défaut ; `persist.vendor.librehu.ecnr.{aec,ns,agc,mic}`, root, relus par la bibliothèque chaque seconde : pris en compte pendant un appel ; réécrits à chaque démarrage) ; aussi dans l'appli téléphone | `Microphone.kt`, onglet Audio |
| Internet du téléphone par le câble | **Android Auto filaire et internet sur le même câble USB** : par le débogage USB du téléphone (en Android Auto, il montre une deuxième interface, adb) ; l'autoradio est l'hôte adb (clé RSA, le téléphone demande une fois « Toujours autoriser »), copie son propre APK sur le téléphone et y lance le relais de gnirehtet en utilisateur shell (`app_process`), puis un VPN de l'autoradio envoie les paquets IPv4 au relais. Sans root sur le téléphone ; option de Système → Réseau, désactivée par défaut ; voir [docs/cable-internet.md](docs/cable-internet.md) | `net/cable/`, `core/.../adb`, `core/.../relay` |
| Paramètres d'Android (ROM LineageOS) | **Entrées LibreHU dans les Paramètres d'Android** : « LibreHU » sur l'accueil (au-dessus de Système), et une entrée dans Affichage (Écran et lumières), Son (Audio de l'autoradio), Appareils connectés (Bluetooth voiture, Android Auto) et Système (Autoradio) ; chacune ouvre la page du service, avec un résumé en direct dans les rubriques (téléphone connecté, liaison MCU, luminosité selon les feux). Android 9 ne les montre que pour une appli système : rien ne change sous la ROM stock ; voir [docs/android-settings.md](docs/android-settings.md) | `systemsettings/`, alias de `MainActivity` |
| Réseau filaire (USB) | onglet Système → Réseau : adaptateurs Ethernet USB et téléphones branchés (puce reconnue, pilote lié ou manquant), interfaces `eth*` / `usb*` (MAC, débit, IPv4 ; **réglages IP** DHCP ou statique (adresse, préfixe, passerelle, DNS) par type d'appareil : tout téléphone Android en partage de connexion USB, tout iPhone, chaque adaptateur par son adresse MAC ; appliqués par le service Ethernet d'Android en root (`net/EthernetHelper.kt`) et réappliqués à chaque branchement ; adresse, passerelle et DNS en cours affichés), réseau Ethernet d'Android et accès Internet ; pilotes du zip flashable **usb-net** (Realtek RTL8152 / RTL8153, partage de connexion USB Android et iPhone, LAN78xx, SMSC, DM9601, SR9700 / SR9800, MCS7830, CH9200, RTL8150, Pegasus, CDC EEM) : état, chargement immédiat, désactivation au démarrage (protection : un redémarrage pendant le chargement les désactive) ; iPhone passé dans sa configuration de partage (ipheth) sur demande ou au branchement (option, désactivée par défaut à cause de CarPlay filaire). Les ASIX AX88179 / AX88772 et les adaptateurs CDC ECM / NCM marchent avec le noyau stock seul. **Filtre d'Android** affiché (`config_ethernet_iface_regex`) : Android 9 ne prend que `eth*` ; le partage de connexion USB d'un téléphone Android s'appelle `usb0` avec le noyau linux-stable 4.9.337 (`eth0` avec le noyau stock et le zip usb-net) : l'interface est marquée « ignorée par Android » avec le zip à flasher, **usb-tethering** (surcouche `(eth|usb)\d+`). Voir `docs/ethernet.md` du dépôt de l'appareil | `net/UsbNet.kt`, `ui/NetworkScreen.kt` |
| Touches, CAN | trames `20`/`30` et `10` relayées brutes aux clients ; envoi CAN (`10`) | API |
| Antenne radio | demandée par l'app radio (API 2 `setRadioAntenna`) : GPIO 110 + MCU `43`, seulement contact mis | `HeadUnit.kt` |
| API | AIDL `ILibreHuService` + `ILibreHuCallback`, broadcasts `org.librehu.action.VEHICLE_STATE` / `ACC` / `REVERSE` / `OBD` / `CAR_DATA` (envoyés sous la permission de signature `org.librehu.permission.VEHICLE` : seules les applis signées avec la clé LibreHU les reçoivent ; plus une copie nominative à chaque appli signée avec la **clé des applis LibreHU 2026**, `NewKeyApps.kt`, ex. LibreHU Dashcam) | `app/src/main/aidl` |
| Accès bas niveau | JNI C : tty brut 115200 8N1, `/dev/gpios_ioctl`, I2C (`I2C_SLAVE_FORCE` + `I2C_RDWR`) | `app/src/main/cpp` |
| Bluetooth | équivalent d'`ivi-btservice` : appels (HFP client), musique (A2DP sink + AVRCP), répertoire et journal (PBAP), appairage, reconnexion du dernier téléphone, sonnerie ; API `ILibreHuBluetooth` (API 3). Voir [docs/bluetooth.md](docs/bluetooth.md) | `app/.../bt`, `core/.../bt` |
| Protocoles MCU | profils JSON importables / exportables (format, ACK, signaux, trames, battement, commandes nommées, câblage de la carte) ; Jancar JAC_V1 intégré, moteur générique pour les autres ; **KSW intégré** (`ksw-px6`, v194 : trames `F2 00`, battement `68 08 00`, heure, contact, marche arrière, frein à main, données voiture `A1` copiées au moteur CAN, commandes dans Outils MCU ; **pas encore essayé sur un autoradio**). Voir [docs/mcu-profiles.md](docs/mcu-profiles.md) | `core/.../mcu/McuProfile.kt`, `mcu/ProfileStore.kt` |
| Appli téléphone | **LibreHU-bridge** : réglages de l'autoradio et de toutes les applis LibreHU (launcher, FM, téléphone, widgets, touches, sources, Disc, LibreHU Apps, Helper, ViPER de A à Z, CarPlay) depuis le téléphone (pages décrites par le service : pas de mise à jour du téléphone pour un nouveau réglage), OBD / batterie / touches, applis de l'autoradio (liste, lancement), redémarrage (normal, recovery, fastboot), températures, GPS (satellites, fix), fichiers (envoi, réception), journaux, réglages Android, **écran de l'autoradio sur le téléphone, avec le tactile** (pour le passager : root, Wi-Fi ; H.264 matériel, méthode de [scrcpy](https://github.com/Genymobile/scrcpy), Apache 2.0), en Wi-Fi (TCP 47800) ou Bluetooth (RFCOMM) ; liaison chiffrée (ECDH + ECDSA P-256, HKDF, AES-256-GCM), association par **QR code** (empreinte + jeton à usage unique) ou confirmation Bluetooth sur l'autoradio — voir [docs/bridge.md](docs/bridge.md) | `bridge/`, `screen/`, `core/.../bridge`, Bluetooth → Téléphone |
| Fluidité des applis | **compilation native (AOT) des applis LibreHU** et des forks (`cmd package compile -m speed`, root), une fois par version, au démarrage et à chaque installation / mise à jour : Android 9 les laisse sinon sans code natif (installées en `speed-profile` = `verify` sans profil, compilation de fond seulement inactif et en charge, quasi jamais sur un autoradio), d'où les lenteurs à l'ouverture et au défilement ; interrupteur et « Tout compiler maintenant » dans Avancé → Tweaks | `perf/AppCompiler.kt` |
| OBD-II | ELM327 en Bluetooth ou USB (l'adaptateur USB tenu par une autre appli, comme le récepteur TPMS du launcher, n'est plus pris de force ; en choix automatique, un adaptateur qui ne répond pas comme un ELM327 est sauté) : valeurs moteur, codes défaut ; **batterie** (charge estimée moteur arrêté, en charge / pas de charge / surtension moteur tournant, alarmes avec seuils et son, API 8 `getObdBattery`) ; **valeurs constructeur** (Renault…) depuis des fichiers de calculateur ddt4all, la **base complète `ecu.zip` de ddt4all** (choix de la voiture dans sa liste, identification des calculateurs sur la voiture) ou des fichiers voiture LibreHU importables / exportables, en lecture seule (services 21 / 22) ; widgets pour le launcher (valeurs, compteurs analogiques, combiné numérique) ; API 4, API 8 `getObdCarValues` (écran OBD plein écran du launcher). **Son moteur simulé** façon Potenza Drive (synthèse selon régime et accélérateur, 4 moteurs, turbo, pétarades, désactivé par défaut). Voir [docs/obd.md](docs/obd.md) | `core/.../obd`, `app/.../obd` |
| Affichage | mode sombre d'Android et luminosité selon les feux (liaison MCU, ou ivi-services tant qu'il tient la MCU) ; une luminosité réglée à la main (panneau, réglages d'Android, touches, launcher) devient la valeur jour ou nuit en cours, gardée après un redémarrage ; **image de la dalle** par le moteur de qualité d'image de MediaTek, comme l'appli `com.jancar.tftdisplay` de Jancar (luminosité de l'image, contraste, teinte, saturation, netteté, tons peau / herbe / ciel ; root, remise au démarrage, bouton MiraVision) — voir [docs/panel-picture.md](docs/panel-picture.md) | `display/DisplayController.kt`, `display/PanelPicture.kt` |
| Dalle tactile | calibration 5 points (matrice du pilote Goodix, essai 20 s avec retour automatique, réappliquée au démarrage) ; sans ivi-services, la calibration d'usine Jancar (`pointercal[-LxH].xml`) est réappliquée au démarrage (sinon tactile décalé, comme dans TWRP) ; touches de façade sérigraphiées hors écran = zones de la dalle, actions appui court / long / répétition, mapping d'usine (`touch_key.xml`), menu power / tiroir / verrouillage du launcher, luminosité ± (root). Voir [docs/touch.md](docs/touch.md) | `core/.../touch`, `app/.../touch` |
| Watchdog MCU | PC_READY renvoyé jusqu'à la réponse du MCU (toutes les 4 s) et au réveil de veille (le MCU coupe le SoC après 10 s sans) ; trame de désarmement `1F 05` (réglable, fichier `librehu-service.conf`) ; notification au démarrage ; redémarrage via le MCU (`0E`, API 5) | `HeadUnit.kt`, `config/ServiceConfig.kt` |
| Service toujours actif | service de premier plan relancé par Android ; en appli système (ROM LineageOS) `android:persistent` (priorité persistante, pas de « Forcer l'arrêt ») ; avec root, **garde hors de l'appli** qui le relance en 3 s après tout arrêt forcé (QuickBoot d'Autochips, Paramètres, nettoyeurs de RAM) et le tient hors de portée du tueur de mémoire (`oom_score_adj` -800) ; avec Magisk / KernelSU, script de démarrage `/data/adb/service.d` qui le lance même après un arrêt forcé ; interrupteur dans Système. Voir [docs/power.md](docs/power.md#service-toujours-actif-0811-powerkeepalivekt) | `power/Keepalive.kt` |
| Service figé (watchdog) | le fil de l'autoradio (volume, feux → mode sombre, touches de façade et du volant), les fils de la MCU, le fil principal et celui du boîtier CAN battent ; l'un d'eux muet **60 s** de temps éveillé (la veille ne compte pas), ou un fil de la MCU terminé : piles de tous les fils dans logcat (`LibreHU-Watchdog`) et dans le journal de veille, puis le service s'arrête et Android le relance (3 fois en 10 min au plus), avec une notification. Le blocage signalé le 10/11/2026 (v151 à v196, lien du boîtier CAN) est corrigé à la source (v197) ; audit de tout ce qui pouvait encore bloquer (v198) : [docs/diagnostics.md](docs/diagnostics.md) | `power/LinkWatchdog.kt`, `core/.../unit/Watchdog.kt` |
| Diagnostic | journal du service dans un fichier (gardé après un redémarrage), erreurs des tâches et des fils écrites au lieu d'être perdues ; lu sans root par le rapport de [LibreHU Helper](https://github.com/LibreHU/LibreHU-helper-app) (section LibreHU-service : état, pile de chaque fil, journaux, trames MCU, export CAN) ou par `adb shell content read --uri content://org.librehu.service.diagnostics/report`. Voir [docs/diagnostics.md](docs/diagnostics.md) | `diag/`, `core/.../unit/LoggedExecutor.kt` |
| Indicateurs de volume et de luminosité | panneaux façon Android par-dessus les applis : volume de la puce (remplace la barre d'ivi-services) et luminosité d'Android (touches, centre de contrôle, applis ; pas les changements automatiques des feux). Chacun activable, style vertical / horizontal, bord, place le long du bord, distance, 5 tailles, opacité, durée, valeur affichée, réglage au toucher ; couleurs du launcher | `overlay/LevelOverlay.kt`, onglets Audio et Affichage ; Material 3 Expressive : curseurs M3E, les 5 tailles du réglage sont les tailles officielles XS à XL ; un appui ailleurs sur l'écran ferme le panneau, et l'appli dessous reçoit quand même cet appui |
| CAN | messages du boîtier reconstitués, **types de boîtiers décrits en données** (moteur 2.6 : profil générique de chaque type, trame, somme, accusé ; intégrés Hiworld `5A A5` / `AA 55`, Raise `2E` et `FD`, donc aussi Simple, Oudi, Binary, Luzheng, Daojun, BSJ… ; un nouveau boîtier arrive par le paquet `boxes`, sans nouveau service ; moteur 2.7 : trames sans CMD, LEN, en-tête ou somme, avec une fin, et trame d'envoi à part, pour CYT (BYD, Ford), Simple Audi, Besturn X80, Haima S5 ; moteur 2.8 : touches `event_value` / `pressed_for`, pour la MCU KSW ; moteur 2.9 : `repeat`, touche tenue et molette du commodo des boîtiers Raise, proposé par TalikTheVampire), par commande avec octets modifiés, export texte ; **profils de voiture** sélectionnables / importables (JSON, syntaxe des signaux de CliOS), **aucun intégré depuis la v184** (seulement un profil générique par type de boîtier, en repli) : voiture au choix (type de voiture envoyé au boîtier), **522 profils, 6 416 voitures** publiés, chaque modèle de voiture du catalogue Car Info (11 faits à la main : Hiworld Renault / Dacia / Nissan, Hyundai / Kia, Toyota, Honda, VW / Skoda, Raise VW et PSA, BMW à écran KSW (v194) ; 511 générés depuis l'appli Car Info d'origine pour 111 marques, jamais essayés sur une voiture ; 95 modèles sans décodeur dans Car Info prennent celui de la même marque et du même boîtier, « (guessed) » ; chiffres à jour sur la page d'accueil du site) ; **moteur des données voiture 2.9.0** (versionné en SemVer, `"engine"` dans chaque profil) : rôles communs alignés sur COVESA VSS 4.2, messages multiplexés, conditions, formules, `extends`, retouches par voiture, trame du boîtier décrite dans le profil, messages construits et commandes, plusieurs sources de touches, auto-tests, schéma JSON ; **boîtier CAN et sonde OBD réunis** par rôle (boîtier d'abord), chacun sur son port sans se le disputer (un propriétaire par adaptateur, jamais pris de force à une autre appli comme le TPMS du launcher), valeurs combinées diffusées aux autres applis (`org.librehu.action.CAR_DATA`) ; **liaison avec le boîtier** : MCU (par défaut), adaptateur USB-série, Bluetooth, port série (root) ; **paquets par marque** depuis [LibreHU-car-profiles](https://github.com/LibreHU/LibreHU-car-profiles), téléchargés par le service lui-même (onglet CAN, carte « Profils voiture à télécharger ») ou par LibreHU Apps (onglet Voitures), le paquet de la voiture choisie téléchargé seul s'il manque ; `librehu-car-tool.jar` pour vérifier une fiche sur un ordinateur ; **dialogue avec le boîtier** comme son appli d'origine (accusé de chaque message, type de voiture `0x24` de la Clio 3 toutes les 30 s ; sans eux un boîtier Hiworld n'envoie pas les touches du volant), décrit dans le profil (`link`), et recopié pour TWRP (`/sdcard/TWRP/ujc201_can.conf`, lu par son `touchfix` : même boîtier quelle que soit sa famille, mêmes touches, action de chaque touche dans TWRP d'après son nom ; carte **TWRP** de l'onglet CAN) ; chaque appui d'une touche au volant est journalisé (`LibreHU-CAN` : code, nom, action ou appli qui la prend). Voir [docs/can-vehicles.md](docs/can-vehicles.md) | `core/.../can`, `can/CanVehicleStore.kt`, onglet CAN |
| Outils MCU | repris de [MCU-tools-app](https://github.com/LibreHU/MCU-tools-app) : état du MCU (version, ACC, frein, feux, mute, antenne, date / heure, dernière touche, compteurs), commandes (mute, antenne, REM, PWM, LED de façade, seuils batterie, heure, apprentissage des touches, vitesse du boîtier CAN), simulation de trames MCU dans le vrai décodeur (rien n'est écrit sur le port) ; trafic décodé, `80` bloquée, `01` / `0E` / `F1` confirmées, export du journal, board id et puce audio | `core/.../mcu/JacDebug.kt`, `ui/McuToolsScreen.kt` |
| Touches du volant (CAN) | touches relayées par le boîtier Hiworld (`0x11`) transformées en actions (volume, piste, sourdine, appli…) comme les touches de façade ; actives par défaut quand ivi-services est désactivé ; code de la dernière touche affiché pour trouver les boutons inconnus, et bouton **Apprendre un bouton** (appuyer sur la touche ouvre l'éditeur de son action ; proposé par TalikTheVampire, v237) ; touche tenue et molette des boîtiers Raise (`repeat`, moteur 2.9) ; les boutons réglés dans LibreHU BtnRemap lui sont laissés (diffusion `org.librehu.service.CLAIM_KEYS`, une seule action par appui). Voir [docs/can-vehicles.md](docs/can-vehicles.md#touches-du-volant) | `core/.../can/HiworldWheelKeys.kt`, `can/CanWheelKeys.kt`, onglet CAN |
| Contrôle d'accès | façon SuperSU : applis `org.librehu.*` et système autorisées d'office, les autres sur notification Autoriser / Refuser ; liste dans Avancé → Diagnostic → Accès au service | `ServiceAccess.kt` |
| Arrêt sécurisé | sourdine, pause des lecteurs, écriture des données (`sync`), écran noir « vous pouvez couper le contact » ; le SoC reste allumé, « Reprendre » relance tout (bouton dans la carte Watchdog, intent `org.librehu.service.SAFE_SHUTDOWN`) | `power/SafeShutdownActivity.kt`, `LibreHuService.kt` |
| Diagnostic audio | onglet Diag audio : vu-mètres (sortie Android crête / RMS par le `Visualizer`, haut-parleurs et caisson estimés : la puce ne se relit pas), test son par haut-parleur (1 kHz, 50 Hz caisson), volumes des flux Android, lecteurs actifs, registres écrits dans le BD37534 | `ui/AudioDiagScreen.kt` |
| GPS | réinitialisation (démarrage à froid : `delete_aiding_data`, injection heure / XTRA) et redémarrage du démon GNSS MediaTek (root) ; alerte « satellites à 0 dB = aucun signal » | `time/TimeController.kt`, onglet GPS et heure |
| Nom de la voiture | un nom pour le Bluetooth (ce que voit le téléphone), le nom d'appareil Android et le nom d'hôte réseau (root), le point d'accès Wi-Fi (root, `softap.conf`, pris en compte au prochain démarrage) et le nom **Wi-Fi Direct** (`wifi_p2p_device_name`, Android Auto / CarPlay sans fil) ; Véhicule → Nom de la voiture | `car/CarName.kt` |
| Fiche du véhicule | marque, modèle, année, couleur, plaque, énergie, côté conducteur, et ce que voit le téléphone (nom et MAC Bluetooth, MAC Wi-Fi, SSID du point d'accès, nom Wi-Fi Direct ; MAC lues une fois en root, Android les cachant aux applis). Partagée avec les applis signées avec la clé LibreHU par `content://org.librehu.service.vehicle/info` (permission signature `org.librehu.permission.VEHICLE`, lecture et écriture) : premier démarrage et écran SOS du launcher, Open Headunit LibreHU, CarPlay LibreHU | `car/VehicleInfo.kt`, `car/VehicleProvider.kt`, Véhicule |
| Caméra de recul | à la marche arrière (MCU / GPIO 2, après l'option « inverser »), deux modes. **Vue LibreHU** (par défaut) : la caméra arrière en Camera2 dans une fenêtre par-dessus tout, sans ivi-services ni DVR (**format de la caméra** lisible : CVBS analogique PAL / NTSC, AHD 720p ou 1080p à 25 ou 30 i/s, écrit dans la metazone comme Jancar ; choix de la caméra avec son rôle — 3 CVBS, 2 AHD, 10 AHD en mode DVR, 8 AHD puce 9963, avant, 360 — et en automatique la règle de Jancar selon le format ; miroir, retournement, rotation, zoom, décalage, remplissage), lignes de guidage en perspective réglables (repères rouge / orange / jaune / vert) et trajectoire selon l'angle du volant de la box CAN, radars de la box CAN (0x41) dessinés avec bips de plus en plus rapides, son à l'engagement (bip, double bip, carillon ou fichier), musique baissée ou en pause, détection de mouvement et « approche » expérimentale, aperçu dans un quart d'écran pour régler, arrêt du DVR (root), **caméra USB (UVC)** lue directement en V4L2, **plusieurs caméras** (jusqu'à 3 de plus : une à la fois au toucher, côte à côte ou incrustées) ; l'image est dessinée dans une **SurfaceView** (rendu GLES 2 sur son propre fil, couche à part composée par SurfaceFlinger) et non une TextureView : la fenêtre des lignes n'est plus recomposée à chaque image de la caméra — voir [docs/reverse-view.md](docs/reverse-view.md). **Appli** : ouverture de l'appli choisie (automatique selon le type de caméra de la ROM, `Settings.Global avm_hd2cam` : 1 → `com.baony.avm360`, mise en vue arrière par son broadcast `Voice_Reverse_State` ; sinon `com.jancar.hd2cam`, dont la vue de recul dépend d'ivi-services), fermeture (root) / accueil / rien au retrait. Broadcasts `android.backcar.action.STARTED` / `FINISH` comme ivi-services, délai réglable | `car/ReverseCamera.kt`, `car/ReverseView.kt`, Véhicule → Recul |
| Entrées CVBS / sorties | **CVBS IN 1 / 2** (vidéo seule) sans l'appli AV de Jancar : commutateur vidéo du décodeur CVBS (GPIO 167 / 165, positions de Jancar : AV, caméra avant, caméra arrière) puis caméra 3 en plein écran, entrée « CVBS IN » du tiroir, test des quatre positions pour savoir quelle RCA est où, vidéo seulement frein à main serré, caméra rendue à la vue de recul en marche arrière ; la vue de recul CVBS commute d'abord sur l'entrée de la caméra arrière ; **applis caméra** : caméras masquées ou orientation imposée (avant / arrière / externe) pour l'appli Caméra, caméras mortes trouvées en les ouvrant, « arrière = caméra de la vue arrière » (propriétés `persist.librehu.camera.*` du patch `cameraserver` des ROM LibreHU, `cameraserver` redémarré) ; **VIDEO OUT** : puce d'affichage USB MacroSilicon pilotée par l'appli Jancar `com.jancar.usbdisplay` (capture d'écran envoyée en USB) — détection de la puce, interrupteur `key_rear_display` (root), ses réglages PAL / NTSC ; **AUDIO OUT** expliqué — voir [docs/video.md](docs/video.md) | `car/CvbsInput.kt`, `car/CvbsActivity.kt`, `car/CameraApps.kt`, Véhicule → Vidéo |
| Autochips (ATC) | sans ATC Settings, par un assistant root (`app_process` sur l'APK, appels à `autochips.jar`) : mode du port USB hôte / périphérique (fichier `data_role` de `dual_role_usb` comme Jancar, + metazone 65616 pour le démarrage, adb en mode périphérique), **transfert de fichiers avec un ordinateur (MTP), désactivé par défaut** (activé : serveur MTP démarré à chaque branchement, la ROM Jancar ne le fait pas), réglages du recul rapide de l'ARM2 (source CVBS / AHD / 360, mode des caméras, miroir, recadrage, netteté, tramage, 360 rapide, écran arrière) puis envoi à l'ARM2 (`BackCar.updateArm2MdpSetting`). **Passation de l'ARM2 à Android au démarrage** et après une vraie veille (`BackCar.sendReadyToArm2`, ce que faisait `com.jancar.hd2cam` ; sans elle, la vidéo décodée par le matériel est verte), pas pendant une marche arrière, root, versionCode 134 et plus (rapport, correctifs — vieux `su` d'Android, `Looper` pour `BackCar` — et essai de Reo Au In). Logo de démarrage depuis une image (copie de la partition logo d'abord), boutons Engineer Mode / ATC Settings / ATCLogger / YGPS — voir [docs/atc.md](docs/atc.md) | `atc/AtcHelper.kt`, `atc/AtcTools.kt`, Avancé → Autochips |
| Compteur de démarrages | Jancar UJC201 et JCAC10003 seulement (grisé sur les autres autoradios) : valeur du compteur du chargeur de démarrage et remise à 0 après chaque démarrage, comme l'Android de Jancar ; sans elle, le sixième démarrage cherche une mise à jour (UJC201) ou ouvre le recovery (JCAC10003) | `atc/BootCounterReset.kt`, `core/.../unit/BootCounter.kt`, onglet ATC, [docs/atc.md](docs/atc.md) |
| Logo de démarrage et infos écran | onglet ATC : logo écrit à la taille et dans le sens de la dalle que dessine le chargeur de démarrage (MetaZone), refusé si l'en-tête de la partition logo ne correspond pas à la dalle, partition copiée avant ; dalle (MIPI / LVDS, taille, bits), mode du noyau, rotations, en-tête du logo | `atc/AtcTools.kt`, `core/.../unit/LogoPartition.kt`, [docs/atc.md](docs/atc.md) |
| Panneaux sur l'écran verrouillé | volume, luminosité, menu son, voyants du véhicule et vue de recul restent visibles par-dessus l'écran verrouillé et l'économiseur d'écran, par un service d'accessibilité qui ne lit rien ; option active par défaut, activée toute seule sur la ROM LibreHU ou avec root. Voir [docs/permissions.md](docs/permissions.md#panneaux-par-dessus-lécran-verrouillé) | `overlay/PanelLayer.kt`, Affichage |
| Voyants à l'écran | désactivé par défaut : court indicateur par-dessus les applis quand les feux, la marche arrière ou le frein à main changent, et tant que les clignotants clignotent (chaque voyant activable, en haut ou en bas, durée) | `overlay/StatusOsd.kt`, Écran ; Material 3 Expressive ; un appui sur l'écran le ferme, sauf l'alerte « porte ouverte en roulant », qui reste sa durée |
| Widgets Android Auto et CarPlay | icône à l'accent du launcher, état de la session (en attente d'un téléphone, connexion, connecté, à l'écran, échec), **Ouvrir** / **Afficher** (retour à la projection) et, pour Android Auto pendant une session, **Déconnecter** ; mis à jour à chaque rapport de session ; appli absente = sa page dans le service | `projection/ProjectionWidgets.kt` |
| Widget vue arrière | **caméra en direct** : avec LibreHU Launcher, vrai flux à pleine cadence (le launcher pose sa vue sur le widget et le service y fait dessiner la caméra, `RearPreviewService`) ; avec un autre launcher, quelques images par seconde (réglable, tant que l'écran est allumé), un toucher ouvre la vue de recul LibreHU en plein écran (sans son ni musique baissée) ou la ferme — voir [docs/reverse-view.md](docs/reverse-view.md) | `car/ReverseWidget.kt`, `car/ReverseWidgetLive.kt`, `car/RearPreviewService.kt`, Véhicule → Recul |
| LED de façade | couleur et mode des LED des boutons par la MCU (`0F 04` : fixe, cycle, cycle avec les feux) et **clignotement à chaque nouvelle notification** : **sources au choix** (notifications de l'autoradio, notifications du téléphone Android Auto (expérimental, réglage « Notifications du téléphone vers LibreHU » d'Open Headunit LibreHU), appels de l'iPhone CarPlay), **LED au choix** (selon le type de façade, couleur RGB `0F 04`, sortie blanche 1 `0F 02`, 2 `0F 03`, les deux, toutes), un clignotement au plus toutes les 10 s ; en couleur, la couleur choisie la nuit et le cycle de couleurs le jour (le firmware n'allume une couleur fixe qu'avec les feux) ; accès aux notifications accordable en root ; diffusion `org.librehu.action.PROJECTION_NOTIFICATION` (`source`, `kind`, permission de signature VEHICLE, sans le contenu) | `car/FrontLed.kt`, `car/NotificationBlinkService.kt`, `car/ProjectionNotifications.kt`, Écran → Lumières |
| Rétroéclairage des boutons | façades à LED **blanches** : les deux sorties de luminosité PWM de la MCU (`0F 02`, `0F 03`, 5..100 %, d'après l'analyse de son firmware) prennent une luminosité feux éteints (100 % par défaut) et une feux allumés (35 %) à chaque changement des feux ; **seulement si « Blanc » est choisi après le test** (l'appli d'écran de Jancar envoie AVDD / VCOM de la dalle sur ces mêmes sorties : rien n'y est envoyé tant que ce n'est pas confirmé). Réglages appliqués tout de suite pour voir quelle sortie éclaire quoi ; seule une valeur nouvelle est envoyée (la MCU l'écrit dans sa flash) | `car/FrontLed.kt`, Lumières → Rétroéclairage des boutons |
| Root | état du root et gestionnaire détecté (Magisk, KernelSU, **KernelSU Next**, APatch, SuperSU) ; un refus est revérifié après 30 s (KernelSU autorise depuis son gestionnaire, sans fenêtre) ; vieux `su` d'Android de certaines ROM (`su UID COMMANDE`, sans `-c` : « invalid uid/gid ») pris en charge par une relance en `su 0 sh -c` (correctif de Reo Au In, versionCode 134) ; Système → Root | `root/RootShell.kt` |
| Contact coupé, veille | délai avant coupure réglable (0..10 s : le + après-contact chute au démarrage du moteur, écran / son / ampli gardés) ; puis au choix écran éteint seulement, **veille** (médias en pause, accueil, mode avion et GPS coupés, `sync`, minuterie MCU `F1` par tranches de 7 h jusqu'à 14 jours, Android en veille ; réveil : PC_READY, écran, radios, reprise de la lecture) ou **extinction** (`F1 0`) ; **journal de veille** persistant (chaque étape minutée depuis la coupure du contact, wakelocks, `dmesg`, journal noyau précédent) et **test de suspension** contact mis. Voir [docs/power.md](docs/power.md) | `core/.../unit/HeadUnit.kt`, `power/Standby.kt`, Système |
| Données des applis | au démarrage du service (root) : dossiers de données restés à un ancien UID après un reflash ou une réinstallation (l'appli plantait à chaque démarrage : ViPER4Android au boot, donc sans effets) rendus à l'UID de l'appli (cache : groupe cache, comme installd), étiquettes SELinux restaurées, `BOOT_COMPLETED` renvoyé à l'appli réparée ; bouton dans Système | `power/AppDataRepair.kt`, Système → Données des applis |
| Sauvegarde et migration | réglages de **toutes les applis LibreHU** installées (et ViPER4Android, Open Headunit, CarPlay, MCU Toolkit, versions d'origine comprises) dans une archive `.tar` de `Download/LibreHU` : `shared_prefs`, `files`, `databases` (stockage normal et « device protected »), `Android/data/<paquet>/files`, préréglages ViPER, et un manifeste (appareil, versions) ; sans caches ni code (root). Import : applis de l'archive cochées (celles absentes ici grisées), chacune arrêtée, dossiers remplacés, rendus à son UID sur cet appareil et réétiquetés (`restorecon`) ; LibreHU-service en dernier, par un shell root détaché qui l'arrête, le restaure et le relance. Une archive qui contient autre chose que des fichiers et dossiers ordinaires à chemin relatif (chemin absolu, `..`, lien, périphérique) est refusée avant toute extraction : root ne doit pas écrire hors de son dossier ; l'export copie donc la cible des liens, pas les liens | `backup/ConfigBackup.kt`, Système → Sauvegarde et migration |
| Démarrage des applis | applis LibreHU lancées au démarrage d'Android (récepteurs `BOOT_COMPLETED`) activables une à une (root, `pm enable/disable`) ; **démarrage anticipé de ViPER4Android** : `BOOT_COMPLETED` est une diffusion en série qu'un récepteur Jancar lent peut bloquer une minute, le service (lancé dès `LOCKED_BOOT_COMPLETED`) envoie donc `BOOT_COMPLETED` au récepteur de ViPER dès `USER_UNLOCKED` (root), les effets arrivent avec le son ; Système, carte Démarrage | `power/BootApps.kt`, `power/EarlyStart.kt` |
| Autorisations | superposition, position (et position en permanence, Android 10+), appareils à proximité Bluetooth (Android 12+) et Wi-Fi (Android 13+), contacts et appels, notifications (Android 13+), écriture des réglages système : **la ROM LineageOS LibreHU les accorde toutes au démarrage** (rien n'est demandé) ; ailleurs, avec root, le service se les accorde au démarrage (`pm grant`, `appops`) ; sinon une notification ouvre l'appli, qui les demande (boîte de dialogue, ou page des Réglages pour les autorisations spéciales) et les liste sur l'accueil et dans la configuration rapide avec la raison et un bouton « Autoriser » ; refusée pour de bon : page de l'appli dans les Réglages. [docs/permissions.md](docs/permissions.md) | `perm/Permissions.kt`, `ui/PermissionsCard.kt` |
| Interface | **Material 3 Expressive** (Material 3 1.5.0) : rubriques à gauche, page à droite comme les Paramètres d'Android 16, couleurs du fond d'écran (Android 12+) sinon palette de base, police Google Sans Flex (OFL), textes agrandis pour la voiture (corps 24 sp, rien sous 20 sp, cibles de 76 dp) ; **configuration rapide** à la première ouverture (autoradio reconnu, son avec ViPER4Android en premier, mode simple ou avancé), relançable depuis Système ; **mode simple** (pages courantes) ou **avancé** (tout) ; **recherche** des menus et réglages (ceux décrits à l'appli téléphone), réglages changés dans les résultats ; pages **Plateforme** (autoradio reconnu, capacités, choix manuel) et **Voiture** (portes, clim, pneus) ; mode nuit suivi (feux ou launcher). Les styles du launcher (usine, LHU-Link) ne s'appliquent plus qu'aux widgets | `MainActivity`, `ui/Shell.kt`, `ui/Setup.kt`, `ui/` |

Ce qui manque encore (sources radio / AV de la puce audio, entrées vidéo…) : voir le tableau ci-dessous. Pas encore fait non plus : couche
de compatibilité `com.jancar.services.*`.

## Autoradios reconnus

Ce que LibreHU a pu décoder, d'après le firmware des fabricants analysé hors ligne et des projets publics (détail du
format et de l'ordre de choix : [docs/platforms.md](docs/platforms.md)). Seul le Jancar UJC201 est testé ; les
autres profils sont **expérimentaux** : la liaison MCU ne démarre qu'après accord de l'utilisateur (page
Plateforme), et en mode « écoute » le port n'est que lu, sur demande.

| Profil | Autoradio | SoC | MCU, port, trames | LibreHU | Sources |
|---|---|---|---|---|---|
| `jancar-ujc201` | Jancar UJC201 | Autochips AC8257 | HK32C030 (JAC_V1), `/dev/ttyS1` 115200, trames `EE FA` | **piloté, testé** à chaque version ; déclaré par les ROM LibreHU (`ro.librehu.platform`) | autoradio du projet, ivi-services |
| `fyt-unisoc` | FYT / Joying (aussi Mekede / DUDU 7870) | Unisoc UIS7862, UIS8581A, UIS7870 | `/dev/ttyS2`, 115200 ou 38400 (`ro.fyt.mcu_type`, sinon par écoute), trames `88 55` | expérimental : remplace `com.syu.ms` (à désactiver d'abord) | firmwares 7862 / 9863 / 7870, `com.syu.ms` décompilé |
| `qf-unisoc` | QF / Qianfeng (Roco K706…) | Unisoc UIS7862 | port selon `ro.qf.platform` (`/dev/ttyS0`, `/dev/ttyS2`, `/dev/ttyHS3`, `/dev/ttySPRD0`), trames `FF FE FD`, ACK de chaque message | expérimental : remplace `com.qf.framework` | `QF_Framework.apk` décompilé, [mason-coks/qf-headunit-notes](https://github.com/mason-coks/qf-headunit-notes) |
| `ksw-px6` | KSW / Witstek (écrans Android BMW, Mercedes-Benz…) | Rockchip PX6 | `/dev/ttyS3` 115200, trames `F2 00` (API KSW v2.12) | expérimental : remplace `com.wits.pms` | API KSW v2.12 (VincentZ4), KswCarProject |
| `ksw-qualcomm` | KSW M600 et autres | Qualcomm (bengal, MSM8937, MSM8953) | `/dev/ttyHS1`, `/dev/ttyMSM1` ou `/dev/ttyHSL1`, trames `F2 00` | expérimental | kamilbrk/headunits, KswCarProject |
| `ts-junsun` | Junsun « TS » (FF5000…) | Autochips AC8227L / AC8257 | `/dev/ttyMT2` (`/dev/ttyMT0` sur FF5000) 38400, trames `23 CMD LEN … XOR` | **écoute seulement** : bits contact / recul inconnus, `com.ts.MainUI` garde le port | [iscle/MainUI](https://github.com/iscle/MainUI) (réécriture de `libts70xhw.so`) |
| `xy-ac8227l` | XY Auto (9211A…) | Autochips AC8227L | MCU classe STM32F030, `/dev/ttyMT2` 115200, trames `5A A5 LEN … CHK` | **écoute seulement** : le service MCU du fabricant tourne dans `system_server` | firmware 9211A (`mediatek-services.vdex`) |
| `xy-ac8257` | XY Auto (YT7260B, YT5760D…) | Autochips AC8257 / AC8259 | `/dev/ttyS2` 115200, trames `5A A5` | écoute seulement | firmwares YT7260B et YT5760D |
| `xy-sm4250` | XY Auto | Qualcomm SM4250 | `/dev/ttyHS1` 115200, trames `5A A5` | écoute seulement | firmware SM4250 (`services.jar`) |
| `generic` | tout autre autoradio Android | — | port de la MCU jamais ouvert | volume, luminosité, caméra USB, boîtiers CAN par adaptateur | — |

Les firmwares ne sont ni publiés ni téléchargés par le service ; seules les informations de protocole sont reprises.
Un autoradio absent de la liste : page Plateforme, « Exporter l'empreinte » (propriétés de modèle, sans numéro de
série ni adresse), puis écrire un profil et l'importer.

## Cartes prises en charge

Toutes les unités UJC201 ont le même SoC (Autochips AC8257), la même MCU (`/dev/ttyS1`, 115200 bauds) et les mêmes
GPIO de base (ACC 134, rétroéclairage 5, sourdine ampli 166, clignotants 7 / 6, antenne 110, reset radio 112). Ce qui
change d'une carte à l'autre, c'est **le processeur de son** et son câblage. Le service lit l'identifiant de la carte
dans le nœud du noyau `/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_id` (noyaux LibreHU
`stable-4.9.337` et `rc-4.19.325`, comme le noyau d'origine) et applique la même règle qu'ivi-services de Jancar
(`Platform.identifyBoardTypeAC8257`) : les deux premiers caractères donnent la famille (A0, A1, B0, C0, C1, D0), le
4e le processeur de son, le 5e la puce radio (`T` ou `W` ; sinon la radio FM du SoC). Identifiant illisible ou noyau
sans ce nœud : profil A0_AN, comme avant.

| Identifiant (règle d'ivi-services) | Plateforme Jancar | Processeur de son | Bus I2C | Reset | Entrées (Android / radio / AUX) | Gains Jancar (Android / radio / AUX) | Base caisson | Section `ivi-config.ini` | LibreHU |
|---|---|---|---|---|---|---|---|---|---|
| A0, B0, C0, C1, autre + 4e = `A` (ex. `A0_AN`) | `Platform_AutoChips_8257_37534` | ROHM BD37534 (analogique) | i2c-6, 0x40 | GPIO 168 | 11 / 3 / 0 | +4 / +2 / +5 dB | -10 dB | `Audio_A0_AN` | **piloté** (testé sur A0_AN) |
| A1 + `A` (ex. `A1_AN`) | `Platform_AutoChips_8257A1_37534` | ROHM BD37534 | i2c-6, 0x40 | GPIO 168 | 11 / 3 / 0 | +5 / +13 / +5 dB | -5 dB | `Audio_A1` | **piloté** (testé sur A1_AN) |
| A1 + `B` | aucune | — | — | — | — | — | — | — | non piloté (Jancar non plus) |
| A1 + autre | `Platform_AutoChips_8257A1_Ak7604` | AKM AK7604 (DSP programmable, programme de Jancar) | i2c-5, 0x18 | GPIO 14 | I2S / 6 / 1 | +3 / +4 / -2 dB | — | `Audio_A1` | pilote **expérimental**, éteint par défaut, pas testé |
| D0 + `A` | `Platform_Ac8257D_37534` | ROHM BD37534 | i2c-6, 0x40 | GPIO 168 | 11 / 3 / 0 | +4 / +2 / +5 dB | -10 dB | `Audio_A0_AN` | **piloté** |
| D0 + autre | `Platform_Ac8257D_32107` | ROHM BU32107 (DSP) | i2c-6, 0x40 (adresses 16 bits) | GPIO 168 | I2S / 3 / 4 | 0 / +11 / +5 dB | -18 dB | `Audio_A1` | pilote **expérimental**, éteint par défaut, pas testé |
| A0, B0, C0, C1, autre + autre | `Platform_AutoChips_8257_32107` | ROHM BU32107 | i2c-6, 0x40 | GPIO 168 | I2S / 3 / 4 | 0 / +11 / +5 dB | -18 dB | `Audio_A1` | pilote **expérimental**, éteint par défaut, pas testé |

Ce que chaque processeur de son permet dans LibreHU (détails : [docs/audio.md](docs/audio.md)) :

| | BD37534 | BU32107 | AK7604 |
|---|---|---|---|
| Arrivée du son d'Android | analogique (sortie du SoC) | numérique (I2S 16 bits) | numérique (I2S) |
| Volume, sourdine, source, mixage Android sur AUX | oui | oui | oui |
| Tonalité | graves / médiums / aigus ±20 dB, fréquence et Q | 3 bandes ±12 dB + fréquences | par l'égaliseur |
| Égaliseur | — | graphique 13 bandes ±24 dB, ou paramétrique 13 / 16 bandes (celui de Jancar) | 16 bandes (Jancar) ou 32 bandes |
| Loudness | 0..20 dB, fréquence, coupe-aigus | 0..15 dB, coins, renfort des aigus | 0..15 dB (étagères 320 Hz / 2 kHz) |
| Balance, fader, niveau par haut-parleur | oui | oui | oui (règle de Jancar) |
| Caisson | niveau, coupure 55..160 Hz, phase, sortie | niveau, passe-bas 25..250 Hz, phase, subsonique | niveau, passe-bas, phase, subsonique |
| Passe-haut des haut-parleurs | — | avant / arrière 20..250 Hz | avant / arrière |
| Alignement temporel | — | 5 voies, 0..21,3 ms | 4 voies, 0..30 ms |
| Autres | gain d'entrée 0..+20 dB | P2Bass, surround, bruit de test, analyseur de spectre, sortie S/PDIF | P2Bass |
| Fiche technique | publique (ROHM) | publique (ROHM) | résumé seulement (AKM) ; pilote d'après le code de Jancar |

Les pilotes BU32107 et AK7604 n'ont tourné sur aucune carte : ils ne démarrent que si on les active dans l'onglet
Audio (« Pilote … expérimental »). Volume bas au premier essai.

## Sans les applis Jancar

| Appli Jancar | Ce qui la remplace |
|---|---|
| `com.jancar.services` (ivi-services) | LibreHU service (désactiver ivi-services : liaison MCU, audio, véhicule, veille…) |
| `com.jancar.hd2cam` (caméra, DVR) | vue de recul LibreHU, et **passation de l'ARM2 à Android au démarrage** par le service (root, versionCode 134 et plus) : sans elle, vidéo matérielle verte ([docs/atc.md](docs/atc.md)) |
| `com.jancar.settings` (Réglages) | **fournisseur `com.jancar.settings.provider` de LibreHU** (module [`jacsettings`](jacsettings), APK `LibreHU-JacSettings-<branche>.apk` de la release, installé par le zip `jancar-settings-provider` de [LibreHU-flashablesZips](https://github.com/LibreHU/LibreHU-flashablesZips)) : la SystemUI d'origine le lit et s'y abonne, et plantait en boucle sans lui. Même table que celle de Jancar (`_id`, `name`, `value`), vide au départ (SystemUI garde ses valeurs par défaut), lisible avant le déverrouillage ; écriture réservée au système, au root et aux applis LibreHU. Tant que l'appli de Jancar est installée, Android garde son fournisseur |
| `com.jancar.tftdisplay` (`ivi-tftdisplay`, image de la dalle) | Affichage → **Image de la dalle** (moteur d'image de MediaTek, root) ; ses AVDD / VCOM ne sont pas repris : sur ce MCU ce sont les sorties PWM du rétroéclairage des touches ([docs/panel-picture.md](docs/panel-picture.md)) |
| radio, téléphone, lanceur, réglages… | applis LibreHU |

Reste lié à Jancar : la **VIDEO OUT** passe par `com.jancar.usbdisplay` ([docs/video.md](docs/video.md)).

## LibreHU vs ivi-services

Comparaison avec `com.jancar.services` (analyse : [docs/ivi-services/](docs/ivi-services/README.md)). Les ✅ côté
LibreHU sont écrits et passent la CI, **pas encore testés sur l'appareil**.

Légende : ✅ fait · 🟡 partiel · ❌ absent · ➖ sans objet sur l'UJC201

| Domaine | Fonction | ivi-services | LibreHU | Où (LibreHU) |
|---|---|---|---|---|
| **MCU** | Liaison série, trames, accusés de réception, renvois | ✅ | ✅ | service (`core/mcu`) |
| | Protocoles d'autres autoradios (profils importables / exportables) | ❌ | ✅ | service, Avancé → MCU |
| | Mise à jour du firmware de la MCU | ✅ | ❌ | — |
| **Véhicule** | Contact (ACC), frein à main, feux, version MCU | ✅ | ✅ | service |
| | Marche arrière, clignotants (GPIO) | ✅ | ✅ | service |
| | Diffusion aux apps | ✅ (sans contrôle d'accès) | ✅ (contrôle d'accès façon SuperSU) | API AIDL + broadcasts |
| **Alimentation** | Contact mis / coupé : sourdine, rétroéclairage, ampli externe | ✅ | ✅ | service |
| | Mise en veille après coupure du contact (fermeture des apps, mode avion, veille MCU `F1`) | ✅ | ✅ (sans fermeture des applis ; non testé) | service, Système |
| | Coupure brève du contact au démarrage du moteur ignorée | 🟡 (minuterie « ACC long off », écran coupé quand même) | ✅ (délai réglable) | service, Système |
| | Choix des applis lancées au démarrage | ❌ | ✅ (root) | service, Système |
| | Reset du hub USB, sourdine au démarrage | ✅ | ✅ (GPIO174 à l'arrêt comme ivi-services, bouton Système → Watchdog et appli téléphone) | service |
| | Horloge MCU ↔ Android | ✅ | ✅ | service |
| **Audio (BD37534)** | Volume, sourdine, tonalité, balance/fader, loudness, caisson, source Android / AUX ; en plus de Jancar : coupure / phase / sortie du caisson, niveau par haut-parleur, fréquence et Q des tonalités, volume maximal | ✅ (coupure 120 Hz fixe) | ✅ | service, onglet Audio |
| | Ampli externe (sortie REM) | ✅ | ✅ | service |
| | Choix de la source de la puce (Android, radio, AUX, AV) + volume par source | ✅ | 🟡 (Android / AUX avec Android mixé par-dessus l'AUX, pas de volume par source) | service, onglet Audio |
| | Priorités : appel, navigation, marche arrière, sourdines anti-« pop » | ✅ | 🟡 (focus audio pendant les appels) | module Bluetooth |
| **Radio** | Tuner FM interne MediaTek | ✅ (app Jancar) | ✅ | app [LibreHU FM](https://github.com/LibreHU/LibreHU-FM-App) |
| | Alimentation de l'antenne | ✅ | ✅ | service (API 2) |
| | Tuner DAB | ✅ | ➖ | — |
| **Bluetooth** | Appels, musique, répertoire, appairage, reconnexion | ✅ (`ivi-btservice`) | ✅ | service, onglet Bluetooth |
| **Touches** | Lecture des touches volant / façade / molette | ✅ | ✅ (relayées brutes) | service |
| | Choix de l'action de chaque touche | ✅ (config Jancar) | ✅ | app [LibreHU BtnRemap](https://github.com/LibreHU/LibreHU-BtnRemap-app) |
| | Touches du volant via le boîtier CAN | ✅ (`ivi-canbus`) | ✅ (actions au choix) | service, onglet CAN |
| | Zones tactiles hors écran (touches de façade) | ✅ (`touch_key.xml`) | ✅ (root ; apprentissage par appui de 2 s) | service, onglet Dalle tactile |
| | Télécommande infrarouge | ✅ | ❌ | — |
| | Touche power (verrouillage écran, actions court / long) | ✅ | ❌ | — |
| **Écran** | Luminosité jour / nuit selon les feux | ✅ | ✅ | service, onglet Affichage |
| | Mode sombre Android selon les feux | ❌ | ✅ | service ou launcher |
| | Image (contraste, saturation, netteté, tons peau / herbe / ciel) | ✅ (`com.jancar.tftdisplay`) | 🟡 (moteur d'image de MediaTek, root ; à vérifier sur l'autoradio) | service, onglet Affichage |
| | Calibration tactile | ✅ (`pointercal.xml`) | ✅ (root ; peut aussi écrire `pointercal.xml`) | onglet Dalle tactile |
| | Rotation, économiseur d'écran | ✅ | ❌ | — |
| **Caméra / vidéo** | Lancement de la caméra de recul | ✅ (avec l'app Autochips) | ✅ (vue intégrée Camera2 avec lignes, radars, bips et mouvement, ou appli au choix ; avant Android, le recul rapide de l'ARM2 d'Autochips, réglable dans Avancé → Autochips) | service, Véhicule |
| | Entrées AV (CVBS IN 1 / 2), blocage vidéo frein desserré | ✅ | 🟡 (écran CVBS IN, commutateur GPIO de Jancar, frein à main ; à vérifier sur l'autoradio) | service, Véhicule → Vidéo |
| | Sortie vidéo arrière (VIDEO OUT) | ✅ | 🟡 (puce USB MacroSilicon par l'appli Jancar `com.jancar.usbdisplay` ; détection et activation, non vérifié) | service, Véhicule → Vidéo |
| **CAN (Hiworld)** | Relais des trames du boîtier | ✅ | ✅ | service (`onCanData`, `sendCanData`) |
| | Décodage (portes, clim, volant…) | ➖ (fait par `ivi-canbus`) | 🟡 (profils de voiture : valeurs affichées, touches volant) | service, onglet CAN |
| **Véhicule (extra)** | OBD-II par ELM327 (valeurs moteur, codes défaut, valeurs constructeur ddt4all) | ❌ | ✅ | service, onglet OBD + widget |
| | Pression des pneus (TPMS USB) | ❌ (app à part) | ✅ | [LibreHU Launcher](https://github.com/LibreHU/LibreHU-Launcher-App) (+ widget) |
| **Matériel divers** | LED de façade (couleur, mode, clignotement aux notifications) | ✅ | ✅ | service, Écran → Lumières |
| | Ventilateur, G-sensor | ✅ | ❌ | — |
| | Nom de la voiture (Bluetooth, réseau, point d'accès, Wi-Fi Direct) | ❌ | ✅ (root pour le réseau et le point d'accès) | service, Véhicule |
| | Fiche du véhicule (marque, modèle, année, couleur, plaque, énergie, côté conducteur) et adresses MAC Bluetooth / Wi-Fi, partagées avec les applis LibreHU (SOS, Android Auto, CarPlay) | ❌ | ✅ (fournisseur `org.librehu.service.vehicle`, permission signature) | service, Véhicule ; premier démarrage du launcher |
| | Accès I2C brut pour les apps | ✅ (ouvert à toutes) | ❌ (volontairement) | — |
| **Système** | Réinitialisation usine, reboot, journal logcat | ✅ | 🟡 (journal + trafic MCU) | Avancé → Diagnostic |
| | Gain du micro et annulation d'écho (réglages usine) | ✅ (ivi-settings, réappliqué au démarrage) | ✅ (réappliqué au démarrage, sans ivi-settings) | service, onglet Audio |
| | Réseau filaire USB (adaptateurs Ethernet, partage de connexion USB Android / iPhone) | ❌ (ASIX et CDC seulement, par le noyau) | ✅ (zip usb-net : Realtek, RNDIS, iPhone, LAN78xx, SMSC… ; zip usb-tethering : partage Android `usb0` avec le noyau 4.9.337 ; état, filtre d'Android et pilotes dans l'onglet Réseau) | service, Système → Réseau |
| | Heure GPS (+ test du GPS) | ✅ | ✅ (+ synchro MCU ↔ Android réglable) | service, onglet GPS et heure |
| | Fermeture / ouverture d'apps | ✅ | 🟡 (arrêt forcé depuis le launcher) | launcher |
| **Média / projection** | Scanner de fichiers et lecteurs Jancar | ✅ | ➖ (MediaStore / MediaSession d'Android) | — |
| | Android Auto | ✅ (récepteur Google, coordonné avec ivi-services) | 🟡 (Open Headunit LibreHU piloté : état, commandes, jour / nuit selon les feux, réglages, véhicule, capteurs voiture, touches volant ; non testé sur l'appareil) | service, onglet Android Auto ; launcher |
| | CarPlay | ✅ (CPLink, coordonné : Bluetooth coupé, mode nuit) | 🟡 (CarPlay LibreHU, fork de xcertplay : puce MFi détectée seule, véhicule et adresses du service ; pas de coordination) | fork [LibreHU-xcertplay-app](https://github.com/LibreHU/LibreHU-xcertplay-app) |
| | HiCar, CarLife… | ✅ | ➖ | — |
| **Spécifique clients** | Voix aispeech, combiné, TBox, caméra 360°, TV | ✅ | ➖ | — |
| **Interface** | Réglages | apps Jancar séparées | ✅ app unique façon Android Auto (8 rubriques) | service |

Reste à faire pour se passer d'ivi-services, par ordre d'importance :
1. valider la veille sur l'appareil (sortie de suspension, consommation) ;
2. sources radio / AV de la puce audio et priorités (navigation, marche arrière) ;
3. valider sur l'appareil la vue de recul intégrée (id de caméra, sens des radars) et la radio FM sans l'appli Jancar ;
4. entrées AV et blocage vidéo frein desserré ;
5. touche power, rotation, économiseur d'écran ;
6. mise à jour de la MCU, infrarouge, ventilateur ;
7. coordination de la projection (Bluetooth de l'autoradio coupé pendant CarPlay, mode nuit de CarPlay) et tests sur l'appareil d'Open Headunit LibreHU, de CarPlay LibreHU et des pilotes réseau USB.

## Root (SuperSU) : demandé une fois pour toutes

Cette appli a besoin du root par SuperSU (installé dans la ROM) ; chaque demande doit être accordée avec « Se
souvenir ». Pour que toutes les fenêtres SuperSU arrivent au même moment, l'assistant de premier démarrage de LibreHU
Launcher (« Autoriser le root pour toutes les applis LibreHU ») interroge chaque appli LibreHU l'une après l'autre :
`RootRequestReceiver`, sur `org.librehu.action.REQUEST_ROOT` envoyé à ce paquet, lance une fois `id` par `su` (SuperSU
affiche alors la demande de cette appli), puis répond `org.librehu.action.ROOT_RESULT` (extras `package`, `granted`)
au paquet indiqué dans `reply_to`. Rien d'autre que `id` n'est lancé ; une seconde demande dans les 20 s est ignorée.
La demande n'est acceptée que d'une appli signée avec la clé LibreHU (permission de signature
`org.librehu.permission.ROOT_REQUEST`, déclarée par chaque appli LibreHU pour exister quel que soit l'ordre
d'installation).

Vieux `su` d'Android (`/system/xbin/su` de certaines ROM : `su UID COMMANDE`, refuse `-c` avec « invalid uid/gid ») :
`RootShell` relance chaque commande en `su 0 sh -c` (correctif de Reo Au In, versionCode 134), la demande groupée
ci-dessus aussi (versionCode 136). Avec le noyau LibreHU (KernelSU Next), accorder le root à LibreHU Service
dans le gestionnaire (liste Superuser) : le noyau ne détourne `/system/bin/su` que pour les applis autorisées, les
autres tombent sur le `su` de la ROM. Détail : [docs/atc.md](docs/atc.md#assistant-root).

## Installer et tester

**Canal bêta** : la branche `main-beta` (release `latest-main-beta`) publie « LibreHU Service Beta » (icône bêta), la
base des travaux en cours (applis modulaires pour d'autres autoradios, UX, UI). Même paquet `org.librehu.service` que
la version stable : elle la **remplace** (mêmes données, mêmes droits ; pas d'installation côte à côte, les autres
applis LibreHU, la ROM et le zip `jancar-settings-provider` attendent ce paquet). On la choisit dans LibreHU Apps
(fiche du service › **Canal bêta**) ; pour revenir au stable : décocher, puis Versions › une version `main` (retour à
une version plus ancienne : désinstaller d'abord, ou garder les données avec le root). La branche `main-beta` diffère de
`main` par un commit d'identité (nom et icône) à ne jamais fusionner dans `main`.

1. Installer l'APK avec [LibreHU Apps (OTA)](https://github.com/LibreHU/LibreHU-OTA-app), ou le récupérer dans la
   release `latest-main` du dépôt (APK *release* signé par la CI avec la clé des applis LibreHU 2026, `tools/ci/sign_apps_key_2026.sh`) et
   `adb install`. Les anciens APK de debug avaient chacun une clé aléatoire : désinstaller une fois avant.
   **Clé des applis LibreHU 2026** : dès que les secrets `LIBREHU_APPS_KEYSTORE_B64` / `_PASSWORD` sont posés, la CI
   signe les APK par rotation de clé (APK Signature Scheme v3, Android 9 et plus, `tools/ci/sign_apps_key_2026.sh`) :
   la première clé (publique) passe la main à la clé 2026 (privée) ; une appli installée se met à jour par-dessus et
   garde ses données ; un APK signé avec la seule première clé ne peut plus la mettre à jour (pas de retour arrière).
   La première clé garde ses autres capacités (permissions signature comprises : Android 9 refuse sinon la mise à jour
   d'une appli qui déclare une permission, `INSTALL_FAILED_DUPLICATE_PERMISSION`). Les contrôles de signature du
   service et du fournisseur jacsettings acceptent une appli plus récente dans la rotation (`Signers.kt`) : mettre à
   jour le service en dernier (LibreHU Apps le fait dans « Tout mettre à jour ») et réinstaller le zip
   `jancar-settings-provider` avant la bascule.
2. **Désactiver ivi-services** : deux programmes sur `/dev/ttyS1` se volent les octets, le service refuse donc de
   démarrer tant qu'il est actif :
   ```
   adb shell pm disable-user --user 0 com.jancar.services
   ```
   Retour arrière : `adb shell pm enable com.jancar.services`. Attention : les apps Jancar (réglages, radio, BT,
   écran de recul…) dépendent d'ivi-services et perdront ces fonctions. Le bouton « Démarrer malgré ivi-services »
   force le démarrage pour un essai rapide, au risque de conflits sur le port série.
3. Ouvrir **LibreHU service** : la liaison doit passer à `RUNNING`, la version MCU s'afficher, et le trafic MCU
   défiler (ACC `00 01`, version `0A`, heure `09`).
4. Pour l'horloge (`SET_TIME`) et un démarrage fiable, installer l'APK comme app privilégiée (`/system/priv-app`,
   avec la liste blanche de permissions) — nécessaire aussi sous LineageOS.

Points à vérifier sur l'appareil (non confirmés par l'analyse statique) : quel fader du BD37534 (1 ou 2) est à
gauche, l'effet réel de `0x2C = 0x00` (coupure caisson), et la logique des GPIO de marche arrière / clignotants.

## Utiliser l'API depuis une app

```xml
<queries><package android:name="org.librehu.service" /></queries>
```
Accès contrôlé par le service, à la manière de SuperSU : les applis LibreHU (`org.librehu.*`) sont autorisées
automatiquement, quel que soit l'ordre d'installation, comme celles signées avec la clé LibreHU ou avec la clé des
applis LibreHU 2026 (`a6953f51…7c42afc4`, applis créées depuis le 30/11/2026) ; toute autre appli reçoit une `SecurityException` jusqu'à
ce que l'utilisateur l'autorise (notification « … veut utiliser LibreHU-service », ou Avancé → Diagnostic → Accès au service).
La permission `org.librehu.permission.HEADUNIT` (réclamation des touches par LibreHU Touches, `CLAIM_KEYS`) est de
niveau signature : seules les applis signées avec la clé LibreHU l'obtiennent.

**Clé des applis LibreHU 2026** : Android 9 ne peut pas donner une permission de signature à une appli signée avec
une autre clé (`knownSigner` date d'Android 12). Le service envoie donc aussi chaque broadcast véhicule
(`VEHICLE_STATE`, `ACC`, `REVERSE`, `OBD`, `CAR_DATA`) **nommément** à chaque appli installée dont le certificat est
celui de la clé 2026 (liste relue au plus une fois par minute) ; l'appli exige toujours `org.librehu.permission.VEHICLE`
de l'expéditeur (`registerReceiver(…, "org.librehu.permission.VEHICLE", …)` ou `android:permission` du
`<receiver>`), que seul le service détient. Un broadcast nominatif atteint aussi un `<receiver>` du manifeste (ex.
`ACC` pour démarrer la Dashcam au contact).
```kotlin
bindService(Intent("org.librehu.service.BIND").setPackage("org.librehu.service"), connection, BIND_AUTO_CREATE)
// onServiceConnected : val api = ILibreHuService.Stub.asInterface(binder)
api.setVolume(20); api.setBalanceFade(30, 20); api.registerCallback(callback)
```
Copier les fichiers `.aidl` dans l'app cliente (même paquet `org.librehu.service`) ; pour le Bluetooth, aussi
ceux de `org/librehu/service/bt/` et `bt/BtParcels.kt`.

## Construire

- Tout : `./gradlew assembleDebug` (SDK Android + NDK).
- Cœur seul, sans SDK Android : `./gradlew -PcoreOnly :core:test`.

## Documentation

- Analyse d'ivi-services et plan de réécriture : [docs/ivi-services/](docs/ivi-services/README.md)
- Bluetooth (analyse d'ivi-btservice, module, installation) : [docs/bluetooth.md](docs/bluetooth.md)
- Plateformes (autoradios reconnus, déclaration par la ROM, capacités, commandes de clim) : [docs/platforms.md](docs/platforms.md)
- Profils de protocole MCU : [docs/mcu-profiles.md](docs/mcu-profiles.md)
- OBD-II / ELM327 : [docs/obd.md](docs/obd.md)
- Profils de voiture (décodage CAN) : [docs/can-vehicles.md](docs/can-vehicles.md)
- Contact coupé, veille et extinction : [docs/power.md](docs/power.md)
- Blocages du service, watchdog, journaux et rapport : [docs/diagnostics.md](docs/diagnostics.md)
- Entrées LibreHU dans les Paramètres d'Android (ROM LineageOS) : [docs/android-settings.md](docs/android-settings.md)
- Firmware MCU et protocole : [MCU-tools-app/docs/mcu_firmware.md](https://github.com/LibreHU/MCU-tools-app/blob/main/docs/mcu_firmware.md)
- Puce audio (BD37534), AIDL `IAudio` : [MCU-tools-app/docs/ivi_audio.md](https://github.com/LibreHU/MCU-tools-app/blob/main/docs/ivi_audio.md)

## Optimisation (R8)

L'APK publié par la CI (`assembleRelease`) est **optimisé par R8** : code et ressources réduits et optimisés, ce qui
rend Jetpack Compose nettement plus fluide ([Compose performance](https://developer.android.com/develop/ui/compose/performance)),
**sans renommage** (`-dontobfuscate` dans `app/proguard-rules.pro`) : les traces des journaux restent lisibles. Les
règles gardent aussi ce qui n'est appelé que par son nom (méthodes natives, helpers root lancés par `app_process`). Si
une fonction plante avec « class / method not found », regarder `usage.txt` dans l'artefact *R8 reports* de la CI (ce
que R8 a retiré) et ajouter une règle `-keep`.

**Styles Modularer Infotainment-Baukasten et LHU-Link de LibreHU Launcher** : c'est le launcher qui les choisit et les demande à l'appli (il publie `style` = `factory` ou `ambient`, comme pour le style rétro) ; l'appli suit tout de suite : palette noire du style même en mode jour, coins carrés partout, police Source Sans 3 pour Modularer Infotainment-Baukasten (SIL OFL 1.1, `third_party/SourceSans3-LICENSE.md`), lettres fines pour LHU-Link. Rien à régler dans l'appli.

Les **fenêtres** (confirmations, choix, listes) suivent aussi le style : boîte noire à filet blanc (Modularer Infotainment-Baukasten) ou bleu nuit à filet d'accent (LHU-Link).

**Son des touches** : chaque toucher (sans glisser ni appui long) fait le petit son choisi dans LibreHU Launcher
(Paramètres → Personnalisation → Son des touches : un son par style parmi 26, ou aucun) ; le launcher le publie
(colonne / extra `click`), un launcher plus ancien donne le son par défaut de son style. Sons de LibreHU (synthétisés),
de **Kenney** ([kenney.nl](https://kenney.nl/assets/interface-sounds), CC0, version WAV de **Hugo Locurcio (Calinou)** :
[Calinou/kenney-interface-sounds](https://github.com/Calinou/kenney-interface-sounds)) et de l'**Android Open Source
Project** (sons tactiles, Apache 2.0) : détail et licences dans `third_party/KEYCLICK-SOUNDS.md`
(`res/raw/click_*.wav`, `ui/KeyClick.kt`).

Les réglages prennent aussi la **mise en page** de ces styles (éléments communs dans `ui/CarKit.kt`) :
**Modularer Infotainment-Baukasten** = nom de la page sur un trait de la couleur d'accent, pages voisines en touches
encadrées, groupes titrés et soulignés, interrupteurs en barres gris clair à case carrée (comme les réglages système
de l'original), les huit sections (Accueil, Véhicule, Audio, Bluetooth, Projection, Écran, Système, Avancé) en touches
du bas ; **LHU-Link** = sections en onglets encadrés, pages voisines en touches, groupes encadrés, interrupteurs ON | OFF
à trait rouge, barre du bas Retour / Options. Aucun logo, nom, icône, police ni image d'un constructeur.

**Style rétro et police de LibreHU Launcher** : quand le launcher est en style rétro (les couleurs d'un afficheur
d'autoradio tirées de sa couleur d'accent, couleur RGB comprise), cette appli prend sa palette (jour ou nuit) ; quand
la **police d'afficheur à segments** y est choisie (dans tous les styles), cette appli la prend aussi, en majuscules
sans accents (« LibreHU Seg14 », tirée de DSEG14 © keshikan, SIL Open Font License 1.1, voir
`third_party/DSEG-LICENSE.txt`). Le launcher publie le style, la police et la palette par
`content://org.librehu.launcher.theme/theme` (colonnes `style`, `font`, `background`, `surface`, `surface_high`,
`on_accent`, `text`, `text_dim`) et par la diffusion `org.librehu.action.THEME_CHANGED` (mêmes noms en extras).

**Widgets** : mêmes couleurs rétro et même police. Un widget Android 9 ne peut pas utiliser la police d'une appli
(TextView ne charge pas de police dans le contexte restreint de l'écran d'accueil) : avec la police à segments, chaque
texte est dessiné en image (`SegmentViews` : le TextView lui-même, avec la police à segments, mis en page à la
taille du widget, donc coupé avec « … », aligné et sur ses lignes comme d'habitude) et affiché par une ImageView
`<id>_seg` placée comme lui, ajoutée à côté de
chaque texte des layouts `widget*.xml` par `tools/segment_widgets.py` (à relancer après avoir modifié un layout de
widget). Les fonds rétro sont des couleurs unies (Android 9 ne teinte pas un fond de widget ; la case arrondie du
launcher les découpe).
Le tableau de bord OBD (dessiné en image) prend aussi la palette et la police.

## Soutenir le projet

LibreHU est développé bénévolement, sur le temps libre, et toutes ses applis restent gratuites. Si le projet vous est
utile, vous pouvez le soutenir par un don sur [Liberapay](https://liberapay.com/DokT/donate) (association française à
but non lucratif, dons récurrents) :

[![Faire un don avec Liberapay](https://liberapay.com/assets/widgets/donate.svg)](https://liberapay.com/DokT/donate)
[![Donateurs sur Liberapay](https://img.shields.io/liberapay/patrons/DokT.svg?logo=liberapay)](https://liberapay.com/DokT/)

## Licence

Copyright (C) 2026 les contributeurs de LibreHU.

Le code de ce dépôt est sous **GNU AGPL v3 ou ultérieure** (`AGPL-3.0-or-later`, fichier [`LICENSE`](LICENSE)), avec les
[termes additionnels](LICENSE-ADDITIONAL-TERMS.md) de son article 7 : garder la mention « Basé sur LibreHU –
https://github.com/LibreHU » et marquer une version modifiée comme telle. Qui distribue une version modifiée, ou la
fait utiliser à distance, doit en donner le code source complet sous la même licence.
Le correctif root de Reo Au In (`RootShell`, `su 0 sh -c`) est publié sous la même licence, avec son accord
(06/11/2026). Le patch des touches du volant de TalikTheVampire (`repeat` des boîtiers Raise, « Apprendre un bouton »,
24/11/2026), proposé pour LibreHU, est publié sous la même licence.

L'appli affiche ces mentions dans l'onglet **Infos** (section Système) : version, « Basé sur LibreHU », licence et termes additionnels, adresse du code source, contact, projets repris et texte de leurs licences.

### Code, ressources et données d'autres projets

Ils gardent leur licence.

| Quoi | Où | Auteur | Licence |
|---|---|---|---|
| Noms des véhicules de sa base ECU, identification des calculateurs, adressage CAN de l'ELM327 (portés de son code Python) | `core/src/main/kotlin/org/librehu/core/obd/Ddt4allProjects.kt`, `Ddt4allDb.kt`, `app/src/main/java/org/librehu/service/obd/ObdManager.kt` | [ddt4all](https://github.com/cedricp/ddt4all) (cedricp et contributeurs) | GPL-3.0-or-later |
| Syntaxe des signaux de ses dictionnaires CAN ; signaux d'essai tirés de son dictionnaire Clio 3 | `core/src/main/kotlin/org/librehu/core/can/CanVehicle.kt`, `core/src/test/kotlin/org/librehu/core/can/CanVehicleTest.kt` | [CliOS](https://github.com/Tanchouteur/CliOS) (Tanchouteur) | GPL-3.0 |
| Relais de l'internet par le câble (paquets IPv4 ↔ connexions TCP / UDP) | `core/src/main/java/com/genymobile/gnirehtet/relay/` (modifié : port libre, secret, journal sur stderr, 10.0.2.2 non réécrit) | [gnirehtet](https://github.com/Genymobile/gnirehtet) (Genymobile) | Apache-2.0 |
| Méthode de l'écran partagé (affichage `SurfaceControl`, encodeur H.264 matériel) | `app/src/main/java/org/librehu/service/screen/ScreenHelper.kt` | [scrcpy](https://github.com/Genymobile/scrcpy) (Genymobile) | Apache-2.0 |
| Valeurs du protocole de la MCU KSW (trames, somme, commandes, événements, port, vitesse ; rien de leur texte ni de leur code n'est repris) | `core/src/main/kotlin/org/librehu/core/mcu/McuProfile.kt` (`KSW_PX6`) | VincentZ4 (« KSW API – Commands » v2.12, CC BY-NC) ; [McuCommunicator](https://github.com/KswCarProject/McuCommunicator) (KswCarProject, GPL-3.0) ; service central de KSW publié par [KswCarProject](https://github.com/KswCarProject/KswCenterService) (lu seulement) | citées comme sources |
| Noms des rôles des signaux (Vehicle Signal Specification 4.2) | `core/src/main/kotlin/org/librehu/core/can/CanRoles.kt` | [COVESA](https://github.com/COVESA/vehicle_signal_specification) | MPL-2.0 |
| [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) 3.10.0 | bibliothèque (adaptateurs USB-série) | Mike Wakerly, Google | MIT |
| [ZXing](https://github.com/zxing/zxing) core 3.5.3 | bibliothèque (codes QR) | les auteurs de ZXing | Apache-2.0 |
| kotlinx.serialization | bibliothèque | JetBrains | Apache-2.0 |
| Jetpack Compose, Material 3 et ses icônes, AndroidX (Activity, Core, Lifecycle) | bibliothèques | Google, The Android Open Source Project | Apache-2.0 |
| Kotlin, kotlinx.coroutines | bibliothèques | JetBrains | Apache-2.0 |
| Police Source Sans 3 | `app/src/main/res/font/` | Adobe | SIL OFL 1.1, `third_party/SourceSans3-LICENSE.md` |
| Police « LibreHU Seg14 », tirée de DSEG14 | `app/src/main/res/font/` | [keshikan](https://github.com/keshikan/DSEG) | SIL OFL 1.1, `third_party/DSEG-LICENSE.txt` |
| Sons des touches `Effect_Tick`, `KeypressStandard`, `KeypressSpacebar` | `app/src/main/res/raw/click_aosp_*` | The Android Open Source Project | Apache-2.0, `third_party/AOSP-NOTICE.txt` |
| Sons des touches « Interface Sounds » (version WAV de Hugo Locurcio) | `app/src/main/res/raw/click_kenney_*` | [Kenney](https://kenney.nl/assets/interface-sounds) | CC0 1.0, `third_party/Kenney-Interface-Sounds-LICENSE.txt` |
| Enveloppe Gradle | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | Gradle | Apache-2.0 |
| Programme DSP de l'AK7604 (registres, programme, coefficients), publié avec l'accord du propriétaire du projet | `app/src/main/assets/ak7604/` (provenance et SHA-256 dans son README) | Jancar / AKM | propriétaire, hors licence de LibreHU |

## Contact

[librehu@proton.me](mailto:librehu@proton.me)
