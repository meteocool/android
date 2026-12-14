package com.meteocool.preferences

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toLowerCase
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.ui.components.ChoiceRow
import com.meteocool.ui.components.DialogNote
import com.meteocool.ui.components.ListDialog
import com.meteocool.ui.components.MessageDialog
import com.meteocool.ui.components.PickerDialog

/** The question, picker or message over the settings, if there is one. */
@Composable
fun SettingsDialogs(
    viewModel: SettingsViewModel,
    state: SettingsState,
    onBackgroundLocation: () -> Unit,
    onAppSettings: () -> Unit,
    onPage: (SettingsPage) -> Unit,
) {
    val close = { viewModel.dialog = null }
    when (viewModel.dialog) {
        null -> Unit
        SettingsDialog.BACKGROUND_LOCATION -> MessageDialog(
            stringResource(R.string.background_location_rationale),
            onDismiss = { close(); viewModel.register() },
            title = stringResource(R.string.background_location_title),
            confirm = stringResource(R.string.action_continue),
            dismiss = stringResource(R.string.action_not_now),
        ) { close(); onBackgroundLocation() }
        SettingsDialog.ALERTS_BLOCKED -> MessageDialog(
            stringResource(R.string.notification_permissions_help), close,
            title = stringResource(R.string.notification_permissions_title),
            confirm = stringResource(R.string.change_in_settings),
        ) { close(); onAppSettings() }
        SettingsDialog.LOCATION_BLOCKED -> MessageDialog(
            stringResource(R.string.location_permission_general), close,
            title = stringResource(R.string.location_permission_required),
            confirm = stringResource(R.string.change_in_settings),
        ) { close(); onAppSettings() }
        SettingsDialog.MUTE -> ListDialog(
            stringResource(R.string.mute_alerts),
            SettingsViewModel.MuteFor.entries.map { stringResource(it.title) },
            close,
        ) { close(); viewModel.mute(SettingsViewModel.MuteFor.entries[it]) }
        SettingsDialog.MUTE_NO_FORECAST -> MessageDialog(stringResource(R.string.mute_no_forecast), close)
        SettingsDialog.MUTE_NO_RAIN -> MessageDialog(stringResource(R.string.mute_no_rain), close)
        SettingsDialog.BASE_MAP -> BaseMapPicker(state.baseLayer, close) { close(); viewModel.setBaseLayer(it) }
        SettingsDialog.PALETTE -> PalettePicker(state.palette, close) { close(); viewModel.setPalette(it) }
        SettingsDialog.MODE -> ModePicker(state.mode, close) { close(); viewModel.setMode(it) }
        SettingsDialog.LICENCES -> ListDialog(
            stringResource(R.string.licences),
            SettingsPage.entries.map { stringResource(it.title) },
            close,
        ) { close(); onPage(SettingsPage.entries[it]) }
    }
}

/* ---- the base map ---------------------------------------------------------- */

@StringRes
internal fun baseLayerName(layer: String): Int = when (layer) {
    "light" -> R.string.basemap_light
    "dark" -> R.string.basemap_dark
    "osm" -> R.string.basemap_osm
    "cyclosm" -> R.string.basemap_cyclosm
    "satellite" -> R.string.basemap_satellite
    else -> R.string.basemap_system
}

/** Which of the two Match System picks now. */
@Composable
private fun systemLayer(): String = if (isSystemInDarkTheme()) "dark" else "light"

/** "Currently light", "Derzeit dunkel". */
@Composable
internal fun systemLayerDetail(): String =
    stringResource(R.string.system_detail, stringResource(baseLayerName(systemLayer())).toLowerCase(Locale.current))

/**
 * Base Map Layer: Match System is a switch above the maps, and greys
 * them out while on, as on iOS. Turning it off goes back to the map picked
 * last, or to the one the system shows now.
 */
@Composable
private fun BaseMapPicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val system = systemLayer()
    var following by rememberSaveable { mutableStateOf(current == "system") }
    var manual by rememberSaveable { mutableStateOf(if (current == "system") system else current) }
    PickerDialog(stringResource(R.string.base_map_layer), onDismiss, { onPick(if (following) "system" else manual) }) {
        Row(
            Modifier.fillMaxWidth().toggleable(following, role = Role.Switch) { following = it }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.basemap_system),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(systemLayerDetail(), style = MaterialTheme.typography.bodyMedium)
            }
            Switch(following, onCheckedChange = null)
        }
        DialogNote(stringResource(R.string.basemap_system_explanation), Modifier.padding(bottom = 8.dp))
        Column(Modifier.selectableGroup()) {
            Prefs.BASE_LAYERS.drop(1).forEach { layer ->
                ChoiceRow(stringResource(baseLayerName(layer)), !following && layer == manual, enabled = !following) { manual = layer }
            }
        }
        DialogNote(stringResource(R.string.basemap_explanation))
    }
}

/* ---- the radar's colours --------------------------------------------------- */

@StringRes
internal fun paletteName(palette: String): Int = when (palette) {
    "nws" -> R.string.colormap_nws
    "pyart_stepseq" -> R.string.colormap_pyart_stepseq
    "homeyer" -> R.string.colormap_homeyer
    "lang" -> R.string.colormap_lang
    else -> R.string.colormap_classic
}

/** Radar Color Map: each palette with its colour bar, drizzle to hail, and what it is for. */
@Composable
private fun PalettePicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(current) }
    PickerDialog(stringResource(R.string.radar_color_map), onDismiss, { onPick(selection) }) {
        Column(Modifier.selectableGroup()) {
            Prefs.COLOR_MAPPINGS.forEach { palette ->
                ChoiceRow(
                    stringResource(paletteName(palette)), palette == selection,
                    picture = { ColorBar(palette, Modifier.padding(top = 6.dp)) },
                ) { selection = palette }
            }
        }
        DialogNote(stringResource(R.string.colormap_explanation))
    }
}

/**
 * A palette as a bar, drizzle to hail. Steps below the palette's first entry
 * stay transparent, as on the map; the outline keeps the pale low end visible
 * on a light background.
 */
@Composable
private fun ColorBar(palette: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    Canvas(modifier.fillMaxWidth().height(14.dp).clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
        val steps = size.width.toInt().coerceAtLeast(1)
        for (step in 0 until steps) {
            val dbz = RadarPalette.BAR_FROM_DBZ + (step + 0.5) / steps * (RadarPalette.BAR_TO_DBZ - RadarPalette.BAR_FROM_DBZ)
            val rgb = RadarPalette.colour(dbz, palette) ?: continue
            drawRect(Color(0xFF000000.toInt() or rgb), Offset(step.toFloat(), 0f), Size(1f, size.height))
        }
    }
}

/* ---- the mode -------------------------------------------------------------- */

@StringRes
internal fun modeName(mode: MeteocoolEnvironment): Int = when (mode) {
    MeteocoolEnvironment.APP -> R.string.mode_production
    MeteocoolEnvironment.STAGING -> R.string.experimental_features
}

/** Mode: the deployment the app talks to. A tap moves the selection, OK applies it. */
@Composable
private fun ModePicker(current: MeteocoolEnvironment, onDismiss: () -> Unit, onPick: (MeteocoolEnvironment) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(current) }
    PickerDialog(stringResource(R.string.mode), onDismiss, { onPick(selection) }) {
        Column(Modifier.selectableGroup()) {
            MeteocoolEnvironment.entries.forEach { mode ->
                val detail = when (mode) {
                    MeteocoolEnvironment.APP -> R.string.mode_production_detail
                    MeteocoolEnvironment.STAGING -> R.string.mode_experimental_detail
                }
                ChoiceRow(stringResource(modeName(mode)), mode == selection, detail = stringResource(detail)) { selection = mode }
            }
        }
        DialogNote(stringResource(R.string.mode_footer))
    }
}
