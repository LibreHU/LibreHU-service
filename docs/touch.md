# Dalle tactile : calibration et touches de façade

Onglet **Dalle tactile** de l'app LibreHU. La calibration demande le **root** (`su`). Les touches de façade aussi quand
Android refuse le périphérique d'entrée brut à l'appli ; la ROM LineageOS de l'AC8227L (JCAC10003) le laisse lire, sans
root.

## Matériel

- Dalle Goodix GT9xx, périphérique d'entrée `mtk-tpd` (`/dev/input/event2` sur l'UJC201, retrouvé par nom dans
  `/proc/bus/input/devices`).
- Matrice appliquée par le pilote : `/sys/devices/platform/touch/gt9xx_props`, texte `A B C D E F Div` :
  `x' = (A·x + B·y + C) / Div`, `y' = (D·x + E·y + F) / Div`.
- Identifiant de dalle : 19 premiers caractères de `/proc/gt9xx_config`.
- ivi-services relit `/jancar/config/pointercal.xml` à chaque démarrage (`<node touch="ID"><item id="A">…`) et
  écrit la matrice dans le pilote ; l'appli d'usine de Jancar (`TouchCheckActivity`) écrit d'abord l'identité
  `1 0 0 0 1 0 1` puis le résultat avec `Div = 65536`.

## Calibration

1. 5 cibles (4 coins à 10 % des bords + centre), comme l'outil Jancar.
2. Pour chaque appui : coordonnées **pilote** (lues sur le périphérique brut) et coordonnées **écran** vues par
   Android (`MotionEvent`).
3. `TouchCalibration.solve` mesure la correspondance pilote → écran d'Android (rotation `persist.sf.hwrotation`
   comprise), retrouve les valeurs brutes de la dalle via la matrice en vigueur, et calcule la nouvelle matrice par
   moindres carrés. L'erreur maximale en pixels est affichée.
4. **Essai 20 s** : la matrice est appliquée, des points montrent où arrivent les appuis ; sans « Garder », retour
   automatique à l'ancienne (une calibration ratée ne peut pas rendre l'écran inutilisable).
5. « Garder » : matrice mémorisée par LibreHU et réappliquée à chaque démarrage du service ; sauvegarde de la
   matrice d'origine (bouton « Restaurer la précédente ») ; option pour écrire aussi `pointercal.xml`.

Option « Partir d'une matrice neutre » : si la calibration actuelle est trop fausse pour toucher les coins.

## Dalle absente au démarrage (01/12)

Un démarrage contact coupé trouve la dalle sans alimentation : aucun pilote ne la trouve et `mtk-tpd` n'existe pas
(`Touch reader: touch panel "mtk-tpd" not found`). Les noyaux du 01/12/2026 réessaient à chaque allumage de l'écran et
sur demande (`/sys/module/mtk_tpd/parameters/retry_probe`, `docs/TOUCH.md` du noyau). À chaque allumage de l'écran,
si la dalle manque, le service fait cette demande, attend jusqu'à 6 s, puis réapplique la calibration et relance la
lecture des touches de façade (`TouchPanel.recoverIfMissing()`). Android prend le périphérique tout seul.

## Touches de façade

Les boutons sérigraphiés autour de l'écran sont des zones de la dalle **hors de l'affichage** : Android ignore ces
appuis, il faut lire `/dev/input/eventN` directement (ou par `su -c cat`). Chaque zone : position brute, rayon, action
d'appui court, action d'appui long **ou** répétition tant qu'on appuie (volume).

**Taille des enregistrements** : 24 octets pour un programme 64 bits (AC8257), 16 pour un programme 32 bits (AC8227L)
([`struct input_event`](https://github.com/torvalds/linux/blob/master/include/uapi/linux/input.h)). Jusqu'au 24/12/2026
le service lisait toujours 24 octets : aucune touche de façade ne répondait sur les autoradios 32 bits. Le journal dit la
taille prise : `LibreHU-Touch: Touch reader: /dev/input/event2, records of 16 bytes`.

Actions : accueil, retour, applis récentes, volume ± / muet (puce audio via le service, sinon volume média
d'Android), lecture / pause, suivant, précédent, éteindre l'écran, ouvrir une appli, code de touche Android
quelconque. Retour / récentes / écran / code de touche passent par `input keyevent` en root (`INJECT_EVENTS` est
une permission système).

**Sans root** (ROM de l'AC8227L) : retour, accueil, applis récentes et menu power d'Android passent par le service
d'accessibilité `PanelLayerService`
([`performGlobalAction`](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#performGlobalAction(int))),
que la ROM active elle-même. Éteindre l'écran et les codes de touche quelconques demandent toujours le root. C'est voulu
pour l'écran : la dalle de l'AC8227L s'endort avec lui, aucune touche ne pourrait le rallumer. Refus au journal :
`LibreHU-Touch: Key N not sent: no root`.

Actions de LibreHU Launcher (par intent, le launcher les déclare) : menu power (`org.librehu.action.POWER_MENU`),
tiroir d'applis (`ALL_APPS`), écran de verrouillage (`LOCK`), horloge de veille (`STANDBY_CLOCK`). Luminosité ± :
réglage Android par pas de 1/10 (luminosité auto coupée), via WRITE_SETTINGS ou root.

**Bouton power d'Android** (13/11/2026) : « Bouton power » (appui court de `KEYCODE_POWER` : éteint l'écran, ou le
rallume) et « Bouton power maintenu » : `input keyevent --longpress KEYCODE_POWER`, que l'`PhoneWindowManager`
d'Android 9 traite comme un appui long (drapeau `FLAG_LONG_PRESS` -> `powerLongPress()`) : **menu power d'Android**
(au lieu de celui de LibreHU Launcher). A choisir pour l'appui long de la touche power de façade.

**Écran éteint** : seule une zone portant une action power (bouton power, bouton power maintenu, menu power, éteindre
l'écran) rallume l'unité (`KEYCODE_WAKEUP`), d'un appui court ou long ; les autres zones ne font rien tant qu'Android
dort (pas de volume ni de source changés dans le noir). Avec le mapping d'usine, c'est la touche « muet / power »
(586, -46) : son appui long est le menu power. Le noyau LibreHU garde la dalle active écran éteint et la
resette au rallumage (`mtk_tpd.c`, depuis `f8336f938` ; le noyau r151 la gardait active sans ce reset : tactile mort
au rallumage) ; `mtk_tpd.sleep_on_blank=1` remet le sommeil du stock. Les touches du volant (CAN) ne sont pas filtrées.

**Mapping d'usine** (activé par défaut au premier démarrage, et bouton « Mapping d'usine ») : les boutons de
`/jancar/config/touch_key.xml` (sinon celui de l'UJC201), avec leur rayon et leur durée d'appui long (`ActiveTime`) :

| Bouton (x, y) | Appui | Appui long |
|---|---|---|
| (586, -46) | muet | menu power |
| (511, -53) | accueil | tiroir d'applis |
| (406, -48) | retour | lecture / pause |
| (326, -55) | volume + | suivant |
| (226, -51) | volume - | précédent |
| (132, -52) | luminosité + | — |
| (55, -35) | luminosité - | — |

Les deux derniers boutons (luminosité) n'avaient pas d'action LibreHU et leurs zones se chevauchent (rayon 40,
centres à 79 points) : un appui va maintenant à la zone dont le centre est le plus proche. La lecture des touches est
activée par défaut quand ivi-services est désactivé.

Pour ajouter une touche : activer la lecture, « Ajouter une touche », puis **maintenir le bouton de façade appuyé
2 s** jusqu'à la fin de la barre de progression ; choisir l'action, « Tester ». Le service ne retient qu'un appui
commencé après l'ouverture de la fenêtre, tenu 2 s sans bouger de plus de 40 points, et prend la position médiane
(`core/.../touch/TouchHoldLearner.kt`) : l'appui sur le bouton « Ajouter » de l'écran, ou un doigt qui glisse, n'est
plus pris pour la touche (c'était le défaut de l'ancien « Ajouter le dernier appui »). Pendant l'apprentissage, les
touches existantes ne déclenchent pas leur action. « Réapprendre la position » refait la même chose pour une zone
existante.

**Conflit** : ivi-services gère aussi ces zones (`/jancar/config/touch_key.xml`). Tant qu'il tourne, laisser l'option
désactivée ou vider ses zones, sinon chaque appui déclenche deux actions.
