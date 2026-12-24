package com.meteocool.experimental

import android.view.TextureView
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.meteocool.R
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.Group
import com.meteocool.ui.components.Leave
import com.meteocool.ui.components.ListDialog
import com.meteocool.ui.components.Screen
import com.meteocool.ui.components.SwitchRow

/** What lies over the AR screen. */
internal sealed interface ARStormDialog {
    class Choice(val title: String, val entries: List<String>, val onPick: (Int) -> Unit) : ARStormDialog
    class Storm(val title: String, val message: String, val onMap: () -> Unit, val onShow: () -> Unit) : ARStormDialog
}

/** What [ARStormActivity] says around its picture. */
@Stable
internal class ARStormState {
    var status by mutableStateOf("")
    var details by mutableStateOf("")
    var storms by mutableIntStateOf(0)
    var mode by mutableStateOf(StormCut.Mode.LIVE)
    var amount by mutableFloatStateOf(0.5f)
    var sliderValue by mutableStateOf<String?>(null)
    var motionAvailable by mutableStateOf(false)
    var extrapolate by mutableStateOf(false)
    var rotation by mutableStateOf(true)
    var lightning by mutableStateOf(true)
    var marking by mutableStateOf(false)
    var marker by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<ARStormDialog?>(null)
}

internal interface ARStormActions {
    fun leave()
    fun startCamera()
    fun preview()
    fun listStorms()
    fun pickHistory()
    fun latest()
    fun pickMode(mode: StormCut.Mode)
    fun setAmount(amount: Float)
    fun resetAlignment()
    fun appSettings()
    fun alignSun()
    fun setExtrapolate(on: Boolean)
    fun setRotation(on: Boolean)
    fun setLightning(on: Boolean)
    fun mark()
    fun openMarker()
    fun removeMarker()
}

@StringRes
private fun modeName(mode: StormCut.Mode): Int = MODE_NAMES[mode.ordinal]

private val MODE_NAMES = listOf(
    R.string.experimental_ar_mode_live, R.string.experimental_ar_mode_peel, R.string.experimental_ar_mode_slice,
    R.string.experimental_ar_mode_turn, R.string.experimental_ar_mode_track, R.string.experimental_ar_mode_floor,
    R.string.experimental_ar_mode_shells, R.string.experimental_ar_mode_shaft, R.string.experimental_ar_mode_tops,
)

/** The storm over the camera's picture, or on its own, above everything that can be changed about it. */
@Composable
internal fun ARStormScreen(state: ARStormState, camera: TextureView, scene: StormView, actions: ARStormActions) {
    var modes by remember { mutableStateOf(false) }
    Screen(stringResource(R.string.experimental_point_menu_ar), actions::leave, leave = Leave.CLOSE) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Text(state.status, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            // A view in Compose may paint beyond its bounds, and the scene paints its whole canvas.
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                AndroidView({ camera }, Modifier.fillMaxSize())
                AndroidView({ scene }, Modifier.fillMaxSize())
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    state.details, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
                val mode = stringResource(modeName(state.mode))
                Group {
                    row { ActionRow(mode, state.sliderValue?.ifEmpty { null }) { modes = true } }
                    if (state.mode.ordinal in 1..5) row {
                        Slider(
                            state.amount, actions::setAmount,
                            Modifier.padding(horizontal = 16.dp).semantics { contentDescription = mode },
                        )
                    }
                    row { SwitchRow(stringResource(R.string.experimental_ar_menu_extrapolate), state.extrapolate, enabled = state.motionAvailable, onChange = actions::setExtrapolate) }
                    row { SwitchRow(stringResource(R.string.experimental_ar_menu_rotation), state.rotation, onChange = actions::setRotation) }
                    row { SwitchRow(stringResource(R.string.experimental_ar_menu_lightning), state.lightning, onChange = actions::setLightning) }
                }
                Buttons(
                    stringResource(R.string.experimental_ar_status_storms, state.storms) to actions::listStorms,
                    stringResource(R.string.experimental_point_menu_ar) to actions::startCamera,
                )
                Buttons(
                    stringResource(R.string.experimental_history) to actions::pickHistory,
                    stringResource(R.string.experimental_latest) to actions::latest,
                )
                Buttons(
                    stringResource(R.string.experimental_ar_alignment_preview) to actions::preview,
                    stringResource(R.string.experimental_ar_menu_reset_alignment) to actions::resetAlignment,
                )
                Buttons(
                    stringResource(R.string.experimental_ar_menu_sun_fix) to actions::alignSun,
                    stringResource(R.string.experimental_ar_open_settings) to actions::appSettings,
                )
                Buttons(stringResource(if (state.marking) R.string.experimental_ar_mark_cancel else R.string.experimental_ar_mark) to actions::mark)
                Text(stringResource(R.string.experimental_ar_mark_hint), style = MaterialTheme.typography.bodyMedium)
                state.marker?.let { marker ->
                    Text(marker, style = MaterialTheme.typography.bodyMedium)
                    Buttons(
                        stringResource(R.string.experimental_ar_open_on_map) to actions::openMarker,
                        stringResource(R.string.experimental_ar_marker_remove) to actions::removeMarker,
                    )
                }
            }
        }
    }
    if (modes) ListDialog(
        stringResource(R.string.experimental_point_menu_ar), StormCut.Mode.entries.map { stringResource(modeName(it)) },
        onDismiss = { modes = false }, selected = state.mode.ordinal,
    ) { modes = false; actions.pickMode(StormCut.Mode.entries[it]) }
    val close = { state.dialog = null }
    when (val dialog = state.dialog) {
        null -> Unit
        is ARStormDialog.Choice -> ListDialog(dialog.title, dialog.entries, close, dismiss = stringResource(R.string.experimental_ar_close)) {
            close()
            dialog.onPick(it)
        }
        is ARStormDialog.Storm -> AlertDialog(
            onDismissRequest = close,
            title = { Text(dialog.title) },
            text = { Text(dialog.message) },
            confirmButton = {
                TextButton({ close(); dialog.onMap() }) { Text(stringResource(R.string.experimental_ar_open_on_map)) }
            },
            dismissButton = {
                TextButton({ close(); dialog.onShow() }) { Text(stringResource(R.string.experimental_point_menu_ar)) }
                TextButton(close) { Text(stringResource(R.string.experimental_ar_close)) }
            },
        )
    }
}

/** One button, or two side by side. */
@Composable
private fun Buttons(vararg buttons: Pair<String, () -> Unit>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { (text, onClick) -> OutlinedButton(onClick, Modifier.weight(1f)) { Text(text) } }
    }
}
