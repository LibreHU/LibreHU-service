package org.librehu.service.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import org.librehu.service.R

/** A settings page; a [Section] (category of the left pane) groups them. */
enum class Tab(
    val icon: ImageVector,
    val label: Int,
    /** Shown in the simple mode too (the essentials: sound, phone, display, car). */
    val simple: Boolean = false,
) {
    HOME(Icons.Default.Home, R.string.tab_home, true),
    CAR(Icons.Default.DirectionsCar, R.string.tab_car, true),
    VEHICLE(Icons.Default.Sensors, R.string.tab_vehicle, true),
    REVERSE(Icons.Default.Videocam, R.string.tab_reverse, true),
    VIDEO(Icons.Default.Tv, R.string.tab_video),
    OBD(Icons.Default.Speed, R.string.tab_obd),
    CAN(Icons.Default.Cable, R.string.tab_can),
    AUDIO(Icons.Default.Equalizer, R.string.tab_audio, true),
    BLUETOOTH(Icons.Default.Bluetooth, R.string.tab_bluetooth, true),
    PHONE(Icons.Default.Call, R.string.tab_phone, true),
    ANDROID_AUTO(Icons.Default.Smartphone, R.string.tab_android_auto),
    CARPLAY(Icons.Default.PhoneIphone, R.string.tab_carplay),
    DISPLAY(Icons.Default.Brightness6, R.string.tab_display, true),
    TOUCH(Icons.Default.TouchApp, R.string.tab_touch),
    LIGHTS(Icons.Default.Lightbulb, R.string.tab_lights, true),
    SYSTEM(Icons.Default.PowerSettingsNew, R.string.tab_system),
    GPS(Icons.Default.GpsFixed, R.string.tab_gps),
    NETWORK(Icons.Default.Lan, R.string.tab_network),
    TWEAKS(Icons.Default.Bolt, R.string.tab_tweaks),
    PLATFORM(Icons.Default.DeveloperBoard, R.string.tab_platform),
    MCU(Icons.Default.Memory, R.string.tab_mcu),
    MCU_TOOLS(Icons.Default.Build, R.string.tab_mcu_tools),
    AUDIO_DIAG(Icons.Default.GraphicEq, R.string.tab_audio_diag),
    DIAG(Icons.Default.BugReport, R.string.tab_diag),
    ATC(Icons.Default.Handyman, R.string.tab_atc),
    INFO(Icons.Default.Info, R.string.info_title),
}

/** Categories of the left pane, as the home of Android 16 Settings; a category with several pages shows them on top. */
enum class Section(
    val icon: ImageVector,
    val label: Int,
    val tabs: List<Tab>,
) {
    HOME(Icons.Default.Home, R.string.tab_home, listOf(Tab.HOME)),
    VEHICLE(Icons.Default.DirectionsCar, R.string.section_vehicle, listOf(Tab.CAR, Tab.VEHICLE, Tab.REVERSE, Tab.VIDEO, Tab.OBD, Tab.CAN)),
    AUDIO(Icons.Default.Equalizer, R.string.tab_audio, listOf(Tab.AUDIO)),
    BLUETOOTH(Icons.Default.Bluetooth, R.string.tab_bluetooth, listOf(Tab.BLUETOOTH, Tab.PHONE)),
    PROJECTION(Icons.Default.Smartphone, R.string.section_projection, listOf(Tab.ANDROID_AUTO, Tab.CARPLAY)),
    DISPLAY(Icons.Default.Brightness6, R.string.section_display, listOf(Tab.DISPLAY, Tab.TOUCH, Tab.LIGHTS)),
    SYSTEM(Icons.Default.Settings, R.string.tab_system, listOf(Tab.SYSTEM, Tab.GPS, Tab.NETWORK, Tab.TWEAKS, Tab.INFO)),
    HEAD_UNIT(Icons.Default.DeveloperBoard, R.string.tab_platform, listOf(Tab.PLATFORM, Tab.MCU, Tab.MCU_TOOLS, Tab.AUDIO_DIAG, Tab.ATC, Tab.DIAG)),
    ;

    fun tabs(advanced: Boolean): List<Tab> = if (advanced) tabs else tabs.filter { it.simple }

    companion object {
        fun of(tab: Tab) = entries.first { tab in it.tabs }
    }
}

/** Callbacks into the activity (pickers, Android screens). */
class AppActions(
    val importProfile: () -> Unit,
    val exportProfile: (String) -> Unit,
    val requestBtPermissions: () -> Unit,
    val openWriteSettings: () -> Unit,
    val restartLink: () -> Unit,
    val openLocationSettings: () -> Unit,
    val openDateSettings: () -> Unit,
    val calibrateTouch: () -> Unit,
    val exportLog: () -> Unit,
    val importCanVehicle: () -> Unit,
    val exportCanVehicle: (String) -> Unit,
    /** Car file for the ELM327 (ddt4all ECU or LibreHU car); true = its ECUs added to the selected car. */
    val importObdCar: (Boolean) -> Unit = {},
    val exportObdCar: (String) -> Unit = {},
    val requestAudioPermission: () -> Unit = {},
    val openNotificationAccess: () -> Unit = {},
    val requestCameraPermission: () -> Unit = {},
    val pickReverseSound: () -> Unit = {},
    val pickLogo: () -> Unit = {},
    /** Head unit page: the fingerprint saved to a file, a platform profile read from one. */
    val exportFingerprint: () -> Unit = {},
    val importPlatform: () -> Unit = {},
    /** A missing permission: its dialog, or its page of Android's Settings (perm/Permissions). */
    val requestPermission: (org.librehu.service.perm.PermGroup) -> Unit = {},
)

/** What the shell keeps: simple or advanced, and whether the quick setup was done (or skipped). */
object UiPrefs {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var advanced: Boolean by mutableStateOf(true)
        private set
    var setupDone: Boolean by mutableStateOf(true)
        private set

    fun load(c: Context) {
        val p = prefs(c)
        advanced = p.getBoolean("advanced", true)
        setupDone = p.getBoolean("setup_done", false)
    }

    /** Quick setup done, read from the storage (false while it is still locked): for the service, without the screen. */
    fun isSetupDone(c: Context): Boolean = runCatching { prefs(c).getBoolean("setup_done", false) }.getOrDefault(false)

    fun setAdvanced(
        c: Context,
        on: Boolean,
    ) {
        advanced = on
        prefs(c).edit().putBoolean("advanced", on).apply()
    }

    fun setSetupDone(
        c: Context,
        done: Boolean,
    ) {
        setupDone = done
        prefs(c).edit().putBoolean("setup_done", done).apply()
    }
}

/**
 * The service as a page of Android's Settings on a large screen: categories with their coloured icon on the left
 * (simple / advanced on top, then the search), the page on the right in a rounded surface. The quick setup takes the
 * whole screen at the first opening.
 */
@Composable
fun AppScreen(
    tab: Tab,
    onTab: (Tab) -> Unit,
    client: ServiceClient,
    actions: AppActions,
) {
    val context = LocalContext.current
    if (!UiPrefs.setupDone) {
        SetupWizard(client, actions) { UiPrefs.setSetupDone(context, true) }
        return
    }
    val advanced = UiPrefs.advanced
    // A page hidden by the simple mode (opened from a link or the search) still shows, in its category.
    val section = Section.of(tab)
    var query by rememberSaveable { mutableStateOf("") }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).safeDrawingPadding()) {
        val paneWidth = if (maxWidth < 1100.dp) 360.dp else 440.dp
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(paneWidth).fillMaxHeight().padding(start = 16.dp, top = 20.dp, bottom = 16.dp)) {
                // The app's name on its own line (beside the mode buttons it was cut to "Li…" on 1024 × 600).
                Text(
                    stringResource(R.string.app_name),
                    Modifier.padding(start = 16.dp, end = 8.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Smaller rather than cut on a narrow pane (1024 × 600), never under the title size.
                    autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize),
                )
                Spacer(Modifier.height(12.dp))
                ModeGroup(advanced, Modifier.padding(end = 8.dp)) { UiPrefs.setAdvanced(context, it) }
                Spacer(Modifier.height(12.dp))
                SearchField(query, { query = it }, Modifier.padding(end = 8.dp), stringResource(R.string.ui_search_settings))
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val home = homeStatus(client)
                    for (s in Section.entries) {
                        val pages = s.tabs(advanced)
                        if (pages.isEmpty() && s != section) continue
                        CategoryRow(s, s == section && query.isBlank(), if (s == Section.HOME) home.first else summary(s, advanced)) {
                            query = ""
                            if (s != section) onTab((pages.ifEmpty { s.tabs }).first())
                        }
                    }
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                if (query.isNotBlank()) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp)) {
                        SearchResults(query, onTab, { query = "" }, Modifier.weight(1f))
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = 24.dp)) {
                        val pages = section.tabs(advanced).let { if (tab in it) it else it + tab }
                        if (pages.size > 1) PageTabs(pages, tab, onTab)
                        val motion = MaterialTheme.motionScheme
                        AnimatedContent(
                            tab,
                            Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                            label = "page",
                        ) { t -> PageContent(t, client, actions, onTab) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageContent(
    tab: Tab,
    client: ServiceClient,
    actions: AppActions,
    onTab: (Tab) -> Unit,
) {
    when (tab) {
        Tab.HOME -> HomeScreen(client, actions, onTab)
        Tab.CAR -> CarScreen(onTab)
        Tab.VEHICLE -> VehicleScreen()
        Tab.REVERSE -> ReverseScreen(actions)
        Tab.VIDEO -> VideoScreen()
        Tab.OBD -> ObdScreen(client, actions)
        Tab.CAN -> CanScreen(actions)
        Tab.AUDIO -> AudioScreen(client)
        Tab.BLUETOOTH -> BluetoothScreen(client, actions)
        Tab.PHONE -> PhoneScreen()
        Tab.ANDROID_AUTO -> AndroidAutoScreen()
        Tab.CARPLAY -> CarPlayScreen()
        Tab.DISPLAY -> DisplayScreen(actions)
        Tab.TOUCH -> TouchScreen(actions)
        Tab.LIGHTS -> LightsScreen(actions)
        Tab.SYSTEM -> SystemScreen(onRerunSetup = { UiPrefs.setSetupDone(it, false) })
        Tab.GPS -> GpsTimeScreen(actions)
        Tab.NETWORK -> NetworkScreen()
        Tab.TWEAKS -> TweaksScreen()
        Tab.PLATFORM -> PlatformScreen(actions)
        Tab.MCU -> McuScreen(actions)
        Tab.MCU_TOOLS -> McuToolsScreen(client)
        Tab.AUDIO_DIAG -> AudioDiagScreen(client, actions)
        Tab.DIAG -> DiagScreen(client, actions)
        Tab.ATC -> AtcScreen(actions)
        Tab.INFO ->
            Column(Modifier.fillMaxSize()) {
                PageTitle(stringResource(Tab.INFO.label))
                InfoContent(Modifier.weight(1f))
            }
    }
}

/** Colour of each category's icon circle, from the scheme's container roles (Settings home of Android 16). */
@Composable
private fun badge(s: Section): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (s) {
        Section.HOME, Section.AUDIO, Section.SYSTEM -> c.primaryContainer to c.onPrimaryContainer
        Section.BLUETOOTH, Section.PROJECTION -> c.tertiaryContainer to c.onTertiaryContainer
        Section.DISPLAY, Section.HEAD_UNIT -> c.secondaryContainer to c.onSecondaryContainer
        Section.VEHICLE -> c.primary to c.onPrimary
    }
}

/** Summary line under a category: its pages, as Settings lists a category's contents. */
@Composable
private fun summary(
    s: Section,
    advanced: Boolean,
): String =
    s.tabs(advanced).ifEmpty { s.tabs }.take(3).map { stringResource(it.label) }.distinct()
        // A category with one page of its own name (Audio): no summary repeating the title.
        .filter { it != stringResource(s.label) }
        .joinToString(", ")

@Composable
private fun CategoryRow(
    s: Section,
    selected: Boolean,
    summary: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = badge(s)
    // The selected category: scrolled into view, and the first focus for the wheel and front keys.
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) runCatching { view.bringIntoView() } }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = 8.dp)
            .bringIntoViewRequester(view)
            .then(if (selected) Modifier.initialFocus(s) else Modifier)
            .heightIn(min = 88.dp)
            .clip(CircleShape)
            .background(if (selected) c.secondaryContainer else Color.Transparent)
            .focusRing(c.primary, CircleShape)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(s.icon, bg, fg)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(s.label),
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) c.onSecondaryContainer else c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotEmpty()) Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Simple / advanced as a connected button group (Material 3 Expressive). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeGroup(
    advanced: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val style = MaterialTheme.typography.labelLarge
    val labels = listOf(false to stringResource(R.string.ui_mode_simple), true to stringResource(R.string.ui_mode_advanced))
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Half of the pane each. The tick only where both words keep their full size beside it (long languages, large font).
        val room = (maxWidth - ButtonGroupDefaults.ConnectedSpaceBetween) / 2 - MODE_SIDE * 2
        val tick = ButtonDefaults.iconSizeFor(SIZE_M) + MODE_GAP
        val widest = with(LocalDensity.current) { labels.maxOf { measurer.measure(it.second, style, maxLines = 1).size.width }.toDp() }
        val ticked = widest + tick <= room
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            labels.forEachIndexed { i, (m, label) ->
                val on = advanced == m
                ToggleButton(
                    checked = on,
                    onCheckedChange = { onChange(m) },
                    modifier = Modifier.weight(1f).heightIn(min = SIZE_M),
                    colors = choiceColors(),
                    shapes = connectedShapes(i, 2),
                    contentPadding = PaddingValues(horizontal = MODE_SIDE),
                ) {
                    if (on && ticked) {
                        Icon(Icons.Filled.Check, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
                        Spacer(Modifier.width(MODE_GAP))
                    }
                    Text(
                        label,
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize),
                    )
                }
            }
        }
    }
}

private val MODE_SIDE = 12.dp
private val MODE_GAP = 6.dp

/** The pages of a category, as a connected button group above the page. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PageTabs(
    pages: List<Tab>,
    tab: Tab,
    onTab: (Tab) -> Unit,
) {
    // All the pages visible: one connected row when they fit, several lines of separate buttons otherwise
    // (a scrolled row hid the last ones on 1280 × 720 and 1024 × 600).
    FitGroup(pages.size, Modifier.fillMaxWidth().padding(bottom = 16.dp).selectableGroup()) { i, connected ->
        val t = pages[i]
        run {
            val on = t == tab
            ToggleButton(
                checked = on,
                onCheckedChange = { onTab(t) },
                modifier = Modifier.heightIn(min = SIZE_M),
                shapes = if (connected) connectedShapes(i, pages.size) else connectedShapes(0, 1),
                colors = choiceColors(),
                contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
            ) {
                Icon(t.icon, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(t.label), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** Scrolling page with a title (headline 44 sp), its blocks 8 dp apart. */
@Composable
fun Page(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PageTitle(title)
        content()
    }
}
