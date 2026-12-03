package org.librehu.service;

import android.os.Bundle;

import org.librehu.service.ILibreHuCallback;
import org.librehu.service.bt.ILibreHuBluetooth;

/**
 * Public API of LibreHU-service (bind with action org.librehu.service.BIND, package org.librehu.service).
 * Access: LibreHU apps (org.librehu.*) are allowed automatically; any other app gets a SecurityException until the
 * user allows it (notification, or LibreHU-service → Diagnostic → Access to the service).
 *
 * Vehicle flags: see the FLAG_* constants of org.librehu.service.LibreHu.
 * Ranges: volume 0..getMaxVolume(), tone 0..20 (10 = flat), balance/fade 0..60 (30 = centre, balance 0 = left,
 * fade 0 = front), loudness 0..20 dB, subwoofer level 0..getAudioAdvanced "subMaxLevel" (dB = "subBaseDb" + level).
 * getTone/setTone keep the 2 dB steps of API 1-9; the 1 dB gains and every other setting of the chip are in
 * getAudioAdvanced (API 10).
 */
interface ILibreHuService {
    int getApiVersion();

    /** Human readable state of the hardware link (for diagnostics). */
    String getStatus();

    String getMcuVersion();
    int getVehicleFlags();

    int getVolume();
    int getMaxVolume();
    void setVolume(int step);
    boolean isMuted();
    void setMuted(boolean muted);

    /** [bass, middle, treble] */
    int[] getTone();
    void setTone(int bass, int middle, int treble);

    /** [balance, fade] */
    int[] getBalanceFade();
    void setBalanceFade(int balance, int fade);

    int getLoudness();
    void setLoudness(int level);

    boolean isSubwooferOn();
    int getSubwooferLevel();
    void setSubwoofer(boolean on, int level);

    boolean isExternalAmpEnabled();
    void setExternalAmpEnabled(boolean enabled);

    /** Raw frame to the MCU (JAC_V1 command and data, framing and checksum added by the service). */
    void sendMcuFrame(int cmd, in byte[] data);

    /** Bytes to the CAN box (MCU command 0x10). */
    void sendCanData(in byte[] data);

    void registerCallback(ILibreHuCallback callback);
    void unregisterCallback(ILibreHuCallback callback);

    // --- API 2 (new methods go at the end to keep the transaction numbers of older clients) ---

    /** Radio antenna power (GPIO 110 + MCU 0x43), requested by the radio app while it plays. Cut at ACC off. */
    void setRadioAntenna(boolean on);
    boolean isRadioAntennaOn();

    // --- API 3 ---

    /** Bluetooth (hands-free, music, phone book): see org.librehu.service.bt.ILibreHuBluetooth. */
    ILibreHuBluetooth getBluetooth();

    // --- API 4 ---

    /**
     * Last OBD-II values of the ELM327 adapter: keys = org.librehu.core.obd.ObdPid names (RPM, SPEED,
     * COOLANT_TEMP…) plus "BATTERY" (adapter voltage), values = doubles. Empty when not connected.
     */
    Bundle getObdValues();
    /** 0 off, 1 connecting, 2 initialising, 3 connected, 4 error. */
    int getObdState();
    /** Name of the MCU protocol profile in use. */
    String getMcuProtocol();

    // --- API 5 ---

    /** Restarts the head unit through the MCU (power cycle of the SoC, MCU command 0E): works even when Android hangs. */
    void resetSoc();

    // --- API 6 ---

    /** Input of the sound processor: 0 = Android (default at each start), 1 = AUX jack. */
    void setAudioSource(int source);
    int getAudioSource();

    // --- API 7 ---

    /**
     * Runs a key action as the service's own keys do (name of org.librehu.core.touch.TouchAction: VOLUME_UP,
     * VOLUME_DOWN, MUTE, PLAY_PAUSE, NEXT, PREVIOUS, VOICE_ASSISTANT...): to Android Auto during a session, to
     * EasySource's picker and the sound menu while they show, else the usual action. For button apps (BtnRemap).
     */
    void runKeyAction(String action);

    // --- API 8 ---

    /**
     * Car battery from the adapter's voltage: "voltage" (double, volts), "percent" (int, charge engine off, -1 engine
     * running), "status" (ENGINE_OFF, CHARGING, NOT_CHARGING, OVERVOLTAGE). Empty when the adapter is not connected.
     */
    Bundle getObdBattery();
    /**
     * Manufacturer values chosen for the selected car: key "<ECU>/<value>" -> Bundle with "name", "ecu", "text" (as
     * shown, with its unit), "unit", "number" (double, when scaled) and "error" (boolean). Empty when not connected.
     */
    Bundle getObdCarValues();

    // --- API 9 ---

    /**
     * Gain of the Android input of the sound processor, dB (0..20 since API 10, 0..8 before; 0 by default). Jancar's firmware sets +4 dB on A0
     * boards and +5 dB on A1 boards; the gain stage is before the volume and clips loud content at any volume when too
     * high. Only the ROHM BD37534 boards (see getBoardInfo).
     */
    int getAndroidInputGain();
    void setAndroidInputGain(int db);
    /**
     * Board of the head unit: "boardId" (String, empty when unknown), "known" (boolean), "platform" (ivi-services
     * class), "chip" (ROHM BD37534, ROHM BU32107, AKM AK7604, empty), "supported" (boolean: LibreHU drives this chip),
     * "jancarAndroidGain" (int, dB), "iviConfigSection" (String), "tuner" (T, W, empty).
     */
    Bundle getBoardInfo();

    // --- API 10 ---

    /**
     * Every setting of the sound processor (ROHM BD37534), in one Bundle (ints unless noted):
     * "bassDb", "middleDb", "trebleDb" (-20..+20, 1 dB steps); "bassFreq" (60/80/100/120 Hz), "bassQ" (x100:
     * 50/100/150/200), "middleFreq" (500/1000/1500/2500 Hz), "middleQ" (75/100/125/150), "trebleFreq"
     * (7500/10000/12500/15000 Hz), "trebleQ" (75/125); "loudness" (0..20 dB), "loudnessFreq" (250/400/800 Hz),
     * "loudnessHicut" (1..4); "subCutoff" (55/85/120/160 Hz, 0 = filter off), "subPhase180" (boolean), "subOutput"
     * (0 low-pass, 1 copy of the front, 2 copy of the rear); "trims" (int[4]: FL, FR, RL, RR, -20..+6 dB on top of
     * balance / fader); "maxVolume" (1..getMaxVolume(): highest step the controls reach); "toneByViper" (boolean:
     * the chip's tone and loudness held flat, the equaliser being ViPER4Android's); "supported" (boolean: a driver
     * runs); "driver" (String: "BD37534", "BU32107", "AK7604" or empty); "subBaseDb" (dB of subwoofer step 0, the
     * board's base as Jancar: A0 -10, A1 -5) and "subMaxLevel" (highest subwoofer step); BU32107 / AK7604 boards:
     * "bu32107Driver" / "ak7604Driver" (boolean, experimental driver on; setting it restarts the hardware),
     * "bu32107" / "ak7604" (String, the chip's own settings), "testNoise" (BU32107: 0 off, 1 pink, 2 white),
     * "spectrum" (BU32107: int[16], 0..1000).
     */
    Bundle getAudioAdvanced();
    /** Changes the keys present in the Bundle (same keys as getAudioAdvanced, "supported" ignored). */
    void setAudioAdvanced(in Bundle values);

    // --- API 11 ---
    /**
     * The head unit's platform (docs/platforms.md): "id", "name", "soc" (profile's soc id), "socName" (SoC read on the
     * unit), "vendor", "level" (OFFICIAL / COMMUNITY / EXPERIMENTAL / GENERIC), "kind" (detected / rom / manual /
     * generic), "alternatives" (String[]), "source" (ROM declaration source, or why generic), "mcuProfile", "mcuMode"
     * (NATIVE / LISTEN / OFF), "fingerprintHash".
     */
    Bundle getPlatformInfo();
    /** One entry per capability key (mcu.link, sound.processor…): "SUPPORT" or "SUPPORT:reason". */
    Bundle getCapabilities();
    // What the car lets the head unit change through the CAN box (the climate), by role id ("hvac.ac", "hvac.temp_left"…):
    // "<id>" -> "SWITCH" or "LEVEL:min:max:step". Empty when the car profile has no command (never made up).
    Bundle getCarControls();
    // Takes a control to a value (1 / 0 for a switch, °C, fan steps); false when not possible now.
    boolean setCarControl(String id, double value);
}
