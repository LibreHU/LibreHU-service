package org.librehu.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.core.audio.Bd37534
import org.librehu.core.audio.Bu32107
import org.librehu.core.audio.Bu32107Settings
import org.librehu.core.platform.Capability
import org.librehu.service.LibreHuService
import org.librehu.service.R
import org.librehu.service.ServiceState
import org.librehu.service.obd.ObdConnection
import org.librehu.service.obd.ObdLabels
import org.librehu.service.obd.ObdManager
import org.librehu.service.overlay.OverlayKind
import org.librehu.service.platform.PlatformStore

@Composable
fun linkLabel(l: LibreHuService.Link): String =
    stringResource(
        when (l) {
            LibreHuService.Link.STOPPED -> R.string.link_stopped
            LibreHuService.Link.BLOCKED_BY_IVI, LibreHuService.Link.BLOCKED_BY_VENDOR -> R.string.link_blocked_vendor
            LibreHuService.Link.NO_PLATFORM -> R.string.link_no_platform
            LibreHuService.Link.LISTEN_ONLY -> R.string.link_listen_only
            LibreHuService.Link.NO_MCU -> R.string.link_no_mcu
            LibreHuService.Link.RUNNING -> R.string.link_running
        },
    )

@Composable
fun obdLabel(
    c: ObdConnection,
    enabled: Boolean,
): String =
    stringResource(
        when (c) {
            ObdConnection.OFF -> if (enabled) R.string.obd_off else R.string.obd_disabled
            ObdConnection.CONNECTING -> R.string.obd_connecting
            ObdConnection.INITIALISING -> R.string.obd_initialising
            ObdConnection.CONNECTED -> R.string.obd_connected
            ObdConnection.ERROR -> R.string.obd_error
        },
    )

@Composable
fun onOff(on: Boolean) = stringResource(if (on) R.string.on else R.string.off)

// --- Audio -------------------------------------------------------------------------------------------------------

/** ViPER4Android: open it, and hand it the equaliser (the chip's tone held flat). */
@Composable
fun ViperCard(
    toneByViper: Boolean,
    onTone: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val launch = remember { context.packageManager.getLaunchIntentForPackage(org.librehu.service.VIPER_PACKAGE) }
    Card("ViPER4Android") {
        if (launch == null) {
            Hint(stringResource(R.string.ui_viper_missing))
            InstallFromApps(org.librehu.service.VIPER_PACKAGE)
            // Turned on before ViPER went away: still possible to give the tone back to the chip.
            if (toneByViper) SwitchRow(stringResource(R.string.tone_by_viper), true, stringResource(R.string.tone_by_viper_hint), onChange = onTone)
            return@Card
        }
        Hint(stringResource(R.string.ui_viper_hint))
        SwitchRow(stringResource(R.string.tone_by_viper), toneByViper, stringResource(R.string.tone_by_viper_hint), onChange = onTone)
        Actions {
            Pill(stringResource(R.string.ui_viper_open), selected = true, icon = Icons.Default.GraphicEq) {
                runCatching { context.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}

/** Loudness value sent when the TM2313's on / off loudness is turned on (any value above 0 means on). */
private const val TM_LOUDNESS_ON = 10

@Composable
fun AudioScreen(client: ServiceClient) {
    val a = client.audio
    // Board with a ROHM BU32107: its own settings, some BD37534 ones hidden.
    val isBu = a.chip.contains("BU32107")
    val isAk = a.chip.contains("AK7604")
    // TM2313 (AC8227L): bass / treble ±14 dB only, loudness on / off, no subwoofer.
    val isTm = a.chip.contains("TM2313")
    val link by ServiceState.link.collectAsStateWithLifecycle()
    Page(stringResource(R.string.tab_audio)) {
        // ViPER4Android first: the equaliser and effects of every head unit, whatever its sound processor.
        ViperCard(a.toneByViper) { on -> client.adv("toneByViper", on) }
        if (link.state != LibreHuService.Link.RUNNING) Card { Hint(stringResource(R.string.audio_offline)) }
        // No sound processor, or one LibreHU does not drive on this board: only what still works is shown. On a head
        // unit without one (other makers): volume and source greyed out, and the tone cards of the chips left out.
        val lacks = unitLacks(Capability.SOUND_PROCESSOR)
        val driven = a.chipSupported && lacks == null
        val mcuVolume = PlatformStore.get(androidx.compose.ui.platform.LocalContext.current).mcuVolume()
        Card(stringResource(R.string.section_audio)) {
            Greyed(if (mcuVolume) null else lacks) {
                val volume = driven || mcuVolume || lacks != null
                if (volume) {
                    SliderRow(stringResource(R.string.volume), a.volume, 0..a.volumeLimit) { v -> client.call { it.setVolume(v) } }
                } else {
                    BodyText(
                        if (a.chip.isEmpty()) {
                            stringResource(R.string.no_sound_chip)
                        } else {
                            stringResource(R.string.chip_not_supported, a.chip, a.boardId.ifEmpty { "?" })
                        },
                    )
                }
                SwitchRow(stringResource(R.string.mute), a.muted) { on -> client.call { it.setMuted(on) } }
                if (volume) {
                    SliderRow(stringResource(R.string.volume_limit), a.volumeLimit, 1..a.maxVolume) { v -> client.adv("maxVolume", v) }
                    Hint(stringResource(R.string.volume_limit_hint))
                }
            }
        }
        if (driven || mcuVolume) VolumeSafetyCard()
        if (driven || lacks != null) Card(stringResource(R.string.audio_source), needs = Capability.SOUND_PROCESSOR) {
            Hint(stringResource(R.string.audio_source_hint))
            Choices(
                listOf(0 to stringResource(R.string.audio_source_android), 1 to stringResource(R.string.audio_source_aux)),
                a.source,
            ) { v ->
                client.call { it.setAudioSource(v) }
                client.refreshAudio()
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            val mix by org.librehu.service.AuxMix
                .get(context)
                .collectAsStateWithLifecycle()
            // A TM2313 has no mixing input.
            if (!isTm) {
                SwitchRow(stringResource(R.string.aux_mix), mix.enabled, stringResource(R.string.aux_mix_hint)) { on ->
                    org.librehu.service.AuxMix
                        .update(context) { it.copy(enabled = on) }
                }
            }
            if (mix.enabled && !isTm) {
                SliderRow(stringResource(R.string.aux_mix_level), mix.offsetDb, -30..7, { "${if (it > 0) "+" else ""}$it dB" }) { v ->
                    org.librehu.service.AuxMix
                        .update(context) { it.copy(offsetDb = v) }
                }
            }
        }
        MicrophoneCard()
        if (driven || mcuVolume) LevelOverlayCard(OverlayKind.VOLUME) { it.show(a.volume, Bd37534.MAX_VOLUME, a.muted, force = true) }
        SoundOsdCard()
        if (isAk && driven) Ak7604Card(a, client)
        if (!isAk && driven) Card(stringResource(R.string.audio_tone)) {
            if (a.toneByViper) Hint(stringResource(R.string.tone_by_viper_hint))
            if (!a.toneByViper) {
                // BU32107: ±12 dB in 2 dB steps, its own frequencies (BU32107 card); BD37534: ±20 dB, frequency and Q here.
                val toneMax = if (isBu) Bu32107.TONE_MAX_DB else if (isTm) org.librehu.core.audio.Tm2313.TONE_MAX_DB else 20
                SliderRow(stringResource(R.string.bass), a.bassDb, -toneMax..toneMax, ::signedDb) { v -> client.adv("bassDb", v) }
                if (!isBu && !isTm) ToneBand(a.bassFreq, Bd37534.BASS_FREQS, a.bassQ, Bd37534.BASS_QS, { client.adv("bassFreq", it) }) { client.adv("bassQ", it) }
                if (!isTm) SliderRow(stringResource(R.string.middle), a.middleDb, -toneMax..toneMax, ::signedDb) { v -> client.adv("middleDb", v) }
                if (!isBu && !isTm) {
                    ToneBand(a.middleFreq, Bd37534.MIDDLE_FREQS, a.middleQ, Bd37534.MIDDLE_QS, { client.adv("middleFreq", it) }) {
                        client.adv("middleQ", it)
                    }
                }
                SliderRow(stringResource(R.string.treble), a.trebleDb, -toneMax..toneMax, ::signedDb) { v -> client.adv("trebleDb", v) }
                if (!isBu && !isTm) {
                    ToneBand(a.trebleFreq, Bd37534.TREBLE_FREQS, a.trebleQ, Bd37534.TREBLE_QS, { client.adv("trebleFreq", it) }) {
                        client.adv("trebleQ", it)
                    }
                }
                val loudMax = if (isBu) Bu32107.LOUDNESS_MAX_DB else Bd37534.LOUDNESS_MAX
                if (isTm) {
                    SwitchRow(stringResource(R.string.loudness), a.loudness > 0) { on -> client.adv("loudness", if (on) TM_LOUDNESS_ON else 0) }
                } else {
                    SliderRow(stringResource(R.string.loudness), a.loudness, 0..loudMax, { "$it dB" }) { v -> client.adv("loudness", v) }
                }
                if (!isBu && !isTm) {
                    BodyText(stringResource(R.string.loudness_freq))
                    Choices(Bd37534.LOUDNESS_FREQS.map { it to hz(it) }, a.loudnessFreq) { client.adv("loudnessFreq", it) }
                    BodyText(stringResource(R.string.loudness_hicut))
                    Choices((1..4).map { it to "$it" }, a.loudnessHicut) { client.adv("loudnessHicut", it) }
                }
            }
        }
        if (driven) Card(stringResource(R.string.audio_balance)) {
            SliderRow(stringResource(R.string.balance), a.balance, 0..60, ::centred) { v -> client.call { it.setBalanceFade(v, a.fade) } }
            SliderRow(stringResource(R.string.fade), a.fade, 0..60, ::centred) { v -> client.call { it.setBalanceFade(a.balance, v) } }
            BodyText(stringResource(R.string.speaker_trims))
            Hint(stringResource(R.string.speaker_trims_hint))
            val names = listOf(R.string.trim_fl, R.string.trim_fr, R.string.trim_rl, R.string.trim_rr)
            for (i in 0..3) {
                SliderRow(stringResource(names[i]), a.trims.getOrElse(i) { 0 }, Bd37534.TRIM_MIN_DB..Bd37534.TRIM_MAX_DB, ::signedDb) { v ->
                    client.advTrims(a.trims, i, v)
                }
            }
        }
        Card(stringResource(R.string.audio_outputs)) {
            if (!isTm && driven) {
                SwitchRow(stringResource(R.string.subwoofer), a.subwoofer) { on -> client.call { it.setSubwoofer(on, a.subLevel) } }
                SliderRow(stringResource(R.string.sub_level), a.subLevel, 0..a.subMaxLevel, {
                    "%+d dB".format(it + a.subBaseDb)
                }) { v -> client.call { it.setSubwoofer(a.subwoofer, v) } }
            }
            if (a.subwoofer && driven && !isBu && !isAk && !isTm) {
                Hint(stringResource(R.string.sub_tuning_hint))
                BodyText(stringResource(R.string.sub_cutoff))
                Choices(
                    Bd37534.SUB_CUTOFFS.map { it to hz(it) } + (0 to stringResource(R.string.sub_cutoff_off)),
                    a.subCutoff,
                ) { client.adv("subCutoff", it) }
                BodyText(stringResource(R.string.sub_phase))
                Choices(listOf(false to "0°", true to "180°"), a.subPhase180) { client.adv("subPhase180", it) }
                BodyText(stringResource(R.string.sub_output))
                Choices(
                    listOf(
                        Bd37534.SUB_OUTPUT_LPF to stringResource(R.string.sub_output_lpf),
                        Bd37534.SUB_OUTPUT_FRONT to stringResource(R.string.sub_output_front),
                        Bd37534.SUB_OUTPUT_REAR to stringResource(R.string.sub_output_rear),
                    ),
                    a.subOutput,
                ) { client.adv("subOutput", it) }
            }
            NeedsUnit(Capability.AMPLIFIER) {
                SwitchRow(stringResource(R.string.external_amp), a.externalAmp, stringResource(R.string.external_amp_hint)) { on ->
                    client.call { it.setExternalAmpEnabled(on) }
                }
            }
        }
        if (isBu && driven) Bu32107Cards(a, client)
        if (driven) {
            Card(stringResource(R.string.android_input_gain)) {
                val gainMax = if (isTm) org.librehu.core.audio.Tm2313.GAIN_MAX_DB else Bd37534.ANDROID_GAIN_MAX
                SliderRow(stringResource(R.string.android_input_gain), a.androidInputGain.coerceAtMost(gainMax), 0..gainMax, {
                    "+$it dB"
                }) { v -> client.call { it.setAndroidInputGain(v) } }
                BodyText(stringResource(R.string.android_input_gain_hint, a.jancarAndroidGain, a.boardId.ifEmpty { if (isTm) "?" else "A0_AN ?" }))
            }
        }
    }
}

private fun signedDb(v: Int) = "%+d dB".format(v)

/** Frequency slider: 121 logarithmic steps from 20 Hz to 20 kHz. */
private const val LOG_STEPS = 120

private fun logHz(i: Int): Int = (20.0 * Math.pow(1000.0, i / LOG_STEPS.toDouble())).toInt()

private fun logIndex(hz: Int): Int = Math.round(Math.log10(hz.coerceIn(20, 20000) / 20.0) / 3.0 * LOG_STEPS).toInt()

private fun hz(v: Int) = if (v == 31) "31.5 Hz" else if (v >= 1000) "%s kHz".format(if (v % 1000 == 0) "${v / 1000}" else "%.1f".format(v / 1000.0)) else "$v Hz"

/** Centre frequency and Q of one band of the sound processor. */
@Composable
private fun ToneBand(
    freq: Int,
    freqs: IntArray,
    q: Int,
    qs: IntArray,
    onFreq: (Int) -> Unit,
    onQ: (Int) -> Unit,
) {
    BodyText(stringResource(R.string.tone_freq))
    Choices(freqs.map { it to hz(it) }, freq, onSelect = onFreq)
    BodyText(stringResource(R.string.tone_q))
    Choices(qs.map { it to "%.2f".format(it / 100.0).trimEnd('0').trimEnd('.') }, q, onSelect = onQ)
}

private fun centred(v: Int) = (v - 30).let { if (it == 0) "0" else "%+d".format(it) }

/** Microphone gain and echo / noise reduction of Jancar's factory settings (see Microphone). */
@Composable
private fun MicrophoneCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val mic by org.librehu.service.Microphone
        .get(context)
        .collectAsStateWithLifecycle()
    var now by remember { mutableStateOf<Pair<Int?, Boolean?>>(null to null) }
    var library by remember { mutableStateOf<org.librehu.service.EcnrLibrary?>(null) }
    val has = unitHas(Capability.MICROPHONE)
    LaunchedEffect(mic, has) {
        if (!has) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            now =
                org.librehu.service.Microphone
                    .current(context)
            library =
                org.librehu.service.Microphone
                    .ecnrLibrary()
        }
    }
    Card(stringResource(R.string.mic_title), needs = Capability.MICROPHONE) {
        BodyText(stringResource(R.string.mic_gain))
        Choices(
            listOf(0 to stringResource(R.string.mic_rom)) +
                org.librehu.service.Microphone.GAINS
                    .mapIndexed { i, g -> g to "${i + 1}" },
            mic.gain,
        ) { g ->
            org.librehu.service.Microphone
                .update(context) { it.copy(gain = g) }
        }
        BodyText(stringResource(R.string.mic_ecnr))
        Choices(
            listOf(-1 to stringResource(R.string.mic_rom), 0 to stringResource(R.string.off), 1 to stringResource(R.string.on)),
            mic.ecnr?.let { if (it) 1 else 0 } ?: -1,
        ) { v ->
            org.librehu.service.Microphone
                .update(context) { it.copy(ecnr = if (v < 0) null else v == 1) }
        }
        Hint(
            stringResource(
                R.string.mic_hint,
                now.first
                    ?.let {
                        org.librehu.service.Microphone.GAINS
                            .indexOf(it) + 1
                    }?.toString() ?: "?",
                now.second?.let { stringResource(if (it) R.string.on else R.string.off) } ?: "?",
            ),
        )
        BodyText(stringResource(R.string.mic_webrtc))
        if (has) {
            Hint(
                stringResource(
                    when (library) {
                        org.librehu.service.EcnrLibrary.WEBRTC -> R.string.mic_webrtc_installed
                        org.librehu.service.EcnrLibrary.OTHER -> R.string.mic_webrtc_other
                        org.librehu.service.EcnrLibrary.MISSING -> R.string.mic_webrtc_missing
                        org.librehu.service.EcnrLibrary.NO_HOOK -> R.string.mic_webrtc_no_hook
                        null -> R.string.mic_webrtc_checking
                    },
                ),
            )
        }
        if (has && library == org.librehu.service.EcnrLibrary.WEBRTC) {
            BodyText(stringResource(R.string.mic_webrtc_aec))
            Choices(
                listOf(0 to stringResource(R.string.off), 1 to "AEC3", 2 to stringResource(R.string.mic_webrtc_aecm)),
                mic.aec,
            ) { v ->
                org.librehu.service.Microphone
                    .update(context) { it.copy(aec = v) }
            }
            BodyText(stringResource(R.string.mic_webrtc_ns))
            Choices(
                listOf(
                    0 to stringResource(R.string.off),
                    1 to stringResource(R.string.mic_webrtc_low),
                    2 to stringResource(R.string.mic_webrtc_moderate),
                    3 to stringResource(R.string.mic_webrtc_high),
                    4 to stringResource(R.string.mic_webrtc_very_high),
                ),
                mic.ns,
            ) { v ->
                org.librehu.service.Microphone
                    .update(context) { it.copy(ns = v) }
            }
            BodyText(stringResource(R.string.mic_webrtc_agc))
            Choices(listOf(false to stringResource(R.string.off), true to stringResource(R.string.on)), mic.agc) { v ->
                org.librehu.service.Microphone
                    .update(context) { it.copy(agc = v) }
            }
            BodyText(stringResource(R.string.mic_webrtc_channel))
            Choices(
                listOf(
                    0 to stringResource(R.string.mic_webrtc_left),
                    1 to stringResource(R.string.mic_webrtc_right),
                    2 to stringResource(R.string.mic_webrtc_both),
                ),
                mic.micChannel,
            ) { v ->
                org.librehu.service.Microphone
                    .update(context) { it.copy(micChannel = v) }
            }
            Hint(stringResource(R.string.mic_webrtc_hint))
        }
    }
}

/** Driver switch and every setting of the ROHM BU32107 (Table mode of the datasheet). */
@Composable
private fun Bu32107Cards(
    a: AudioState,
    client: ServiceClient,
) {
    val b = a.bu

    fun set(t: (Bu32107Settings) -> Bu32107Settings) = client.adv("bu32107", t(b).encode())
    Card(stringResource(R.string.bu_title)) {
        SwitchRow(stringResource(R.string.bu_driver), a.buDriver, stringResource(R.string.bu_driver_hint)) { on ->
            client.adv("bu32107Driver", on)
        }
    }
    if (a.driver != "BU32107") return
    Card(stringResource(R.string.bu_peq)) {
        SwitchRow(stringResource(R.string.bu_peq_on), b.eqParametric, stringResource(R.string.bu_peq_hint)) { v -> set { it.copy(eqParametric = v) } }
        if (b.eqParametric) {
            BodyText(stringResource(R.string.ak_eq_mode))
            Choices(listOf(false to "13", true to "16"), b.eq16) { v ->
                set { it.copy(eq16 = v, peqFreq = if (v) Bu32107.PEQ16_HZ.toList() else Bu32107.PEQ13_HZ.toList() + List(3) { 20000 }) }
            }
            for (i in 0 until if (b.eq16) 16 else 13) {
                BodyText("${stringResource(R.string.bu_band)} ${i + 1}")
                SliderRow(stringResource(R.string.tone_freq), logIndex(b.peqFreq[i]), 0..LOG_STEPS, { hz(logHz(it)) }) { v ->
                    set { s -> s.copy(peqFreq = s.peqFreq.toMutableList().also { it[i] = logHz(v) }) }
                }
                SliderRow(stringResource(R.string.tone_q), b.peqQ[i], 1..100, { "%.1f".format(it / 10.0) }) { v ->
                    set { s -> s.copy(peqQ = s.peqQ.toMutableList().also { it[i] = v }) }
                }
                SliderRow(stringResource(R.string.bu_gain), b.peqGain[i], -Bu32107.EQ_MAX_DB..Bu32107.EQ_MAX_DB, ::signedDb) { v ->
                    set { s -> s.copy(peqGain = s.peqGain.toMutableList().also { it[i] = v }) }
                }
            }
        }
    }
    Card(stringResource(R.string.bu_surround)) {
        Hint(stringResource(R.string.bu_surround_hint))
        SwitchRow(stringResource(R.string.bu_surround), b.surround) { v -> set { it.copy(surround = v) } }
        if (b.surround) SliderRow(stringResource(R.string.bu_gain), b.surroundDb, -20..20, ::signedDb) { v -> set { it.copy(surroundDb = v) } }
    }
    Card(stringResource(R.string.bu_spdif)) {
        Hint(stringResource(R.string.bu_spdif_hint))
        SwitchRow(stringResource(R.string.bu_spdif_on), b.spdifOn) { v -> set { it.copy(spdifOn = v) } }
        if (b.spdifOn) {
            BodyText(stringResource(R.string.bu_spdif_source))
            Choices(listOf(0 to "FL / FR", 1 to "RL / RR", 2 to "SL / SR"), b.spdifSource) { v -> set { it.copy(spdifSource = v) } }
            BodyText(stringResource(R.string.bu_spdif_bits))
            Choices(listOf(24 to "24", 20 to "20", 16 to "16"), b.spdifBits) { v -> set { it.copy(spdifBits = v) } }
            SwitchRow(stringResource(R.string.bu_spdif_copy), b.spdifCopyPermitted) { v -> set { it.copy(spdifCopyPermitted = v) } }
            SwitchRow(stringResource(R.string.bu_spdif_emphasis), b.spdifEmphasis) { v -> set { it.copy(spdifEmphasis = v) } }
            BodyText(stringResource(R.string.bu_spdif_clock))
            Choices(listOf(0 to "Level II", 1 to "Level III", 2 to "Level I"), b.spdifClock) { v -> set { it.copy(spdifClock = v) } }
            SliderRow(stringResource(R.string.bu_spdif_category), b.spdifCategory, 0..255, { "%02Xh".format(it) }) { v ->
                set { it.copy(spdifCategory = v) }
            }
        }
    }
    Card(stringResource(R.string.bu_spectrum)) {
        Hint(stringResource(R.string.bu_spectrum_hint))
        val bars = "▁▂▃▄▅▆▇█"
        BodyText(if (a.spectrum.isEmpty()) "-" else a.spectrum.joinToString(" ") { v -> bars[(v * 8 / 1001).coerceIn(0, 7)].toString() }, mono = true)
        SwitchRow(stringResource(R.string.bu_spectrum_read), false) { client.refreshAudio() }
    }
    if (!b.eqParametric) Card(stringResource(R.string.bu_eq)) {

        for (i in 0 until Bu32107.EQ_BANDS) {
            SliderRow(hz(Bu32107.EQ_BANDS_HZ[i]), b.eqFront[i], -Bu32107.EQ_MAX_DB..Bu32107.EQ_MAX_DB, ::signedDb) { v ->
                set { s -> s.copy(eqFront = s.eqFront.toMutableList().also { it[i] = v / 2 * 2 }) }
            }
        }
        BodyText(stringResource(R.string.bu_eq_q))
        Choices(listOf(false to "2.2", true to "4.7"), b.eqNarrow) { v -> set { it.copy(eqNarrow = v) } }
        SwitchRow(stringResource(R.string.bu_eq_headroom), b.eqHeadroom, stringResource(R.string.bu_eq_headroom_hint)) { v ->
            set { it.copy(eqHeadroom = v) }
        }
        SwitchRow(stringResource(R.string.bu_eq_rear_same), b.eqRearSame) { v -> set { it.copy(eqRearSame = v) } }
        if (!b.eqRearSame) {
            BodyText(stringResource(R.string.bu_eq_rear))
            for (i in 0 until Bu32107.EQ_BANDS) {
                SliderRow(hz(Bu32107.EQ_BANDS_HZ[i]), b.eqRear[i], -Bu32107.EQ_MAX_DB..Bu32107.EQ_MAX_DB, ::signedDb) { v ->
                    set { s -> s.copy(eqRear = s.eqRear.toMutableList().also { it[i] = v / 2 * 2 }) }
                }
            }
        }
    }
    Card(stringResource(R.string.bu_tone_loudness)) {
        BodyText(stringResource(R.string.bass))
        Choices(Bu32107.BASS_FC.map { it to hz(it) }, b.bassFc) { v -> set { it.copy(bassFc = v) } }
        BodyText(stringResource(R.string.middle))
        Choices(Bu32107.MIDDLE_F0.map { it to hz(it) }, b.middleF0) { v -> set { it.copy(middleF0 = v) } }
        BodyText(stringResource(R.string.treble))
        Choices(Bu32107.TREBLE_FC.map { it to hz(it) }, b.trebleFc) { v -> set { it.copy(trebleFc = v) } }
        BodyText(stringResource(R.string.bu_loud_lpf))
        Choices(Bu32107.LOUD_LPF.map { it to hz(it) }, b.loudLpf) { v -> set { it.copy(loudLpf = v) } }
        BodyText(stringResource(R.string.bu_loud_hpf))
        Choices(Bu32107.LOUD_HPF.map { it to hz(it) }, b.loudHpf) { v -> set { it.copy(loudHpf = v) } }
        BodyText(stringResource(R.string.bu_hiboost))
        Choices(Bu32107.LOUD_HIBOOST.map { it to if (it == 0) "0" else "0.$it" }, b.loudHiBoost) { v -> set { it.copy(loudHiBoost = v) } }
    }
    Card(stringResource(R.string.bu_filters)) {
        Hint(stringResource(R.string.bu_filters_hint))
        val off = stringResource(R.string.sub_cutoff_off)

        fun opts(list: IntArray) = list.map { it to if (it == 0) off else hz(it) }
        BodyText(stringResource(R.string.bu_hpf_front))
        Choices(opts(Bu32107.HPF_FC), b.hpfFront) { v -> set { it.copy(hpfFront = v) } }
        SwitchRow(stringResource(R.string.bu_steep), b.hpfFrontSteep) { v -> set { it.copy(hpfFrontSteep = v) } }
        SwitchRow(stringResource(R.string.bu_invert), b.hpfFrontInvert) { v -> set { it.copy(hpfFrontInvert = v) } }
        BodyText(stringResource(R.string.bu_hpf_rear))
        Choices(opts(Bu32107.HPF_FC), b.hpfRear) { v -> set { it.copy(hpfRear = v) } }
        SwitchRow(stringResource(R.string.bu_steep), b.hpfRearSteep) { v -> set { it.copy(hpfRearSteep = v) } }
        SwitchRow(stringResource(R.string.bu_invert), b.hpfRearInvert) { v -> set { it.copy(hpfRearInvert = v) } }
        BodyText(stringResource(R.string.bu_sub_lpf))
        Choices(opts(Bu32107.SUB_LPF_FC), b.subLpf) { v -> set { it.copy(subLpf = v) } }
        SwitchRow(stringResource(R.string.bu_steep), b.subLpfSteep) { v -> set { it.copy(subLpfSteep = v) } }
        SwitchRow(stringResource(R.string.sub_phase), a.subPhase180) { v -> client.adv("subPhase180", v) }
        BodyText(stringResource(R.string.bu_sub_hpf))
        Choices(opts(Bu32107.SUB_HPF_FC), b.subHpf) { v -> set { it.copy(subHpf = v) } }
    }
    Card(stringResource(R.string.bu_p2bass)) {
        Hint(stringResource(R.string.bu_p2bass_hint))
        val off = stringResource(R.string.sub_cutoff_off)
        BodyText(stringResource(R.string.bu_front))
        Choices(Bu32107.P2BASS_FC.map { it to if (it == 0) off else hz(it) }, b.p2BassFrontHz) { v -> set { it.copy(p2BassFrontHz = v) } }
        SliderRow(stringResource(R.string.bu_gain), b.p2BassFrontDb, 0..Bu32107.P2BASS_MAX_DB, { "+$it dB" }) { v ->
            set { it.copy(p2BassFrontDb = v) }
        }
        BodyText(stringResource(R.string.bu_rear))
        Choices(Bu32107.P2BASS_FC.map { it to if (it == 0) off else hz(it) }, b.p2BassRearHz) { v -> set { it.copy(p2BassRearHz = v) } }
        SliderRow(stringResource(R.string.bu_gain), b.p2BassRearDb, 0..Bu32107.P2BASS_MAX_DB, { "+$it dB" }) { v ->
            set { it.copy(p2BassRearDb = v) }
        }
    }
    Card(stringResource(R.string.bu_delays)) {
        Hint(stringResource(R.string.bu_delays_hint))
        val names = listOf(R.string.trim_fl, R.string.trim_fr, R.string.trim_rl, R.string.trim_rr, R.string.subwoofer)
        for (i in 0 until 5) {
            SliderRow(stringResource(names[i]), b.delays[i], 0..Bu32107.DELAY_MAX_TENTHS, { t ->
                "%.1f ms · %d cm".format(t / 10.0, (t * 3.43).toInt())
            }) { v -> set { s -> s.copy(delays = s.delays.toMutableList().also { it[i] = v }) } }
        }
    }
    Card(stringResource(R.string.bu_noise)) {
        Hint(stringResource(R.string.bu_noise_hint))
        Choices(
            listOf(0 to stringResource(R.string.bu_noise_off), 1 to stringResource(R.string.bu_noise_pink), 2 to stringResource(R.string.bu_noise_white)),
            a.testNoise,
        ) { v ->
            client.adv("testNoise", v)
            client.refreshAudio()
        }
    }
}

/** Driver switch and the settings of Jancar's AK7604 program. */
@Composable
private fun Ak7604Card(
    a: AudioState,
    client: ServiceClient,
) {
    val k = a.ak

    fun set(t: (org.librehu.core.audio.Ak7604Settings) -> org.librehu.core.audio.Ak7604Settings) = client.adv("ak7604", t(k).encode())
    Card(stringResource(R.string.ak_title)) {
        SwitchRow(stringResource(R.string.ak_driver), a.akDriver, stringResource(R.string.ak_driver_hint)) { on ->
            client.adv("ak7604Driver", on)
        }
        if (a.driver != "AK7604") return@Card
        Hint(stringResource(R.string.ak_limits))
        val off = stringResource(R.string.sub_cutoff_off)

        fun opts(
            list: IntArray,
            offValue: Int,
        ) = list.map { it to if (it == offValue) off else hz(it) }
        BodyText(stringResource(R.string.bu_hpf_front))
        Choices(opts(org.librehu.core.audio.Ak7604.HPF_FC, 20), k.hpfFront) { v -> set { it.copy(hpfFront = v) } }
        BodyText(stringResource(R.string.bu_hpf_rear))
        Choices(opts(org.librehu.core.audio.Ak7604.HPF_FC, 20), k.hpfRear) { v -> set { it.copy(hpfRear = v) } }
        BodyText(stringResource(R.string.bu_sub_lpf))
        Choices(opts(org.librehu.core.audio.Ak7604.SUB_LPF_FC, 0), k.subLpf) { v -> set { it.copy(subLpf = v) } }
        SwitchRow(stringResource(R.string.sub_phase), a.subPhase180) { v -> client.adv("subPhase180", v) }
        BodyText(stringResource(R.string.bu_sub_hpf))
        Choices(opts(org.librehu.core.audio.Ak7604.SUB_HPF_FC, 0), k.subHpf) { v -> set { it.copy(subHpf = v) } }
        BodyText("${stringResource(R.string.ak_p2bass)} · ${stringResource(R.string.bu_front)}")
        Choices(opts(org.librehu.core.audio.Ak7604.P2BASS_FC, 0), k.p2BassFrontHz) { v -> set { it.copy(p2BassFrontHz = v) } }
        SliderRow(stringResource(R.string.bu_gain), k.p2BassFrontDb, 0..org.librehu.core.audio.Ak7604.P2BASS_MAX_DB, { "+$it dB" }) { v ->
            set { it.copy(p2BassFrontDb = v) }
        }
        BodyText("${stringResource(R.string.ak_p2bass)} · ${stringResource(R.string.bu_rear)}")
        Choices(opts(org.librehu.core.audio.Ak7604.P2BASS_FC, 0), k.p2BassRearHz) { v -> set { it.copy(p2BassRearHz = v) } }
        SliderRow(stringResource(R.string.bu_gain), k.p2BassRearDb, 0..org.librehu.core.audio.Ak7604.P2BASS_MAX_DB, { "+$it dB" }) { v ->
            set { it.copy(p2BassRearDb = v) }
        }
        SliderRow(stringResource(R.string.loudness), a.loudness, 0..org.librehu.core.audio.Ak7604.LOUDNESS_MAX_DB, { "$it dB" }) { v ->
            client.adv("loudness", v)
        }
    }
    if (a.driver != "AK7604") return
    Card(stringResource(R.string.ak_eq)) {
        BodyText(stringResource(R.string.ak_eq_mode))
        Choices(listOf(false to "16", true to "32"), k.eq32) { v -> set { it.copy(eq32 = v) } }
        SliderRow(stringResource(R.string.bu_eq_q), k.eqQ, 1..70, { "%.1f".format(it / 10.0) }) { v -> set { it.copy(eqQ = v) } }
        val freqs = if (k.eq32) org.librehu.core.audio.Ak7604.EQ32_HZ else org.librehu.core.audio.Ak7604.EQ16_HZ
        for (i in freqs.indices) {
            SliderRow(hz(freqs[i]), k.eq[i], -org.librehu.core.audio.Ak7604.EQ_MAX_DB..org.librehu.core.audio.Ak7604.EQ_MAX_DB, ::signedDb) { v ->
                set { s -> s.copy(eq = s.eq.toMutableList().also { it[i] = v }) }
            }
        }
    }
    Card(stringResource(R.string.ak_delays)) {
        Hint(stringResource(R.string.bu_delays_hint))
        val names = listOf(R.string.trim_fl, R.string.trim_fr, R.string.trim_rl, R.string.trim_rr)
        for (i in 0 until 4) {
            SliderRow(stringResource(names[i]), k.delays[i], 0..org.librehu.core.audio.Ak7604.DELAY_MAX_TENTHS, { t ->
                "%.1f ms · %d cm".format(t / 10.0, (t * 3.43).toInt())
            }) { v -> set { s -> s.copy(delays = s.delays.toMutableList().also { it[i] = v }) } }
        }
    }
}

