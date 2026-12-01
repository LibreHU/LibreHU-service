# Contact coupé, veille et extinction (`power/Standby.kt`)

Réglages : onglet **MCU → Coupure du contact et veille**. Rien n'est encore testé sur l'UJC201.

## Ce que fait la MCU (firmware 2024.08.09)

D'après l'analyse du firmware ([MCU-tools-app/docs/mcu_firmware.md §5](https://github.com/LibreHU/MCU-tools-app/blob/main/docs/mcu_firmware.md)) :

- le fil ACC est filtré **1 s**, puis la MCU envoie `00 00` (contact coupé) ;
- si le contact revient, `00 01` ; sinon elle coupe le SoC **15 s** après (40 s s'il ne tourne pas) ;
- avec une durée de veille active (`F1 n`, n × **420 min**), elle garde le SoC en suspension, se réveille par sa RTC,
  décompte, et coupe tout si la batterie passe sous le seuil bas (9 V par défaut) ;
- au retour du contact, elle réveille le SoC (impulsion) et attend `1F 01` (PC_READY) **10 s** au plus.

ivi-services envoyait `F1 [minutes / 60 / 6]` (il comptait des tranches de 6 h) avec `global_smartaccoff = 2880`
(48 h), soit `F1 8` = 56 h réelles.

## Délai avant coupure (démarrage du moteur)

Le + après-contact chute pendant que le démarreur tourne. Une coupure de plus d'1 s arrive jusqu'au service : sans
délai, il éteignait l'écran, le son et l'ampli. Le service attend maintenant le délai réglé (3 s par défaut, 0..10 s)
avant de couper l'écran, le son et l'ampli (`HeadUnit.onAccInput`) ; si le contact revient avant, rien n'est coupé.

Deux états sont exposés aux applis :

| État | API | Suit |
|---|---|---|
| contact (`acc`) | `FLAG_ACC`, extra `acc`, `org.librehu.action.ACC` | le fil ACC tel que la MCU l'annonce, tout de suite |
| alimenté (`powered`) | `FLAG_POWERED` (bit 7), extra `powered` | le contact, mais ne passe à « non » qu'après le délai : écran, son, ampli et veille suivent celui-ci |

Les broadcasts (`org.librehu.action.VEHICLE_STATE`, `ACC`) partent sous la permission de signature
`org.librehu.permission.VEHICLE` : seules les applis signées avec la clé LibreHU les reçoivent.

10 s au plus : la préparation de la veille doit tenir avant la coupure du SoC par la MCU (15 s).

À l'arrêt (alimenté → non), le service réinitialise aussi le hub USB comme ivi-services
(`Platform_AutoChips_8257_Base.resetUsbHub()`, appelé par `setAccReadyState(false)`) : `GPIO174` (`usbHubResetGpio` du
profil MCU) à 0 pendant 20 ms puis à 1, par `/dev/gpios_ioctl` (`HeadUnit.resetUsbHub`). Pas au démarrage contact
coupé. Bouton manuel : Système → Watchdog MCU → « Réinitialiser le hub USB », et dans l'appli téléphone (LibreHU-bridge) ;
action `org.librehu.service.RESET_USB_HUB` (jeton interne).

## Modes

| Mode | Après le délai, puis 1,5 s si le contact est toujours coupé |
|---|---|
| Écran éteint seulement (défaut) | rien de plus : la MCU coupe le SoC d'elle-même, démarrage à froid au contact suivant (sauf durée `F1` déjà mémorisée par la MCU) |
| Veille | médias en pause (repris au réveil s'ils jouaient), écran d'accueil, mode avion et GPS coupés (root), `sync`, `F1 n` (7 h à 14 jours), écran éteint (`PowerManager.goToSleep` en appli privilégiée, sinon touche `SLEEP` en root) |
| Extinction | médias en pause, `sync`, `F1 0` : la MCU coupe le SoC |

Réveil (contact revenu, ou suspension détectée par un saut de l'horloge `elapsedRealtime` par rapport à `uptimeMillis`) :
PC_READY renvoyé (sinon la MCU recoupe le SoC au bout de 10 s), écran rallumé, mode avion / GPS rétablis s'ils
avaient été coupés par le service, reprise de la lecture 4 s plus tard.

Processeur audio après une vraie veille : la MCU coupe aussi l'alimentation du BD37534 pendant la suspension, qui
revient à ses registres de mise sous tension. À l'allumage d'écran qui suit une suspension du SoC (quelle que soit
la veille, celle du service ou celle de Jancar), le service lui renvoie sa séquence de démarrage, l'entrée de la
source en cours et tous les réglages, comme au démarrage (`HeadUnit.reinitAudio()`) ; avant le 01/11/2026, seuls le
volume, les tonalités, les faders et le mute étaient renvoyés et il n'y avait plus de son (trace I2C du bus 6). Un
écran éteint sans suspension ne touche pas à la puce. Ligne du journal : `Screen on after N s suspended: sound
processor set up again`.

## Journal de veille (`power/StandbyJournal.kt`)

Onglet **Système → Veille → Journal de veille**. Chaque étape est écrite dans
`/data/user_de/0/org.librehu.service/files/standby.log` (plus `standby.1.log`, 256 Kio chacun) et forcée sur le
stockage à chaque ligne (`fsync`) : elle survit à la coupure du SoC par la MCU. Chaque ligne porte l'heure, `up=`
(uptime, arrêté pendant la suspension) et `boot=` (temps depuis le démarrage, qui continue).

| Ligne | Sens |
|---|---|
| `Ignition off (MCU)` / `Ignition on (MCU)` | le fil ACC tel que la MCU l'annonce, tout de suite : départ du minutage `t+` |
| `Powered off after the engine-start delay (t+3.0 s)` | fin du délai de démarrage moteur |
| `Standby: SLEEP …`, `Media paused…`, `Radios off`, `MCU sleep timer F1 n sent`, `Screen off … preparation done` | chaque étape avec son `t+` ; `LATE` si la préparation finit après les 15 s de la MCU |
| `Still running N s after standby, SoC suspended X s` | le SoC ne dort pas (30 s, puis chaque minute pendant 10 min, puis toutes les 10 min) ; au premier, les wakelocks |
| `SoC resumed after N s suspended: PC_READY` | sortie de suspension (saut `elapsedRealtime` / `uptimeMillis`), suivie des lignes `dmesg` du noyau |
| `Wake up (ignition on) after N s of standby, SoC suspended X s of it` | réveil complet |
| `Previous standby (…) never woke up` | au démarrage suivant : la veille n'a pas été suivie d'un réveil, la MCU a coupé le SoC (ou il a redémarré) |
| `Service start`, `Boot reason`, `Previous kernel log (pstore)` | à chaque démarrage du service : raison du démarrage et fin du journal noyau précédent (root) |

Instantanés root : `dumpsys power` (wakelocks Android), `/sys/power/wake_lock`, sources de réveil actives
(`/sys/kernel/debug/wakeup_sources`, `active_since > 0`), `dmesg` filtré (`PM:`, suspend, resume, Freezing, wakeup,
spm), `/sys/power/wakeup_count`, `suspend_stats`.

**Tester la suspension** (contact mis) : écran éteint comme en veille, **sans** prévenir la MCU (ni `F1`, ni radios),
mode avion et GPS coupés si la veille le fait (le pilote GPS garde un wakelock), alarme `ELAPSED_REALTIME_WAKEUP`
60 s plus tard par un `PendingIntent` (qui survit à un redémarrage du processus) ; le journal donne le temps
réellement suspendu et un verdict (« suspended and woke up », « only part of the time », « did NOT suspend » avec les
wakelocks). Filets de sécurité : un shell root rallume l'écran 20 s après l'alarme quoi qu'il arrive, et un service
relancé pendant le test rallume l'écran à son démarrage (`TEST interrupted`).

Premier essai (28/10, version `74f6f7e`) : l'écran ne s'est jamais rallumé. Le processus du service a redémarré 2 s
après l'extinction de l'écran et l'alarme d'alors (`OnAlarmListener`) est partie avec lui ; seule une coupure du
contact a rendu la main (démarrage à froid). Cause du redémarrage à trouver (dropbox, voir ci-dessous). Un service
relancé pendant une vraie veille reste maintenant « en veille » : le retour du contact rallume l'écran.

À chaque démarrage du processus, le journal note aussi s'il s'agit d'un redémarrage sans boot, les entrées du
**dropbox** d'Android depuis peu avant le boot (plantages Java / natifs, ANR, watchdog, `SYSTEM_RESTART`,
`SYSTEM_LAST_KMSG`, avec le début de chacune), les rapports d'exception MediaTek (`/data/aee_exp`), `tombstones`,
`anr`, et `pstore` (`dmesg-ramoops` après une panique : `console-ramoops` ne garde que les 0,15 premières secondes
sur ce noyau). Un plantage Java du service est écrit dans le journal avant qu'Android ne tue le processus.

### Protocole d'essai

1. Système → Veille : mode **Veille**, durée **7 h**, journal **effacé**.
2. Contact mis, **Tester la suspension** : attendre 60 s sans toucher l'écran. Verdict dans le journal.
3. Contact coupé, attendre **2 min**, contact remis : démarrage instantané ou à froid ? Le journal dit si
   la préparation a tenu dans les 15 s, si le SoC s'est suspendu et comment il s'est réveillé.
4. Même essai avec **30 min** de coupure, puis une nuit (consommation : tension batterie avant / après).
5. Mode **Extinction** : contact coupé 1 min, remis : la ligne `Previous standby … never woke up` est attendue.
6. **Exporter** le journal (et Diagnostic → Exporter pour le trafic MCU) et le joindre au ticket.

### QuickBoot d'Autochips : chaque extinction d'écran tue les applis (28/10, trouvé)

`logcat` du test du 28/10 : à l'extinction de l'écran, le framework modifié (`PowerManagerNotifier` : « Hello QB
OFF », `setSuspendState 2`) diffuse `autochips.intent.action.QB_POWEROFF` ; Bluetooth, Wi-Fi, CarPlay et caméras se
coupent, et **QuickBootManager** (`com.autochips.quickbootmanager`, `doQuickBootPowerOff`) fait `forceStopPackage` de
toute appli absente de sa liste blanche : LibreHU-service, launcher, téléphone, BtnRemap, ViPER, Open Headunit…
(« Force stopping org.librehu.service … from pid 924 »). Une appli arrêtée de force perd ses alarmes et ne redémarre
pas seule : personne ne renvoie PC_READY au réveil, la MCU recoupe le SoC ; contact mis, rien ne réveille le SoC
suspendu (il faut couper le contact plus de 40 s pour un démarrage à froid).

Liste blanche (analyse de l'APK, `Utils.readList`) : **`/vendor/etc/qb_list.xml`** (`Environment.getVendorDirectory()`),
éléments `<app_whitelist name="paquet"/>` (jamais arrêtés : `containsKey` avant `forceStopPackage`) et
`<app_yellowlist name="paquet"/>`, lue une fois au démarrage de QuickBootManager ; propriété
`sys.qb.startapp_onresume` (appli relancée au réveil). Le zip **`qb-whitelist`** (LibreHU-flashablesZips) y ajoute
les applis LibreHU et ViPER4Android ; le journal dit à chaque démarrage si le service y figure.

En attendant (et en plus) : **gardien** (`power/QuickBootGuard.kt`), shell root hors du groupe de processus de l'appli,
lancé juste avant l'extinction de l'écran en veille, qui relance le service s'il n'existe plus ; au réveil, le service
relance l'accueil, les applis LibreHU (leurs récepteurs de démarrage) et ViPER4Android. Le **test de suspension contact
mis est désactivé** : avec le contact mis, rien ne réveillerait le SoC.

### Service toujours actif (08/11, `power/Keepalive.kt`)

Demande : « faire en sorte qu'il soit impossible à tuer l'application (gestionnaire de ram, android etc) ». Le MCU coupe
le SoC quand personne ne lui répond : le service ne doit jamais rester arrêté. Couches, **actives par défaut** (onglet
Système → « Service toujours actif », interrupteur) :

| Couche | Ce qu'elle couvre | Limite |
|---|---|---|
| Service de premier plan, `START_STICKY`, démarré au boot (`LOCKED_BOOT_COMPLETED`) | plantage, tueur de mémoire (lmkd) : Android le relance | pas un arrêt forcé (`forceStopPackage`) |
| `android:persistent="true"` | **appli système** (ROM LineageOS, `/system/app`) : priorité « persistante » (`oom_score_adj` -800), relancé aussitôt, pas de bouton « Forcer l'arrêt » | ignoré pour une appli utilisateur (ROM stock) |
| **Garde root** (`files/keepalive.sh`, hors du groupe de processus de l'appli comme le gardien de QuickBoot) | toutes les 3 s : relance le service s'il n'existe plus (QuickBoot, Paramètres, nettoyeurs de RAM, `am force-stop`), remet son `oom_score_adj` à -800 si Android l'a remonté ; une seule garde à la fois (fichier `keepalive.pid`) | root nécessaire ; s'arrête avec le fichier `keepalive` (interrupteur) |
| **Script de démarrage** `/data/adb/service.d/librehu-keepalive.sh` (Magisk, KernelSU : scripts généraux du mode late_start service, exécutables) | après un redémarrage, lance le service et la garde même si un arrêt forcé a laissé l'appli « arrêtée » (Android n'envoie alors aucun BOOT_COMPLETED) ; s'efface seul si l'appli est désinstallée | Magisk / KernelSU seulement ([doc KernelSU](https://kernelsu.org/guide/module.html)) |

L'interrupteur coupé arrête la garde et efface le script de démarrage.

**Le réveil refusé (29/10, logcat du test A)** : 1 s après l'arrêt forcé, Android relance le service (« Scheduling
restart of crashed service ») ; le service reçoit bien le contact (ACC on) et envoie `input keyevent KEYCODE_WAKEUP`
en root, mais le PowerManagerService modifié par Autochips répond **« implicit intent to wakeup, reject! »** : après
un QuickBoot power off, il refuse les réveils ordinaires, l'écran reste éteint, le SoC se suspend et adb disparaît
(l'USB est coupé). Côté ROM stock, `SystemUtil.wakeUp()` d'ivi-services est **vide** : le stock ne rallume pas l'écran
lui-même, le réveil vient du matériel (impulsion de la MCU au retour du contact, après `F1`). Le service essaie
maintenant dans l'ordre `KEYCODE_WAKEUP`, la touche power (`KEYCODE_POWER`, autre raison de réveil), puis la touche
power écrite sur le périphérique du clavier `mtk-kpd` (`sendevent`, comme la vraie touche), en vérifiant
`mWakefulness` de `dumpsys power` après chaque essai ; le journal dit lequel a marché. La règle exacte du refus est
dans `services.jar` de la ROM (non public) : à lire pour confirmer.

**Le SoC ne se suspend pas : verrou d'Open Headunit (29/10, journal de veille)** : liste blanche QuickBoot en place
(« this service is in app_whitelist »), veille à t+6,5 s, `F1 1` envoyé, écran éteint à t+8 s, puis 30 s plus tard
« Still running, SoC suspended 0 s » : `mWakefulness=Asleep` mais `PARTIAL_WAKE_LOCK 'HeadunitRevived::BootAutoStart'`
(uid d'Open Headunit, `org.librehu.headunit`) tenu depuis le démarrage, donc `PowerManagerService.WakeLocks` actif dans
le noyau. Démarrage à froid environ 40 à 50 s après la coupure du contact, deux fois (28/10 16:08, 29/10 12:35) : la MCU
coupe le SoC qui ne s'est pas mis en veille. Ce verrou est pris pour 10 min à chaque démarrage ou rallumage par Open
Headunit (`AapService.acquireBootWakeLock`, contre les ROM qui tuent les applis contact coupé) ; avant la liste
blanche, QuickBoot tuait l'appli et le verrou partait avec. Correctifs : le fork Open Headunit relâche ce verrou à
l'extinction de l'écran sur un autoradio LibreHU, et la veille arrête (`am force-stop`, comme QuickBoot) toute appli
qui tient encore un verrou 3 s après l'extinction de l'écran, en l'écrivant dans le journal ; elle est relancée au
réveil.

**Premier SoC suspendu, réveil manqué (29/10 13:35 et 13:45, journal + logcat)** : avec le fork, « Boot WakeLock
released » à l'extinction de l'écran, `PowerManagerService.WakeLocks` relâché 0,8 s plus tard, et le logcat s'arrête
là (SoC suspendu). Contact remis 60 s après : démarrage à froid, sans aucune ligne au journal après « Screen off ».
Deux erreurs de la veille : la surveillance de la reprise (saut d'horloge) ne démarrait qu'après l'attente de 3 s
du contrôle des verrous, donc après la reprise, qu'elle ne voyait plus : pas de `1F 01`, la MCU coupe 10 s après son
impulsion ; et le contrôle des verrous se taisait quand il n'en trouvait aucun (grep sans résultat = échec). La
surveillance démarre maintenant à l'entrée en veille.

### Service figé : watchdog du lien MCU (10/11, `power/LinkWatchdog.kt`)

**Le blocage (signalé le 10/11/2026 sur la v183 `f689ba9` ; présent de la v151 à la v196)** : en roulant, le service se fige sans erreur ni
plantage : plus de volume, plus de mode sombre selon les feux (ILL), plus de touches de façade ni du volant, plus rien
de ce qui passe par le service ; « Forcer l'arrêt » puis le rouvrir répare. Le processus vit toujours (même pid,
écran et OBD actifs) ; la MCU envoie encore ses trames sur `ttyS1`, le service ne répond plus (`tx+0`). Cause, dans
le code du boîtier CAN : **deux fils qui s'attendent pour toujours** (interblocage).

- fil `headunit` (celui de la MCU : volume, feux, touches, données CAN) : `CanMonitor.feed` tient le verrou du
  moniteur CAN, appelle l'écouteur des messages, qui appelle `CanBoxLink.onFrame`, qui attend le verrou du lien ;
- fil `can-box` (messages du profil, toutes les 250 ms) : `CanBoxLink.tick` tient le verrou du lien, envoie un message
  (le type de voiture…), et `CanMonitor.recordSent`, qui le note pour l'export, attend le verrou du moniteur.

Il faut qu'un message du boîtier arrive pendant le bref instant où le lien envoie le sien : rare à chaque envoi, mais
avec un boîtier qui parle sans cesse et des envois toutes les quelques secondes, cela finit par arriver en roulant. Un fil
bloqué sur un verrou Java ne s'interrompt pas : seul l'arrêt du processus en sort. Même cycle, plus rare, entre
`CanBoxTalk.rebuild` (changement de profil, vitesse du boîtier) et le moniteur. Introduit en v151 (`ecaa0b2` : ce que
l'autoradio envoie au boîtier noté pour l'export, sous le verrou du moniteur, depuis le fil du lien).

**Correctif à la source (v197)** : plus aucun appel vers l'extérieur sous un verrou (« appels ouverts », la règle
[LCK07-J du CERT](https://wiki.sei.cmu.edu/confluence/spaces/java/pages/88487703/LCK07-J.+Avoid+deadlock+by+requesting+and+releasing+locks+in+the+same+order) :
deux verrous pris dans deux ordres différents = interblocage possible). `CanBoxLink` décide sous son verrou, envoie et
signale les accusés après ; `CanMonitor` décode sous le sien et passe les messages à l'écouteur après, ce qu'il a
envoyé au boîtier a son propre verrou ; `CanBoxTalk` envoie la vitesse du boîtier hors du sien, et ne reconstruit le
lien qu'une fois quand le fil du boîtier et celui de la MCU voient le même changement de profil. Sur un port autre
que la MCU (USB, Bluetooth, série), les écritures passent une à une. Test qui reproduit le blocage
(`core/.../can/CanBoxLinkThreadsTest.kt`) : avec l'ancien code, « deadlock: box thread BLOCKED, head unit thread
BLOCKED » ; avec le nouveau, il passe. Aussi : une tâche périodique du fil `headunit` (lecture des GPIO : marche
arrière, clignotants ; heure vers la MCU ; battement KSW) qui lève une erreur continue (l'exécuteur Java
l'arrêtait pour toujours, sans un mot, à la première erreur :
[`scheduleWithFixedDelay`](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/ScheduledExecutorService.html#scheduleWithFixedDelay(java.lang.Runnable,long,long,java.util.concurrent.TimeUnit)),
« Subsequent executions are suppressed ») ; de même pour le fil `can-box`.

**Watchdog (v197), pour toute autre cause** : comme le watchdog d'Android pour `system_server`
([`Watchdog.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/pie-release/services/core/java/com/android/server/Watchdog.java) :
60 s, `uptimeMillis`, piles des fils puis `Process.killProcess`, rien si un débogueur est branché).

| Surveillé | Battement | Bloqué |
|---|---|---|
| fil `headunit` | une tâche de sa propre file toutes les 5 s (une tâche coincée la retient) | muet plus de 60 s |
| fils `mcu-rx` / `mcu-tx` | chaque tour de leur boucle (lecture ou attente de 200 ms au plus, essais d'ACK compris) | muet plus de 60 s, ou fil terminé (port fermé, erreur d'E/S) alors que le lien tourne |
| fil `main` (v198) | une tâche postée à chaque contrôle (écrans, panneaux par-dessus les applis, appuis longs du volant, caméra de recul) | muet plus de 60 s |
| fil `can-box` (v198), quand il tourne | chaque tick (250 ms) : sans lui, un boîtier Hiworld n'a plus le type de voiture et n'envoie plus de touches | muet plus de 60 s |

Temps éveillé (`CLOCK_MONOTONIC`, comme `SystemClock.uptimeMillis`) : une veille, SoC suspendu, ne compte pas.
Contrôle toutes les 5 s. Au blocage : piles de **tous** les fils dans logcat (étiquette `LibreHU-Watchdog`, 30 appels
par fil), celles des fils surveillés (`headunit`, `mcu-rx`, `mcu-tx`, `can-box`, `can-port`, `main`) et des fils
bloqués (`BLOCKED`) dans le **journal de veille** (Système → Veille → Journal de veille, exportable), puis le processus s'arrête
et Android relance le service (`START_STICKY`, « Scheduling restart of crashed service », puis la garde root en 3 s) ;
au démarrage suivant, « Watchdog: service back N s after its restart » dans le journal. Au plus **3 relances en
10 min** dans un même démarrage du SoC (fichier de préférences `watchdog`, avec le `boot_id` du noyau) : au-delà, le
blocage est seulement écrit (« not again: force stop the service and send this journal »), pour ne pas relancer en
boucle un service qui se bloque de lui-même. Coût d'une relance : quelques secondes sans service, et le son coupé un
instant quand la puce audio est réinitialisée (comme à chaque démarrage du service) ; les réglages sont gardés.

**Depuis v198** : une notification dit chaque relance (« LibreHU service relancé », heure et cause) et, quand les 3
relances n'ont pas suffi, « LibreHU service bloqué » (la toucher ouvre la fiche de l'appli : Forcer l'arrêt). Le
journal de veille et le journal du service sont écrits sur le stockage avant la fin du processus. Le reste de l'audit
des blocages (erreurs perdues des tâches, journal écrit sur le fil MCU, port série), le journal du service et la
lecture de tout cela par LibreHU Helper ou adb : [diagnostics.md](diagnostics.md).

### Ce que fait la MCU après la coupure du contact (firmware `JCST_AC8257_8T7` 2024.08.09, désassemblé le 29/10)

Machine d'alimentation (tâche 100 ms, structure `0x200002B4` ; voir aussi `MCU-tools-app/docs/mcu_firmware.md`) :

| Étape | Adresse | Comportement |
|---|---|---|
| Contact coupé | 0x8005C64 | entrée ACC filtrée 1 s, trame `00 00`, compteur à zéro, état 3 |
| Sans `F1` | 0x8005E80 | indicateur « SoC prêt » (`1F 01`) présent : coupure du SoC à **15 s**, sauf retour du contact (`00 01`, état 2) |
| `F1 n` reçu | 0x8005D34 | durée de veille n × 420 min, **et l'indicateur « SoC prêt » est effacé** |
| Après `F1` | 0x8005E80 | attente de l'entrée PA11 (« SoC en veille ») : dès qu'elle passe à 0, veille ; sinon veille **à 40 s quoi qu'il arrive**. Le retour du contact n'est pas regardé pendant cette attente |
| Veille | 0x8005DA0 | octet `11`, rail PB4 coupé, rail PB5 gardé (mémoire du SoC suspendu), décompte par minute (RTC), batterie basse 20 fois : arrêt complet. Un SoC encore en marche meurt à la coupure de PB4 |
| Retour du contact | 0x8005BC4, 0x8005ED4 | rails rallumés, octet `AC` puis `DD`, **impulsion de 100 ms sur PB2** (touche power), attente de `1F 01` **10 s** ; sinon tout est coupé, puis démarrage à froid |

Conséquences pour la veille : `F1` doit partir avant t+15 s (délai « démarrage moteur » limité à 8 s), le SoC doit
être suspendu avant t+40 s, et `1F 01` doit repartir dans les 10 s après le réveil (détection de la reprise par le
saut d'horloge). Une veille dont le SoC n'est pas suspendu à **t+25 s** se termine par un arrêt propre (`F1 0`, puis
`reboot -p`) plutôt que par la coupure de la MCU (le 28/10, le fsck suivant a réparé des inodes orphelins de /data).
Le réveil stock passe par l'impulsion PB2 (touche power réelle), ce qui explique que `SystemUtil.wakeUp()`
d'ivi-services soit vide. Réglages stock (`/jancar/config/ivi-settings.ini`) : `DeepSleep=ENABLE`, `SmartAccOff=2880`
(min), soit `F1 8` = 56 h. La broche du SoC reliée à PA11 n'est pas identifiée.

### Reboot spontané écran éteint (28/10, analysé)

Écran Android éteint, contact mis, SoC resté réveillé : environ 5 à 6 min plus tard, **reboot par le hang_detect de
MediaTek** (« hang_detect thread counts down -1:10 », puis « exception reboot » ; dropbox `SYSTEM_LAST_KMSG`). Avant,
le thread noyau `fast_disp_composer` (affichage rapide Autochips, `primary_display.c`) écrit « wait VSYNC timeout on
scenario primary_disp » toutes les 100 ms : l'écran est coupé et il attend toujours sa synchro. Le hang_detect se
déclenche quand le watchdog d'Android cesse de le relancer (Android bloqué) ; la cause exacte du blocage n'est pas
dans la fin du journal conservée. ivi-services ne coupait que le rétroéclairage au contact coupé et n'éteignait
l'écran d'Android qu'à l'« ACC long off », juste avant la suspension ou la coupure par la MCU.

En conséquence :
- veille : si le SoC ne s'est pas suspendu **90 s** après l'extinction de l'écran, le service note les wakelocks et
  le `dmesg`, envoie `F1 0` et éteint Android proprement (`svc power shutdown`) plutôt que d'attendre ce reboot ;
- test de suspension : 30 s, shell root de secours sorti du groupe de processus de l'appli (`/acct/cgroup.procs`),
  car un arrêt forcé du paquet tue tout le groupe (« removeLocked: Shouldn't for UID=1000 » d'`AlarmManager` à
  l'extinction de l'écran : un composant de la ROM force l'arrêt des applis système, à identifier par `logcat`) ;
- au démarrage, le journal lit le `SYSTEM_LAST_KMSG` du dropbox et dit comment la session précédente a fini
  (hang_detect, panique, reboot, extinction, coupure d'alimentation) et combien de « wait VSYNC timeout » il y a eu.

Les `system_app_crash` du dropbox à ces moments sont **Google Play Services** (`IllegalArgumentException` en boucle
dans son chargeur de modules), pas LibreHU-service.

Piste noyau (non faite) : dans `fast_disp_composer_thread`, ne pas attendre la VSYNC quand l'affichage est en veille
(`pgc->state == DISP_SLEPT` → `msleep(100)`), ce qui supprime le flot d'erreurs ; sans garantie sur le blocage.
(Faite depuis dans les noyaux LibreHU : 4.9 `3083afcea`, même code en 4.19 : le thread attend la reprise de
l'affichage.)

### Verrouillage contact mis : SoC suspendu pour de bon (21/11, corrigé)

Sous LineageOS 17.1, la touche power ou le double appui sur la barre d'état (verrouillage) éteignait l'écran, puis
l'écran revenait noir rétroéclairé et l'unité redémarrait. Journaux : extinction de l'écran, sortie audio en veille,
puis `PM: suspend entry (deep)` environ 3 s après, plus aucun verrou (`mWakeLockSummary=0x0`) ; expdb au démarrage
suivant : `[pmic_check_rst] AP Watchdog`, `wdt_status 0x2` = `MTK_WDT_STATUS_SPM_RST` (le chien de garde du SPM est
armé en mode reset pendant la suspension, `mtk_spm_suspend.c`). Couper le Wi-Fi et le Bluetooth ne change rien.

Contact mis, rien ne réveille un SoC suspendu : la dalle tactile n'est pas une source de réveil, la touche power passe
par la MCU (UART), la MCU n'est pas prévenue (pas de `F1`) et le minuteur de réveil du SPM est coupé
(`CONFIG_ATC_AOSP_ENHANCEMENT` : `timer_val = 0`). Même constat le 18/11 avec `echo mem` contact mis (et avec le noyau
stock le 29/10). La veille contact coupé marche parce que la MCU est prévenue et réveille le SoC au retour du contact.
Preuve : avec un verrou noyau tenu à la main (`echo lockdiag > /sys/power/wake_lock`), le même verrouillage marche
et la touche power de la dalle rallume l'écran.

Correctif : `Standby` tient un verrou partiel (`PARTIAL_WAKE_LOCK` « LibreHU:ignition-on », permission `WAKE_LOCK`)
tant que le contact est mis (après le délai « démarrage moteur »), puis, contact coupé, jusqu'à ce que la veille soit
prête (`F1` envoyé, stockage écrit) : il est relâché juste avant l'extinction de l'écran de la veille, donc avant
`stopWakelockHolders()`. En mode « rien » (OFF), il reste tenu jusqu'à la coupure du SoC par la MCU (un contact remis
avant les 15 s trouve le SoC éveillé). Le journal note la prise et le relâchement. Android ne suspend donc plus
contact mis : l'écran s'éteint seul, la dalle reste active (`mtk_tpd.sleep_on_blank=0`) et sa touche power le
rallume. Si le processus du service meurt, Android relâche le verrou de lui-même.

Première version (service `b8e0e8d`) : verrou relâché dès que le contact était signalé coupé. Écran déjà verrouillé,
Android suspendait alors le SoC dans la seconde, avant la préparation de la veille (1,5 s plus tard) : pas de `F1`,
la MCU ne le réveillait pas et le coupait à 15 s, même plantage (retour utilisateur du 21/11). Corrigé comme ci-dessus.

À vérifier : écran verrouillé plus de 10 min contact mis (le reboot `hang_detect` du 28/10 venait de cette
situation, avec l'ancien noyau).

### Écran noir à la sortie de veille, sans son ni tactile (30/11, corrigé le 01/12)

Chaîne complète (journaux du 30/11, heure de l'unité Asia/Shanghai) :
1. Veille ratée : le réseau par défaut (partage de connexion USB du téléphone, `eth0`) disparaît à la tentative de
   suspension ; `ConnectivityService` prend alors son verrou « transition réseau » (`ensureNetworkTransitionWakelock()`,
   uid 1000) pour 60 s (`config_networkTransitionTimeout`, AOSP), plus que les 40 s de la MCU : arrêt propre à t+25 s.
   Même chose avec le Wi-Fi connecté (LibreHU-service#4). Correctif dans les ROM (délai de 1 s).
2. Android repart aussitôt, **contact coupé** : MCU muette, puce son et dalle tactile sans alimentation.
3. Le service prenait la valeur par défaut « contact coupé » pour un rapport de la MCU : verrou « LibreHU:ignition-on »
   tenu, veille jamais lancée, écran allumé côté Android pendant 8 h 50.
4. Au contact, l'appui POWER de la MCU (fait pour réveiller un SoC endormi) a éteint cet écran ; `Standby.exit()` ne
   faisait rien sans veille en cours : écran noir.

Correctifs du service (01/12) :
- `onAcc()` seulement quand la MCU a parlé (`mcuOnline`).
- MCU muette depuis le démarrage (5 `PC_READY` sans réponse + 4 s, `HeadUnit.Listener.onMcuSilent()`) : veille sans
  MCU (écran éteint, radios coupées, verrou rendu, pas de `F1`, pas d'arrêt : la MCU ne coupe rien et un arrêt ferait
  seulement repartir Android). Premier rapport « contact coupé » de la MCU au démarrage : veille 10 s après, sauf
  contact mis entre-temps.
- Contact mis sans veille à terminer : 2 s après (le temps de l'appui POWER de la MCU), l'écran est rallumé si Android
  dort (`awake()`), sans jamais envoyer de touche à un Android éveillé.
- Préparation de la veille (LibreHU-service#3) : l'écran s'éteint **avant** que le verrou soit rendu (avant, le SoC
  pouvait dormir entre les deux et l'extinction tombait après le réveil, contact mis) ; si le contact revient pendant
  la préparation, les étapes restantes sont abandonnées et ce qui a été fait est défait (radios, garde QuickBoot,
  écran).
- Journal : les verrous qui empêchent la veille (ceux du système compris) vont aussi dans logcat
  (`LibreHU-Standby`) ; plus de lecture de `/sys/power/wakeup_count` (elle attend tant qu'un verrou est tenu : 10 s
  perdues le 30/11).
- Horloge : celle de la MCU (qui dérive en veille, 43 s le 30/11) ne remplace celle d'Android qu'au-delà de 2 min
  d'écart.

## À vérifier sur l'appareil

- le SoC entre-t-il vraiment en suspension (aucun wakelock qui la bloque) et en sort-il proprement ?
- consommation en veille (à mesurer sur la batterie) ;
- la MCU garde-t-elle `F1` d'un démarrage à l'autre (onglet Outils MCU, trafic) ;
- le délai de démarrage moteur suffit-il (journal : « ACC back before the off delay: ignored »).
