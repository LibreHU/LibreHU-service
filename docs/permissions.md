# Autorisations du service

Le service a besoin de quelques autorisations d'Android pour toutes ses fonctions. Code : `app/.../perm/Permissions.kt`
(liste et demande), `ui/PermissionsCard.kt` (carte de l'accueil, étape de la configuration rapide), `MainActivity`.

| Groupe | Autorisations | Depuis | Sert à |
|---|---|---|---|
| Superposition | `SYSTEM_ALERT_WINDOW` (spéciale) | Android 6 | panneau du volume, panneau d'état, vue de recul par-dessus les applis |
| Position | `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` | Android 6 | heure GPS, test GPS ; recherche Bluetooth avant Android 12 |
| Position en permanence | `ACCESS_BACKGROUND_LOCATION` | Android 10 | heure GPS sans écran LibreHU ouvert |
| Appareils à proximité (Bluetooth) | `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` | Android 12 | téléphone, musique, appels |
| Appareils à proximité (Wi-Fi) | `NEARBY_WIFI_DEVICES` (`neverForLocation`) | Android 13 | point d'accès, appareils Wi-Fi |
| Contacts et appels | `READ_CONTACTS`, `READ_CALL_LOG` | Android 6 | répertoire et appels récents du téléphone |
| Notifications | `POST_NOTIFICATIONS` | Android 13 | état du service, rappel des autorisations |
| Réglages système | `WRITE_SETTINGS` (spéciale) | Android 6 | luminosité et mode nuit selon les feux |

## Qui les accorde

1. **ROM LineageOS LibreHU** : toutes, sans aucune demande (`default-permissions-librehu.xml` au premier démarrage,
   puis `librehu_grants.sh` à chaque démarrage : toutes les permissions dangereuses demandées par l'appli, et les
   autorisations spéciales par `appops`). La carte n'apparaît jamais.
2. **Root** (Magisk, KernelSU…) : le service se les accorde au démarrage (`pm grant`, `appops set … allow`), après
   avoir attendu root jusqu'à 2 minutes (premier démarrage).
3. **Sinon** : notification « LibreHU a besoin d'autorisations » ; à l'ouverture de l'appli, une boîte de dialogue
   demande toutes les autorisations ordinaires manquantes. La position en permanence (Android 11+ : page des
   Réglages) et les autorisations spéciales (page des Réglages) se demandent depuis la carte de l'accueil, une ligne
   par groupe avec sa raison et « Autoriser ». Une autorisation refusée pour de bon (Android ne montre plus la boîte
   de dialogue) ouvre la page de l'appli dans les Réglages.

## Panneaux par-dessus l'écran verrouillé

Avec « afficher par-dessus les autres applis » seule, Android cache les panneaux (volume, luminosité, menu son, voyants
du véhicule, vue de recul) dès que l'écran est verrouillé ou que l'économiseur d'écran tourne : le type de fenêtre
`TYPE_APPLICATION_OVERLAY` est sous ces deux écrans (niveau 12, contre 13 ou 14 pour l'économiseur et 17 pour l'écran
verrouillé :
[Android 9](https://github.com/LineageOS/android_frameworks_base/blob/lineage-16.0/services/core/java/com/android/server/policy/WindowManagerPolicy.java),
[Android 10](https://github.com/LineageOS/android_frameworks_base/blob/lineage-17.1/services/core/java/com/android/server/policy/WindowManagerPolicy.java)),
et `canBeHiddenByKeyguardLw` masque tout ce qui est sous l'écran verrouillé.

Le seul type au-dessus qu'une appli puisse utiliser sans la signature d'Android est
[`TYPE_ACCESSIBILITY_OVERLAY`](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#TYPE_ACCESSIBILITY_OVERLAY)
(niveau 30), réservé à un service d'accessibilité. Le service en déclare un, `overlay/PanelLayerService` : aucun
évènement demandé, contenu de l'écran non lisible (`res/xml/panel_layer_service.xml`). Il sert aussi, sans root, aux
touches Retour, accueil, applis récentes et menu power (`docs/touch.md`).

- **Option** : Affichage → Écran verrouillé, active par défaut (aussi dans l'appli du téléphone). Désactivée, les
  panneaux reprennent le type habituel.
- **ROM LineageOS LibreHU** : `librehu_grants.sh` active à chaque démarrage les services d'accessibilité des applis
  LibreHU ; rien à faire.
- **Root** : le service l'active lui-même, au moins 3 minutes après l'allumage (la liste d'Android est commune à
  toutes les applis : le script de la ROM l'écrit d'abord), en gardant les services déjà actifs.
- **Sinon** : bouton « Autoriser » de la carte, puis « Panneaux LibreHU sur l'écran verrouillé » dans les réglages
  d'accessibilité d'Android.
- Service arrêté par Android : les panneaux reviennent aussitôt au type habituel, la vue de recul comprise.
- Au-dessus de tout, la vue de recul couvre aussi la barre d'état et la barre de navigation. Un écran éteint le reste.

Limite : sur Android 13+, sans l'autorisation des notifications, la notification ne peut pas s'afficher ; la demande
se fait alors à la prochaine ouverture de l'appli.

Ajouter une permission au manifeste : la ROM LibreHU l'accorde d'elle-même (le script lit les permissions demandées).
Ne jamais l'ajouter à `default-permissions-librehu.xml` d'une version d'Android qui ne la connaît pas (le système ne
démarre plus).
