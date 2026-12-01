# Raccourcis de l'appli (LibreHU-service#2)

Appui long sur l'icône du service, ou favoris d'Open Headunit (onglet « Raccourcis », `LauncherApps.getShortcuts()`).
Raccourcis statiques (`res/xml/shortcuts.xml`), dans cet ordre :

| # | Raccourci | Effet |
|---|---|---|
| 1 | Bluetooth visible 2 min | l'unité est visible et appairable 120 s (`setDiscoverable(120)`) |
| 2 | Téléphone | déconnecte le téléphone relié ; sinon connecte le dernier utilisé (ou le premier appairé) |
| 3 | Source audio Android / AUX | bascule l'entrée de la puce son |
| 4 | Jour / nuit | passe au mode affiché inverse et le garde (clair ou sombre fixe) |
| 5 | Bluetooth voiture | ouvre la page Bluetooth |
| 6 | Écran éteint | `KEYCODE_SLEEP` (root) |
| 7 | Audio de l'autoradio | ouvre la page Audio |
| 8 | Écran et lumières | ouvre la page Affichage |
| 9 | Autoradio | ouvre la page Système |

Android limite le nombre de raccourcis par appli : **5 sous Android 9 (LineageOS 16.0), 10 sous Android 10, 15 à
partir d'Android 11** (`ShortcutService`) ; les suivants sont ignorés, d'où l'ordre. Les actions passent par
`shortcuts/ShortcutActivity` (non exportée : un lanceur démarre un raccourci au nom de l'appli), qui les transmet au
service puis se ferme. Libellés dans les 20 langues ; les pages reprennent ceux des entrées des Paramètres d'Android.
