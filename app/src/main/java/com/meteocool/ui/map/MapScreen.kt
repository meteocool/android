package com.meteocool.ui.map

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.meteocool.R
import com.meteocool.ui.components.MessageDialog
import com.meteocool.ui.components.screenInsets
import com.meteocool.ui.map.MapViewModel.LocationButtonState

/** A message over the map. */
enum class MapDialog { LOCATION_NEEDED, LOCATION_DOWNGRADED }

/** What is drawn over the map's page, as [WebMap] says. */
@Stable
class MapUiState {
    /** The buttons in both top corners; hidden while the page has something over them. */
    var controlsShown by mutableStateOf(true)

    /** The buttons that call into the page work only while it runs. */
    var pageControlsEnabled by mutableStateOf(false)

    /**
     * Whether the layers button wears the "new" bubble: what the page
     * announces in its layer switcher, meteoair for now. The page says so on
     * every load (`layerSwitcherNew`, `layerSwitcherNotNew`); a page that
     * says nothing, one from before, has nothing new.
     */
    var layersNew by mutableStateOf(false)

    var location by mutableStateOf(LocationButtonState.OFF)

    /** Whether the rain alerts are muted, or null while they are off and there is nothing to mute. */
    var mute by mutableStateOf<Boolean?>(null)

    /** "Trying again", while the map keeps failing to load. */
    var loadFailing by mutableStateOf(false)

    /** The flight game has the whole screen. */
    var flying by mutableStateOf(false)

    var dialog by mutableStateOf<MapDialog?>(null)

    val snackbar = SnackbarHostState()
}

/** What the buttons over the map do. */
interface MapActions {
    fun openLayers()
    fun locate()
    fun share()
    fun showRadar()
    fun openSettings()
    fun toggleMute()
    fun openDataLicences()
    fun openAppSettings()
}

/** The page's own background and the surface of its cards, so the buttons and the strips beside the page match it. */
private val mapSurface: Color
    @Composable get() = if (isSystemInDarkTheme()) Color(0xFF333333) else Color(0xFFF8F9FA)

private val onMapSurface: Color
    @Composable get() = if (isSystemInDarkTheme()) Color.White else Color.Black

/** The hairline edge of the controls. Shadows barely show on a dark map: the edge carries them there. */
private val mapOutline: Color
    @Composable get() = if (isSystemInDarkTheme()) Color(0x33FFFFFF) else Color(0x1F000000)

/** Core's accent blue. */
private val NewBubble = Color(0xFF007AFF)

/** Material's margin on a phone, its touch target, and the space between two groups. */
private val Margin = 16.dp
private val ControlSize = 48.dp
private val ControlSpacing = 12.dp

/** The Data Licenses line, where the strip under the page is shorter or a button bar is below. */
private val LicencesLine = 20.dp

/**
 * The app's buttons over the map's page ([WebMap.container]), split between
 * the top corners so neither column reaches the page's sheets at the bottom,
 * even on a short phone. At the end, what the map shows: layers, location, a link to
 * the view. At the start, the app: the logo home, then settings and the
 * alerts' mute. Each group is one surface.
 */
@Composable
fun MapScreen(map: WebMap) {
    val state = map.ui
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(screenInsets)) {
            val taps = remember { TapRun() }
            var bursts by remember { mutableIntStateOf(0) }
            var logo by remember { mutableStateOf(Offset.Zero) }
            AnimatedVisibility(state.controlsShown, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.padding(Margin), verticalArrangement = Arrangement.spacedBy(ControlSpacing)) {
                    Logo(Modifier.onGloballyPositioned { logo = it.boundsInRoot().center }) {
                        map.showRadar()
                        if (taps.tap(android.os.SystemClock.elapsedRealtime())) bursts++
                    }
                    ControlGroup {
                        Control(R.drawable.ic_settings, stringResource(R.string.title_settings), onClick = map::openSettings)
                        // Mutes the rain alerts for a day, or unmutes them, in one tap.
                        state.mute?.let { muted ->
                            Control(
                                if (muted) R.drawable.ic_notifications_off else R.drawable.ic_feature_bell,
                                stringResource(if (muted) R.string.mute_unmute else R.string.mute_alerts),
                                onClick = map::toggleMute,
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(state.controlsShown, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.padding(Margin)) {
                    ControlGroup {
                        Control(
                            R.drawable.ic_layer, stringResource(R.string.map_layers),
                            state = if (state.layersNew) stringResource(R.string.layers_new) else null,
                            enabled = state.pageControlsEnabled, onClick = map::openLayers,
                        )
                        LocationControl(state.location, map::locate)
                        // A link to what is on screen; the page's player no longer has a share button in apps.
                        Control(
                            R.drawable.ic_share, stringResource(R.string.map_share),
                            enabled = state.pageControlsEnabled, onClick = map::share,
                        )
                    }
                    if (state.layersNew) NewBubble(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp))
                }
            }
            if (state.loadFailing) LoadStatus(Modifier.align(Alignment.Center))
            Confetti(bursts, logo)
        }
        if (!state.flying) {
            DataLicences(Modifier.align(Alignment.BottomEnd), map::openDataLicences)
        }
        SnackbarHost(
            state.snackbar,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(screenInsets).padding(bottom = LicencesLine),
        )
    }
    when (state.dialog) {
        null -> Unit
        MapDialog.LOCATION_NEEDED -> LocationDialog(
            state, map, stringResource(R.string.location_permission_required), stringResource(R.string.location_permission_general),
        )
        MapDialog.LOCATION_DOWNGRADED -> LocationDialog(
            state, map, stringResource(R.string.location_permission_downgraded_title), stringResource(R.string.location_permission_downgraded_body),
        )
    }
}

@Composable
private fun LocationDialog(state: MapUiState, actions: MapActions, title: String, message: String) {
    MessageDialog(
        message, onDismiss = { state.dialog = null }, title = title, confirm = stringResource(R.string.change_in_settings),
    ) { state.dialog = null; actions.openAppSettings() }
}

/** A floating group of buttons: one surface, one shadow, a hairline edge like the page's own cards. */
@Composable
private fun ControlGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(ControlSize / 2),
        color = mapSurface,
        contentColor = onMapSurface,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, mapOutline),
    ) { Column { content() } }
}

@Composable
private fun Control(
    @DrawableRes icon: Int,
    description: String,
    state: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(
        onClick,
        Modifier.size(ControlSize).semantics { if (state != null) stateDescription = state },
        enabled = enabled,
    ) { Icon(painterResource(icon), description) }
}

@Composable
private fun LocationControl(state: LocationButtonState, onClick: () -> Unit) {
    val (icon, description) = when (state) {
        LocationButtonState.OFF -> R.drawable.ic_location_off to R.string.location_button_off
        LocationButtonState.ACTIVE -> R.drawable.ic_location_active to R.string.location_button_active
        LocationButtonState.TRACKING -> R.drawable.ic_location_tracking to R.string.location_button_tracking
    }
    Control(icon, stringResource(R.string.location_button), stringResource(description), onClick = onClick)
}

/** The way home: a tap brings back the radar map. The same surface as the groups, one button round. */
@Composable
private fun Logo(modifier: Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.show_radar)
    Surface(
        onClick,
        modifier.size(ControlSize).semantics { contentDescription = description },
        shape = CircleShape,
        color = mapSurface,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, mapOutline),
    ) {
        Box(contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.rain), contentDescription = null, Modifier.size(28.dp)) }
    }
}

/** For what is new in the page's layer switcher, hanging off the layers button's corner, which says it too. */
@Composable
private fun NewBubble(modifier: Modifier) {
    Box(
        modifier.height(18.dp).background(NewBubble, CircleShape).padding(horizontal = 6.dp).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) { Text(stringResource(R.string.layers_new), color = Color.White, style = SmallPrint) }
}

private val SmallPrint = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)

/**
 * Data Licenses as small print in the bottom corner, as iOS has it across from
 * Apple's Legal link: in the strip under the page, beside the gesture handle;
 * over a navigation bar with buttons, just above it instead.
 */
@Composable
private fun DataLicences(modifier: Modifier, onClick: () -> Unit) {
    val bar = screenInsets.asPaddingValues().calculateBottomPadding()
    val buttons = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding() > 0.dp
    Box(
        modifier
            .windowInsetsPadding(screenInsets.only(WindowInsetsSides.End))
            .padding(end = Margin / 2, bottom = if (buttons) bar else 0.dp)
            .height(if (buttons) LicencesLine else max(bar, LicencesLine))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.data_licences),
            color = onMapSurface.copy(alpha = 0.6f),
            style = SmallPrint.copy(shadow = Shadow(mapSurface, blurRadius = 4f)),
        )
    }
}

/** "Trying again" while the map keeps failing to load. Not a button and takes no touches: MapRecovery retries on its own. */
@Composable
private fun LoadStatus(modifier: Modifier) {
    Row(
        modifier.padding(32.dp)
            .background(mapSurface, RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            stringResource(R.string.map_load_failed), Modifier.padding(start = 10.dp),
            color = onMapSurface, style = MaterialTheme.typography.bodyMedium,
        )
    }
}
