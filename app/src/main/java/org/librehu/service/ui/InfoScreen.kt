package org.librehu.service.ui

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.pm.PackageInfoCompat
import org.librehu.service.R

/*
 * Infos: the Appropriate Legal Notices of the app (GNU AGPL v3 section 5 d) and the notices of the other projects it
 * uses. Version, copyright, licence (AGPL-3.0-or-later with the additional terms of its section 7: keep "Based on
 * LibreHU", mark a modified version as such), source code (section 13), contact, and the licence texts
 * (res/raw/licence_*.txt).
 */

/** A project whose code, resources or data the app uses: author, licence, and the licence text to show. */
internal class InfoNotice(
    val name: String,
    val author: String,
    val licence: String,
    val text: Int? = null,
    /** Wording its licence asks to show, e.g. "© OpenStreetMap contributors". */
    val attribution: String? = null,
)

/** Source code of the app, offered to every user (AGPL section 13). */
private const val INFO_SOURCE = "https://github.com/LibreHU/LibreHU-service"

internal val INFO_NOTICES = listOf(
    InfoNotice("ddt4all", "cedricp", "GPL-3.0-or-later", R.raw.licence_gpl3),
    InfoNotice("CliOS", "Tanchouteur", "GPL-3.0", R.raw.licence_gpl3),
    InfoNotice("scrcpy", "Genymobile", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("Vehicle Signal Specification 4.2", "COVESA", "MPL-2.0", R.raw.licence_mpl2),
    InfoNotice("usb-serial-for-android 3.10.0", "Mike Wakerly, Google", "MIT", R.raw.licence_mit_usb_serial),
    InfoNotice("ZXing core 3.5.3", "ZXing authors", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("kotlinx.serialization", "JetBrains", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("Jetpack Compose, AndroidX, Material 3", "Google, The Android Open Source Project", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("Kotlin, kotlinx.coroutines", "JetBrains", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("Google Sans Flex", "The Google Sans Flex Authors", "SIL OFL 1.1", R.raw.licence_ofl_google_sans_flex),
    InfoNotice("Effect_Tick, KeypressStandard, KeypressSpacebar", "The Android Open Source Project", "Apache-2.0", R.raw.licence_apache),
    InfoNotice("Interface Sounds", "Kenney, Hugo Locurcio", "CC0 1.0", R.raw.licence_cc0_kenney),
)

private val infoBackground: Color @Composable get() = MaterialTheme.colorScheme.surface
private val infoText: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val infoDim: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val infoAccent: Color @Composable get() = MaterialTheme.colorScheme.primary

/** Version name and code of the installed app. */
private fun versionOf(context: Context): String = runCatching {
    @Suppress("DEPRECATION")
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
}.getOrDefault("?")

/** The Infos page: in a tab, or over the screen with [InfoDialog]. */
@Composable
fun InfoContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember { versionOf(context) }
    var shown by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val agpl = stringResource(R.string.info_licence_text)
    val terms = stringResource(R.string.info_terms)
    LazyColumn(
        modifier = modifier.fillMaxSize().background(infoBackground),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                Text(stringResource(R.string.app_name), color = infoText, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.info_version, version), color = infoDim, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { Text(stringResource(R.string.info_based_on), color = infoAccent, style = MaterialTheme.typography.titleSmall) }
        item { InfoParagraph(stringResource(R.string.info_copyright)) }
        item { InfoParagraph(stringResource(R.string.info_licence)) }
        item { InfoParagraph(stringResource(R.string.info_source, INFO_SOURCE)) }
        item { InfoParagraph(stringResource(R.string.info_contact)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(agpl) { shown = agpl to R.raw.licence_agpl }
                Pill(terms) { shown = terms to R.raw.licence_terms }
            }
        }
        if (INFO_NOTICES.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.info_others), color = infoAccent, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.info_others_hint), color = infoDim, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(INFO_NOTICES) { n -> NoticeRow(n) { res -> shown = n.name to res } }
        }
    }
    shown?.let { (title, res) -> LicenceTextDialog(title, res) { shown = null } }
}

/** The Infos page inside a screen that already scrolls (no lazy list in it). */
@Composable
fun InfoColumn(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember { versionOf(context) }
    var shown by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val agpl = stringResource(R.string.info_licence_text)
    val terms = stringResource(R.string.info_terms)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.app_name), color = infoText, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.info_version, version), color = infoDim, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.info_based_on), color = infoAccent, style = MaterialTheme.typography.titleSmall)
        InfoParagraph(stringResource(R.string.info_copyright))
        InfoParagraph(stringResource(R.string.info_licence))
        InfoParagraph(stringResource(R.string.info_source, INFO_SOURCE))
        InfoParagraph(stringResource(R.string.info_contact))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(agpl) { shown = agpl to R.raw.licence_agpl }
            Pill(terms) { shown = terms to R.raw.licence_terms }
        }
        if (INFO_NOTICES.isNotEmpty()) {
            Text(stringResource(R.string.info_others), color = infoAccent, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            Text(stringResource(R.string.info_others_hint), color = infoDim, style = MaterialTheme.typography.bodySmall)
            INFO_NOTICES.forEach { n -> NoticeRow(n) { res -> shown = n.name to res } }
        }
    }
    shown?.let { (title, res) -> LicenceTextDialog(title, res) { shown = null } }
}

/** Infos over the current screen, for an app without tabs. */
@Composable
fun InfoDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Another window: the theme's touch areas are given again.
        WindowTouch {
            Column(Modifier.fillMaxSize().background(infoBackground)) {
                InfoBar(stringResource(R.string.info_title), onDismiss)
                InfoContent(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LicenceTextDialog(title: String, res: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val paragraphs = remember(res) {
        runCatching { context.resources.openRawResource(res).bufferedReader().use { it.readText() } }
            .getOrDefault("")
            .split("\n\n")
            .map { it.trim('\n') }
            .filter { it.isNotBlank() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Another window: the theme's touch areas are given again.
        WindowTouch {
            Column(Modifier.fillMaxSize().background(infoBackground)) {
                InfoBar(title, onDismiss)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(paragraphs) { p -> Text(p, color = infoText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
        }
    }
}

@Composable
private fun InfoBar(title: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = infoText, style = MaterialTheme.typography.titleSmall)
        Pill(stringResource(R.string.info_close), onClick = onClose)
    }
}

@Composable
private fun InfoParagraph(text: String) {
    Text(text, color = infoText, style = MaterialTheme.typography.bodyMedium)
}

/** One of the works used: a M3E list item that opens its licence, plain when the licence has no text to show. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NoticeRow(n: InfoNotice, open: (Int) -> Unit) {
    val name: @Composable () -> Unit = { Text(n.name, style = MaterialTheme.typography.titleSmall) }
    val rights: @Composable () -> Unit = {
        Column {
            Text("${n.author} · ${n.licence}", style = MaterialTheme.typography.bodySmall)
            n.attribution?.let { Text(it, color = infoAccent, style = MaterialTheme.typography.bodySmall) }
        }
    }
    val shapes = ListItemDefaults.segmentedShapes(0, 1)
    val padding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    val res = n.text
    if (res == null) {
        ListItem(modifier = Modifier.fillMaxWidth(), supportingContent = rights, shapes = shapes, colors = groupColors(), contentPadding = padding, content = name)
    } else {
        ListItem(
            onClick = { open(res) },
            modifier = Modifier.fillMaxWidth().focusRing(infoAccent, MaterialTheme.shapes.large),
            supportingContent = rights,
            shapes = shapes,
            colors = groupColors(),
            contentPadding = padding,
            content = name,
        )
    }
}
