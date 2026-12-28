# 2. Couche matérielle (carte A0_AN, `Platform_AutoChips_8257_Base` / `_8257_37534`)

C'est ce que le nouveau service devra piloter directement. Sources : `platform/AC8257/*.java` [A] et
`libJanCarIVI.so` [N].

## 2.1 Identification de la carte [A]
- Board id lu dans `/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_id` (ex. `A0_AN`).
- Puce audio, règle exacte de `Platform.identifyBoardTypeAC8257` (désassemblée le 23/11/2026, ivi-services 3.0.0 du
  firmware 260729) : préfixe `boardId[0..1]` et 4e caractère.

  | Préfixe | 4e car. | Plateforme | Puce, bus I2C | Entrées Android / radio / AUX / AV | Gains (dB) | Caisson |
  |---|---|---|---|---|---|---|
  | A0, B0, C0, C1, autre | `A` | `Platform_AutoChips_8257_37534` | BD37534, i2c-6 | 11 / 3 / 0 / 0 | 4 / 2 / 5 / 5 | −10 |
  | A0, B0, C0, C1, autre | autre | `Platform_AutoChips_8257_32107` | BU32107 | 16 / 3 / 4 / 4 | 0 / 11 / 5 / 5 | −18 |
  | A1 | `A` | `Platform_AutoChips_8257A1_37534` | BD37534, i2c-6 | 11 / 3 / 0 / 0 | 5 / 13 / 5 / 5 | −5 |
  | A1 | `B` | aucune | — | — | — | — |
  | A1 | autre | `Platform_AutoChips_8257A1_Ak7604` | AK7604, i2c-5, reset GPIO 14 | 16 / 6 / 1 / 1 | 3 / 4 / −2 / −2 | — |
  | D0 | `A` | `Platform_Ac8257D_37534` | BD37534 | comme A0 | comme A0 | −10 |
  | D0 | autre | `Platform_Ac8257D_32107` | BU32107 | comme 32107 | comme 32107 | −18 |

  Section de `ivi-config.ini` : `Audio_A0_AN` (37534, D0 37534), `Audio_A1` (A1 37534, 32107, AK7604). Commun : reset
  de la puce GPIO 168, MCU `/dev/ttyS1`. Dans LibreHU : `core/.../unit/BoardProfile.kt` (`AudioTables`) et les tables `audio/*.json`,
  carte lue dans `jancar_board_id` du noyau (LibreHU, depuis le 23/11/2026 : table du noyau stock, canaux AUXADC 2 et 3) ;
  seule la BD37534 est pilotée, une autre puce n'est pas touchée.
- `boardId[4]` → tuner : `T` → id 6, `W` → id 14, **autre (ici `N`) → -1 = détection automatique** (voir §2.6).
- `isRemove1821` : `AtcMetazone_.readval(65952)` == `0x5A5A5A51` → sens du frein à main inversé.

## 2.2 GPIO [A][N]
Accès par **`/dev/gpios_ioctl`** (module noyau Autochips/Jancar) : `ioctl(fd, cmd, &n)`, l'argument est un
**pointeur** vers le numéro de GPIO. D'après `GPIO::set` / `GPIO::get` de `libJanCarIVI.so` : `0x6B00` = niveau
haut (`set(n, 1)`), `0x6B01` = niveau bas (`set(n, 0)`), `0x6B02` = passage en entrée, `0x6B03` = lecture (niveau
renvoyé par `ioctl`). `get()` fait `0x6B02` puis `0x6B03` : **lire une broche la passe en entrée**, ne jamais lire
une sortie. (Une version précédente de ce document inversait ces codes.) Le nom `GPIOnnn` vaut
simplement le numéro `nnn` (`GPIO::getAC8Index` = `atoi`).

| GPIO | Rôle | Sens / logique |
|---|---|---|
| 2 | **marche arrière (CCD)** | entrée, actif bas |
| 134 | ACC | entrée, actif bas (mais l'ACC est prise sur la MCU, voir §2.3) |
| 5 | rétroéclairage écran | sortie, 1 = allumé |
| 166 | mute ampli | sortie, 1 = muet |
| 167 / 165 | commutateur vidéo SW1 / SW2 | AV 1/11 → (0,0), 31 → (1,0), 32 → (1,1) |
| 7 / 6 | clignotant gauche / droit | entrée, actif bas |
| 110 | alimentation antenne radio | sortie (doublée par la commande MCU `43`) |
| 112 | alimentation / reset tuner | sortie, mis à 1 au démarrage |
| 174 | reset hub USB | impulsion 0 pendant 20 ms puis 1 (à la coupure ACC) |
| 164, 97 | inconnus | mis à 1 au démarrage |

## 2.3 Sources des états véhicule (`get*DetectMode`) [A]
0 = GPIO lu par `CarService`, 1 = trame MCU (protocole `JAC_V1`).

| État | Mode | Source |
|---|---|---|
| ACC | 1 | MCU `00` |
| Marche arrière | 0 | GPIO 2 (+ CAN via broadcast `action_backcar_notification`) |
| Frein à main | 1 | MCU `04` (+ requête `F0 04 00` à chaque ACC) |
| Feux | 1 | MCU `0B` |
| Clignotants | 0 | GPIO 7 / 6 |

## 2.4 Liaison MCU [A]
`/dev/ttyS1`, 115 200 bauds (`[Platform] McuSerialBaudRate`, défaut 115200), protocole id 2 = `JAC_V1`.
Détail : [03-mcu-car.md](03-mcu-car.md) et `MCU-tools-app/docs/mcu_firmware.md`.

## 2.5 I2C [N]
`/dev/i2c-0` à `/dev/i2c-6`, ouverts avec `I2C_SLAVE_FORCE` (0x706) puis écrits par `I2C_RDWR` (0x707)
(`I2C::open` / `I2C::write`). Puce audio **ROHM BD37534 sur `i2c-6`, adresse 0x40** ; tuner sur `i2c-6`
(`mRadioI2CBusIndex = 6`). Registres BD37534 : `MCU-tools-app/docs/ivi_audio.md` §7.

## 2.6 Tuner [A][N]
`RadioDevice.nativeCreate(id, bus 6, resetGpio 112, fmLevelOffset)`. Avec l'id **-1**,
`RadioDevice::getInstance` appelle **`NXPRadio::detect`** (détection d'un tuner NXP sur l'I2C), puis instancie
l'un des pilotes : TEF6638, TEF6686, TEF6692, TEF6856, TDA7786, TDA7708, TSC4745, SI475x, QN8027, CA9636,
MT6631 (ce dernier est vide dans la lib). L'id réel est publié dans **`jancar.radio.id`** : **-1 sur cette unité,
aucun tuner I2C**. La radio est la FM interne MediaTek, pilotée par l'app radio ([06-radio.md](06-radio.md)).

## 2.7 Autres périphériques [A]
| Élément | Valeur |
|---|---|
| Tactile | Goodix gt9xx : `/sys/devices/platform/touch/gt9xx_props`, `/proc/gt9xx_config` |
| Touches | `/dev/input`, périphérique `mtk-tpd` ; télécommande IR `gpio_ir_recv` ; `/dev/ir_tv` |
| G-sensor | `DA228` (mir3da) sur I2C, calibration `persist.sensor.calib` |
| Décodeurs vidéo connus | TW9992, TP2805 (autres cartes) |
| Flux audio Android | navigation = stream 11, TTS = 9, assistant = 14 ; `persist.action.volume.percent` (40) |
| Caméras | HAL Autochips, `vendor/etc/atc_camera_config.xml` : USB id 0, MIPI sub id 2, CVBS id 3, MIPI VC id 8 |
| Recul rapide | géré avant Android ; état `persist.action.fastreverse.state` (défaut `true`) |

## 2.8 Relevés sur l'unité (get.zip) [V]
- **SELinux permissif** (`permissive=1` dans les refus du logcat).
- Droits : `/dev/gpios_ioctl` `crwxrwxrwx root` (label générique `device`) ; `/dev/i2c-0..6` `0777 system`
  (`i2c-1` et `i2c-6` : `mfi_auth_device`) ; `/dev/ttyS1..3` `0666 system`, `ttyS0` `0600 root`.
- Entrées : `mtk-kpd` (touches SoC, event0), `gpio_ir_recv` (IR, event1), `mtk-tpd` (tactile, event2).
- Vidéo : `/dev/video10` seulement.
- Modules : `wmt_drv`, `wlan_drv_gen4m`, `bt_drv`, `gps_drv`, **`fmradio_drv`** (combo MT6631), `fpsgo`.
- Propriétés : `jancar.device.id = A0_AN`, `jancar.radio.id = -1`, `persist.sf.hwrotation = 90`,
  `persist.action.fastreverse.state = false`, `persist.jancar.canversion = H1N5LNF63C-250906`.

## 2.9 Commandes MCU envoyées par la couche plateforme [A]
| Fonction | Trame |
|---|---|
| `setRadioAntennaPower` | GPIO 110 + `43 [0/1]` |
| `setExternalAmpPower`, `setCPUFanPower` | `44 [0/1]` (même commande) |
| `setPowerOffTimerForAccOff(min)` | `F1 [min/60/6]` |
| `queryHandBrakeFromMcu` | `F0 04 00` |
| `PanelLightUtil` | `0F …` (LED de façade) |
| `ScreenRotationUtil` | `45 …` |
