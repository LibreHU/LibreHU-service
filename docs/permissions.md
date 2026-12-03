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

Limite : sur Android 13+, sans l'autorisation des notifications, la notification ne peut pas s'afficher ; la demande
se fait alors à la prochaine ouverture de l'appli.

Ajouter une permission au manifeste : la ROM LibreHU l'accorde d'elle-même (le script lit les permissions demandées).
Ne jamais l'ajouter à `default-permissions-librehu.xml` d'une version d'Android qui ne la connaît pas (le système ne
démarre plus).
