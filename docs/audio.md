# Audio: the ROHM BD37534 sound processor

*Français plus bas.*

LibreHU-service drives the BD37534 of the A0 / A1 / B0 / C0 / C1 / D0 "…A" boards over I2C (`/dev/i2c-6`,
address 0x40), with its own driver (`core/.../audio/Bd37534.kt`, native I2C in `app/src/main/cpp/librehu_hw.c`);
Jancar's `libJanCarIVI.so` is not used. Only one program may write to the chip: it cannot be read back (the
datasheet documents write transfers only, slave address 80h with R/W = 0), so the service keeps the only record of
its state, and it does not start while Jancar's `com.jancar.services` is enabled.

## What the chip does, what Jancar used, what LibreHU drives (API 10)

| Feature (datasheet) | Jancar firmware | LibreHU |
|---|---|---|
| Subwoofer low-pass 55 / 85 / 120 / 160 Hz or off (0x02) | 120 Hz, fixed | chosen in the Audio tab (default 120 Hz) |
| Subwoofer phase 0° / 180° (0x02 bit 7) | function in the library, never called | 0° / 180° |
| Subwoofer output: low-pass, copy of the front or of the rear (0x02 bits 5..4) | low-pass | the three |
| Level of each output FL, FR, RL, RR, sub, +15..-79 dB (0x28..0x2C) | balance / fader; subwoofer = board base (A0 -10 dB, A1 -5 dB) + level | balance / fader + own level of each speaker (-20..+6 dB) |
| Bass / middle / treble ±20 dB in 1 dB steps (0x51, 0x54, 0x57) | used | 1 dB steps |
| Centre frequency and Q: bass 60/80/100/120 Hz Q 0.5-2; middle 0.5/1/1.5/2.5 kHz Q 0.75-1.5; treble 7.5/10/12.5/15 kHz Q 0.75/1.25 (0x41, 0x44, 0x47) | 80 Hz Q 1, 1.5 kHz Q 1, 12.5 kHz Q 0.75 at start-up; then `AudioSetEQBand` (`setParam` codes 1003 / 1004 / 1005) picks one of the first three frequencies of each band with a fixed Q (bass 1.5, middle 1.25, treble 1.25); `setBassFreq` / `setLowSetup`... are dead code | chosen per band (defaults = Jancar's) |
| Loudness 0..+20 dB, centre 250/400/800 Hz, high cut 1..4 (0x03, 0x75) | gain only (800 Hz) | the three |
| Input gain 0..+20 dB (0x06) | +4 dB (A0), +5 dB (A1) | 0..+20 dB, 0 by default |
| Volume +15..-79 dB (0x20) | 41-step curve, top +5 dB | same curve + a maximum step the controls reach |
| Mixing input, soft mute, pop-free switching | used | used |
| Level meter (analogue pin 17 LOUT) | not used | not reachable over I2C |

Not in the chip: delay per speaker, high-pass on the front / rear outputs, equaliser per output.

### Checked against Jancar's `AudioBD37534` (libJanCarIVI, read statically)

Same values as LibreHU: init (01h B7h, 02h 00h, 03h 11h, 41h 11h, 44h 21h, 47h 20h, 30h FFh, 2Ch 00h, 75h 00h,
then volume and balance 30 / 30), volume 20h = 80h - dB (at most +15 dB, ivi-services' 41-step curve), soft mute
06h = gain | 80h, input 05h = input | 80h, mixing 30h (at most +7 dB, FFh = off), bass / middle / treble 51h / 54h /
57h = 2n - 20 (negative 80h | gain), subwoofer on / off (2Ch then 02h, 150 ms), loudness 75h.

Aligned with Jancar (service after 7d9b062): the subwoofer level starts at the board's base (Jancar's
`setSubWooferBaseValue`: A0 boards -10 dB, A1 boards -5 dB; LibreHU had -5 dB everywhere, so A0 subwoofers were
5 dB louder than Jancar's); stored levels are moved up once (+5 on A0) so the subwoofer sounds as before, and the
range is now 0..20 (A0: -10..+10 dB). Balance / fader: 30 - distance truncated as Jancar (was rounded, one step of
difference on diagonal positions).

Not copied: Jancar adds the loudness value to the master volume (everything gets louder, not only the bass) and a
per-source pre-volume from `/jancar/config/ivi-config.ini`.

"Tone managed by ViPER4Android" keeps the chip's bass, middle, treble and loudness flat (the values are kept) so
the sound is not equalised twice.

## API 10

`ILibreHuService.getAudioAdvanced()` / `setAudioAdvanced(Bundle)`: keys `bassDb`, `middleDb`, `trebleDb`,
`bassFreq`, `bassQ`, `middleFreq`, `middleQ`, `trebleFreq`, `trebleQ` (Q ×100), `loudness`, `loudnessFreq`,
`loudnessHicut`, `subCutoff` (0 = off), `subPhase180`, `subOutput` (0 low-pass, 1 front, 2 rear), `trims` (int[4]),
`maxVolume`, `toneByViper`, `supported` (a driver runs), `driver` ("BD37534", "BU32107" or ""), BU32107 boards:
`bu32107Driver` (experimental driver on; setting it restarts the hardware), `bu32107` (`Bu32107Settings.encode()`),
`testNoise` (0 off, 1 pink, 2 white, not stored); AK7604 boards: `ak7604Driver`, `ak7604` (`Ak7604Settings.encode()`). `getTone` / `setTone` keep the 2 dB steps of API 1-9.

## No sudden loud sound (29/12)

Audio page, "No sudden loud sound". In the sound processor (or in the MCU that holds the volume), so that the radio and
the AUX input follow too.

- **Volume climbing back after a standby** (`HeadUnit.climbVolume`): from a quarter of the volume to the whole of it, in
  2, 4 (default) or 8 s, or at once. Again when the music starts within a minute after the wake up. A volume key pressed
  meanwhile only moves the end of the climb. Not at a cold start.
- **Question before a loud volume** (`core/audio/LoudGuard`, `VolumeSafety`, `overlay/LoudWarning`): once per drive, the
  volume stops at the level chosen (30 of 40 by default) and a panel asks, 6 s at most. "Turn it up", or the volume key
  again after one second, raises it; no answer keeps the level. "Don't ask again" switches the question off; the Audio
  page switches it on again.

Same idea as Android's own warning (`SafetyWarningDialog`: a second press on the volume key confirms), which only looks
at headphones.

## After a start with the ignition off (01/12)

The MCU cuts the sound processor's supply with the ignition. Its start-up sequence (`SoundProcessor.init()`, any chip:
BD37534, BU32107, AK7604) now runs again at each power on that follows a power off, and whenever the last one failed
(30/11: Android started with the ignition off, `init: false`, then no sound at all): 3 tries 1 s apart, muted
meanwhile, then every setting written again. The screen-on re-init after a standby is skipped when the power on did it
less than 10 s before.

## Other chips

The board is identified by the kernel node `/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_id`
(kernels `stable-4.9.337` and `rc-4.19.325`); each chip gets its own driver, never another chip's commands.

### ROHM BU32107 (experimental, off by default)

`core/.../audio/Bu32107.kt`, written from the ROHM datasheet **BU32107EFV-M Rev.001 (07.Apr.2017)**. Jancar's
`libJanCarIVI.so` (`AudioBU32107`, `BU32107_Init`) was read statically (disassembly, never run) only for the
board wiring. Not tested on a real board: the driver runs only once "Experimental BU32107 driver" is turned on in the
Audio page (`PREF_BU32107`; the service restarts its hardware).

- **Bus**: `/dev/i2c-6`, slave 80h (7-bit 0x40), 16-bit select address, address auto-increment (new native
  `i2cWriteBlock`). Android's audio arrives **digitally** (I2S 16 bits on the D-1 pins, Digital Input1); radio and AUX
  through the ADC (Single4 / Single5, input gain 0..36 dB); the subwoofer leaves on the SL and SR faders.
- **Jancar's init checked against the datasheet**: every value is legal and in the datasheet's order (System Reset
  `FEFE=81`, Initial Setup with RAM clear `0001=CC` then `0C`, Test A..F = `00 C0 00 C0 34 05` as required, fader
  inputs `0102=20` meeting the digital-mixing rule, fixed bits kept). Its encoders are right (fader `80h | 32-dB`,
  -inf at -80 dB and below; digital attenuator `64-2·dB`, capped at -79 dB though the chip reaches -95.5 dB). Jancar
  runs the EQ and the front high-pass with its own biquad coefficients ("Direct Coef Set"); LibreHU uses the chip's
  Table mode everywhere, so no coefficient can be wrong.
- **Driven** (Jancar used only part of it): 13-band graphic EQ ±24 dB (2 dB steps, Q 4.7 or 2.2, rear same or
  separate, EQ headroom pre/post scaler), 3-band tone ±12 dB with bass 40/63/100/160 Hz, middle 400/630/1k/1.6k,
  treble 2.5k/4k/6.3k/10k, loudness 0..15 dB with its two corners and high boost, front and rear high-pass
  25..250 Hz 2nd/4th order and phase, subwoofer low-pass 25..250 Hz 2nd/4th order and phase, subsonic high-pass
  20..200 Hz, P2Bass front / rear (0..12 dB, 54..214 Hz), **time alignment** of FL, FR, RL, RR and subwoofer
  (0..21.3 ms, 1/48 ms steps), volume on the digital attenuators (0.5 dB), balance / fader / speaker levels / sub level
  on the analog faders (positive levels by the digital boost), Android over AUX (D-1 to Input3, DAC digital mixing),
  pink / white **test noise** of the chip (REW, RTA).
- **Jancar's own functions, decoded and driven too** (Direct Coef Set, datasheet "Filter Coefficient Direct Setup":
  32-bit S4.27 coefficients b0, b1, b2, a1, a2 big-endian after a selector, y = b0x + b1x1 + b2x2 + a1y1 + a2y2):
  - **parametric EQ** (`BU32107_SetEqCoef` / `BU32107_CoefGetEq`): 13 bands, or 16 with bass / middle / treble used as
    bands (selector 2Dh / 2Eh / 2Fh), each with its frequency, Q and gain; Jancar's peaking (A = 10^(g/40), bandwidth
    narrowed by the gain: alpha = sin w · 10^(|g|/40) / 2Q), `F2Hex` = x × 2^27 truncated; every one of the 16
    biquads is written (unused ones flat), since a cleared coefficient RAM would be silent; back to the graphic EQ,
    the bands are made front / rear common first (datasheet);
  - **speaker high-pass at any frequency 20..250 Hz** (`BU32107_SetupIIRFilter`, its `Coef_Hpf_Array` of 231
    biquads): HPF A / HPF B of front and rear (selectors 0..3 of 1100h), 4th-order Butterworth or 2nd order, phase by
    inverting HPF A; Jancar's fixed `SetupHfpCeof` is a 1 Hz high-pass (flat);
  - **surround** (`BU32107_SetupIIRSurroundStrength`, `ThroughGainCoefTable` = -20..+20 dB): IIR A / B (selectors 6 /
    7) as gains, 0709h bit 7;
  - **spectrum analyser** (`BU32107_GetSpectrum`): one transfer writing D0h 00h A0h 00h then reading 32 bytes =
    16 bands of 16 bits (|v| / 32768), shown on the Audio page (API key `spectrum`).
  Jancar quirks not copied: its 16-band mode adds +12 dB to the 20 Hz band; `SetupLoudnessCoef` and the sub IIR write
  zeros that are never used (loudness and subwoofer stay in Table mode, as in Jancar).
- **S/PDIF** of Digital Output1 (0013h..0015h, 0201h, 0207h): on / off (Jancar: on, pins C-1), the pair it sends
  (FL/FR, RL/RR, SL/SR), word length 24 / 20 / 16 bits, channel status (copyright, pre-emphasis, clock accuracy,
  category code). Whether the board wires it to a connector is not known.
- **Not driven**: BEEP generator (Android plays the key sounds).

### AKM AK7604 (experimental, off by default)

`core/.../audio/Ak7604.kt`, rebuilt from Jancar's `Ak7604_*` functions in `libJanCarIVI.so` (read statically, never
run). The AK7604 is a programmable DSP: the service loads **Jancar's own DSP program** into it, shipped in
`app/src/main/assets/ak7604/` with the project owner's permission (provenance and SHA-256 in its README; the service
refuses other files). AKM publishes only a product brief of the chip; Jancar's commands match the AK7755 datasheet of
the same family: control registers `C0h 00h reg val` / `40h 00h reg`, program `B8h` (40-bit words) and coefficients
`B4h` (24-bit) while the DSP is held in reset, 50 words per transfer, then the chip's CRC (`72h`, CRC-16/XMODEM)
compared, coefficients while running `80h..8Fh` + `A4h`.

- **Init** (Jancar's): reset pin (GPIO 14) high / low / high, id register C0h = 04h, DSP stopped (02h bit 7,
  A3h bits 2..0), 164 control registers, program, coefficients, DSP started, speaker high-pass and P2Bass flat,
  subwoofer pre-gain -10 dB; muted.
- **Driven, as Jancar's code does it** (every setting of the program):
  - master volume (CRAM C8h, 24-bit Q3.21 gain); input mixer ADC 18h/1Ah, I2S 19h/1Bh (Android -6 dB as Jancar;
    Android over AUX keeps -6 dB); AUX on the analog selector 8Dh = input × 2;
  - input gains (`Ak7604_SetInputGain`): Android = DAC volumes 83h..86h = (12 - dB) × 2; analog = ADC volumes
    8Bh/8Ch = (24 - dB) × 2 (board profile: AUX -2 dB) and DAC volumes at 0 dB; mute = register 89h (70h / 00h);
  - speaker levels DAh (FL), DDh (FR), EAh (RL), EDh (RR) with Jancar's balance / fader rule (each speaker takes
    max(balance, fader) distance on 0..60: 0 dB up to 30, -1 dB per step, 60 = off) plus the speaker levels;
  - time alignment of FL, FR, RL, RR (`_SetDelayCmd`): delay lines D8h, DBh, E8h, EBh, address = line length
    05A000h, address + 1 = (1440 - round(ms × 48)) << 8, 0..30 ms (`Ak7604_DelayDefault` = no delay);
  - EQ (`Ak7604_SetEq`): 32 peaking biquads at 22h + 5 × band, Jancar's 16 bands (31 Hz..16 kHz, mode 0) or 32
    bands (third octave 20 Hz..20 kHz, mode 1); Jancar's address table has 4 more entries (14h, 19h, 1Fh, 28h) that
    point into other blocks, never written here;
  - loudness (`set_loudness`): low shelf 320 Hz (CEh) and high shelf 2 kHz (D3h), Q 0.707; Jancar's "on" = +3 / +2 dB,
    here 0..15 dB with the high shelf at two thirds;
  - subwoofer level 11Ch, low-pass 115h (phase 180° by inverting the numerator), subsonic high-pass 110h, pre-gain
    FEh = -10 dB; speaker high-pass front E3h / rear F3h (Q 0.78); P2Bass low shelf front DEh / rear EEh (Q 0.78).
  - Filters: Jancar's `AK7604_GetIIRCoefData` / `ComperFilter_GetDataHexN` (the same code): RBJ biquads at 48 kHz,
    written b2, b1, -a2, -a1, b0 (÷ a0) in Q2.22, five words per `84h` write.
- The address map was cross-checked: no two blocks overlap (EQ 22h..C1h, volume C8h, loudness CEh..D7h, delays and
  speaker levels D8h..EDh, P2Bass / high-pass EEh..F7h, subwoofer 110h..11Ch).
- Not tested on a board: the driver runs only once "Experimental AK7604 driver" is on (`PREF_AK7604`).

---

# Audio : la puce son ROHM BD37534

LibreHU-service pilote la BD37534 des cartes « …A » (bus I2C 6, adresse 0x40) avec son propre pilote, sans la
bibliothèque `libJanCarIVI.so` de Jancar. La puce ne se relit pas : un seul programme doit l'écrire (le service),
et il ne démarre pas tant que `com.jancar.services` est actif.

Ajouté par rapport au logiciel Jancar (onglet Audio, appli téléphone, API 10) : coupure du caisson 55 / 85 / 120 /
160 Hz ou sans filtre, phase 0° / 180°, sortie caisson filtrée ou copie de l'avant / de l'arrière, niveau de chaque
haut-parleur en plus de la balance et du fader, fréquence centrale et largeur (Q) des graves / médiums / aigus avec
des pas de 1 dB, fréquence et coupe-aigus du loudness, gain d'entrée jusqu'à +20 dB, volume maximal, et
« Tonalité gérée par ViPER4Android » (tonalité et loudness de la puce à plat). Absent de la puce : retard par
haut-parleur, passe-haut des sorties avant / arrière.

## Autres puces

### ROHM BU32107 (expérimental, éteint par défaut)

Pilote écrit d'après la fiche ROHM BU32107EFV-M Rev.001 ; la bibliothèque Jancar n'a servi qu'au câblage de la carte
(lecture statique). Pas testé sur une vraie carte : il ne tourne qu'avec « Pilote BU32107 expérimental » activé
(onglet Audio). L'init de Jancar est conforme à la fiche (valeurs légales, ordre reset → effacement RAM → réglages →
faders). LibreHU pilote en plus : égaliseur 13 bandes ±24 dB, fréquences de tonalité, passe-haut avant / arrière,
passe-bas et subsonique du caisson (2e/4e ordre, phase), P2Bass, alignement temporel par haut-parleur, bruit rose /
blanc de test. Fonctions propres à Jancar aussi décodées et pilotées (coefficients directs S4.27) : égaliseur
paramétrique 13 / 16 bandes (fréquence, Q, gain par bande, calcul de Jancar), passe-haut à fréquence libre 20..250 Hz,
surround IIR A/B (-20..+20 dB), analyseur de spectre 16 bandes (lecture de la puce), sortie S/PDIF (marche, paire
envoyée, résolution, statut de canal). Non piloté : bip.

### AKM AK7604 (expérimental, éteint par défaut)

Pilote refait d'après les fonctions `Ak7604_*` de Jancar (lecture statique). Le service charge dans la puce le
**programme DSP de Jancar** (`app/src/main/assets/ak7604/`, publié avec l'accord du propriétaire du projet, empreintes
vérifiées), puis vérifie le CRC de la puce. Tout le programme est piloté comme le fait
Jancar : volume, sourdine, source, gains d'entrée (ADC / DAC), balance / fader / niveau des haut-parleurs (règle de
Jancar), égaliseur 16 bandes (celles de Jancar) ou 32 bandes (tiers d'octave), loudness (étagères 320 Hz / 2 kHz),
alignement temporel des 4 haut-parleurs (0..30 ms), niveau, passe-bas (phase) et subsonique du caisson, passe-haut
avant / arrière, P2Bass avant / arrière. Pas testé sur une carte : ne tourne qu'avec « Pilote AK7604 expérimental »
activé.

### BD37534 comparé à Jancar

Valeurs identiques à Jancar : init, volume, sourdine, entrée, mixage, tonalités, caisson marche / arrêt, loudness.
Alignés sur Jancar : niveau du caisson à partir de la base de la carte (A0 -10 dB, A1 -5 dB ; LibreHU mettait -5 dB
partout, le caisson des cartes A0 était 5 dB plus fort), niveaux enregistrés relevés une fois (+5 sur A0) pour garder
le même son, plage 0..20 ; balance / fader tronqués comme Jancar. Correction : Jancar règle bien la fréquence des
tonalités (`AudioSetEQBand`, 3 des 4 fréquences, Q fixe) ; la phase du caisson n'est jamais utilisée. Non copiés : le
loudness ajouté au volume principal et le pré-volume par source d'`ivi-config.ini`.
