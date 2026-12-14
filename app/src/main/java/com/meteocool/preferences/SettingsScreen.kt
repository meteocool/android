package com.meteocool.preferences

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meteocool.BuildConfig
import com.meteocool.R
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.experimental.ARStormActivity
import com.meteocool.experimental.FlashToBangActivity
import com.meteocool.push.PushSupport
import com.meteocool.stormlog.StormLogActivity
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Group
import com.meteocool.ui.components.GroupBlock
import com.meteocool.ui.components.ItemRow
import com.meteocool.ui.components.Screen
import com.meteocool.ui.components.StepSliderRow
import com.meteocool.ui.components.SwitchRow
import com.meteocool.weather.RainStatusActivity
import com.meteocool.weather.WeatherTools

private const val GITHUB_URL = "https://github.com/meteocool/android#meteocool---android"
private const val PRIVACY_URL = "https://meteocool.com/privacy.html"

/** From here on the sections stand beside the open one, as Android's settings pattern has it on large screens. */
private val TwoPaneWidth = 600.dp
private val SectionsWidth = 280.dp
private val Margin = 16.dp

/** The pages under Settings, which Licenses offers. [key] names one in the intent that opens it. */
enum class SettingsPage(val key: String, @param:StringRes val title: Int) {
    DATA_SOURCES("data_sources", R.string.data_sources_header),
    LICENCES("licences", R.string.open_source_header),
}

/** The groups of the settings: one below the other on a phone, one at a time on a tablet. */
private enum class Section(@param:StringRes val title: Int) {
    ALERTS(R.string.settings_notifications),
    TOOLS(R.string.weather_tools),
    MAP(R.string.settings_map_view),
    ABOUT(R.string.settings_about);

    companion object {
        /** F-Droid builds cannot receive alerts. */
        val shown: List<Section> = entries.filter {
            when (it) {
                ALERTS -> PushSupport.available
                TOOLS -> WeatherTools.ENABLED
                else -> true
            }
        }
    }
}

/** What the settings ask of their activity. */
private class SettingsActions(
    val onAlerts: (Boolean) -> Unit,
    val onAutoZoom: (Boolean) -> Unit,
    val onFeedback: () -> Unit,
    val onOpen: (String) -> Unit,
    val onPage: (SettingsPage) -> Unit,
)

/**
 * The settings: rain alerts, the map's appearance and about, which leads to
 * the data sources the map credits ([DataSourcesPage]) and the software
 * licences ([LicencesPage]). Back leads from a page to the settings, also from
 * the [first] one, which the map opens straight away.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    first: SettingsPage?,
    onLeave: () -> Unit,
    onAlerts: (Boolean) -> Unit,
    onAutoZoom: (Boolean) -> Unit,
    onBackgroundLocation: () -> Unit,
    onAppSettings: () -> Unit,
    onFeedback: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(first) }
    var section by rememberSaveable { mutableStateOf(if (first != null) Section.ABOUT else Section.shown.first()) }
    val actions = SettingsActions(onAlerts, onAutoZoom, onFeedback, onOpen, onPage = { page = it })

    val kept = rememberSaveableStateHolder()

    BackHandler(enabled = page != null) { page = null }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= TwoPaneWidth) {
            TwoPanes(state, viewModel, actions, section, page, onSection = { section = it; page = null }, onLeave) { page = null }
        } else {
            AnimatedContent(
                page,
                transitionSpec = {
                    // A page comes in from the end and leaves the way it came.
                    val way = if (targetState != null) 1 else -1
                    (slideInHorizontally { it / 10 * way } + fadeIn()) togetherWith (slideOutHorizontally { -it / 10 * way } + fadeOut())
                },
                label = "page",
            ) { shown ->
                // Back from a page, the settings are where they were left.
                if (shown == null) kept.SaveableStateProvider("settings") {
                    Screen(stringResource(R.string.title_settings), onLeave) { insets ->
                        CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets.around())) {
                            Header(Modifier.widthIn(max = ContentWidth).fillMaxWidth())
                            Section.shown.forEach { SectionGroup(it, state, viewModel, actions, titled = true) }
                        }
                    }
                } else {
                    Screen(stringResource(shown.title), { page = null }) { Page(shown, it.around(), onOpen) }
                }
            }
        }
    }
    SettingsDialogs(viewModel, state, onBackgroundLocation, onAppSettings, actions.onPage)
}

/** The bars' insets and a margin for the groups. */
@Composable
private fun PaddingValues.around(start: Dp = Margin, end: Dp = Margin): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction) + start,
        top = calculateTopPadding() + 8.dp,
        end = calculateEndPadding(direction) + end,
        bottom = calculateBottomPadding() + Margin,
    )
}

@Composable
private fun Page(page: SettingsPage, padding: PaddingValues, onOpen: (String) -> Unit) = when (page) {
    SettingsPage.DATA_SOURCES -> DataSourcesPage(padding, onOpen)
    SettingsPage.LICENCES -> LicencesPage(padding)
}

/** A tablet's settings: the sections beside the open one, whose pages take its place. */
@Composable
private fun TwoPanes(
    state: SettingsState,
    viewModel: SettingsViewModel,
    actions: SettingsActions,
    section: Section,
    page: SettingsPage?,
    onSection: (Section) -> Unit,
    onLeave: () -> Unit,
    onPageLeave: () -> Unit,
) {
    Screen(stringResource(R.string.title_settings), onLeave) { insets ->
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.verticalScroll(rememberScrollState())
                    .padding(insets.around(end = 0.dp)).width(SectionsWidth),
            ) {
                Header(Modifier.padding(bottom = 16.dp))
                Section.shown.forEachIndexed { index, entry ->
                    val open = entry == section
                    GroupBlock(
                        index, Section.shown.size,
                        Modifier.padding(bottom = 2.dp),
                        color = if (open) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceBright,
                    ) {
                        ItemRow(
                            stringResource(entry.title),
                            Modifier.selectable(open, role = Role.Tab) { onSection(entry) },
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                // Each section and page scrolls from its own top.
                key(section, page) {
                    if (page == null) {
                        CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets.around())) {
                            SectionGroup(section, state, viewModel, actions, titled = false)
                        }
                    } else {
                        Row(
                            Modifier.padding(top = insets.calculateTopPadding(), start = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onPageLeave) {
                                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                            }
                            Text(
                                stringResource(page.title),
                                Modifier.padding(start = 4.dp).semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        val direction = LocalLayoutDirection.current
                        Page(
                            page,
                            PaddingValues(
                                start = Margin, top = 8.dp,
                                end = insets.calculateEndPadding(direction) + Margin,
                                bottom = insets.calculateBottomPadding() + Margin,
                            ),
                            actions.onOpen,
                        )
                    }
                }
            }
        }
    }
}

/** The top of the settings: the logo, the name and what meteocool is. */
@Composable
private fun Header(modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.rain), contentDescription = null, Modifier.size(48.dp))
        Column(Modifier.padding(start = 16.dp)) {
            Text(stringResource(R.string.site_name), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.tagline),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SectionGroup(
    section: Section,
    state: SettingsState,
    viewModel: SettingsViewModel,
    actions: SettingsActions,
    titled: Boolean,
) {
    val title = if (titled) stringResource(section.title) else null
    when (section) {
        Section.ALERTS -> AlertsGroup(title, state, viewModel, actions)
        Section.TOOLS -> ToolsGroup(title, state)
        Section.MAP -> MapGroup(title, state, viewModel, actions)
        Section.ABOUT -> AboutGroup(title, state, viewModel, actions)
    }
}

@Composable
private fun AlertsGroup(title: String?, state: SettingsState, viewModel: SettingsViewModel, actions: SettingsActions) {
    Group(title = title, footer = stringResource(state.alertsNote)) {
        row { SwitchRow(stringResource(R.string.enable_notifications), state.alerts, onChange = actions.onAlerts) }
        row {
            SwitchRow(
                stringResource(R.string.show_meteorological_details), state.details,
                enabled = state.alerts, onChange = viewModel::setDetails,
            )
        }
        row {
            StepSliderRow(
                stringResource(R.string.intensity_threshold),
                INTENSITY_NAMES.map { stringResource(it) },
                Prefs.INTENSITIES.indexOf(state.intensityDbz),
                enabled = state.alerts,
            ) { viewModel.setIntensity(Prefs.INTENSITIES[it]) }
        }
        row {
            StepSliderRow(
                stringResource(R.string.notification_timeframe),
                Prefs.AHEAD.map { "$it min" },
                Prefs.AHEAD.indexOf(state.aheadMinutes),
                enabled = state.alerts,
            ) { viewModel.setAhead(Prefs.AHEAD[it]) }
        }
        row {
            // Until when the alerts are muted, under the row; the map's bell shows the same mute.
            ActionRow(
                stringResource(R.string.mute_alerts),
                state.mute?.untilText(LocalContext.current),
                R.drawable.ic_notifications_off,
                enabled = state.alerts && !viewModel.muting,
            ) { viewModel.dialog = SettingsDialog.MUTE }
        }
    }
}

/** [Prefs.INTENSITIES], by name. */
private val INTENSITY_NAMES = listOf(
    R.string.level_drizzle, R.string.level_light, R.string.level_rain, R.string.level_intense_rain, R.string.level_heavy_rain,
)

@Composable
private fun ToolsGroup(title: String?, state: SettingsState) {
    val context = LocalContext.current
    val experimental = state.mode == MeteocoolEnvironment.STAGING
    Group(title = title) {
        row { ActionRow(stringResource(R.string.rain_monitor)) { context.open(RainStatusActivity::class.java) } }
        if (!experimental) return@Group
        if (PushSupport.available) {
            row { ActionRow(stringResource(R.string.storm_log_title)) { context.open(StormLogActivity::class.java) } }
        }
        row { ActionRow(stringResource(R.string.experimental_flash_bang)) { context.open(FlashToBangActivity::class.java) } }
        row { ActionRow(stringResource(R.string.experimental_point_menu_ar)) { context.open(ARStormActivity::class.java) } }
    }
}

private fun Context.open(activity: Class<*>) = startActivity(Intent(this, activity))

@Composable
private fun MapGroup(title: String?, state: SettingsState, viewModel: SettingsViewModel, actions: SettingsActions) {
    Group(title = title, footer = stringResource(R.string.map_view_explanation)) {
        row { SwitchRow(stringResource(R.string.two_finger_rotation), state.rotate, onChange = viewModel::setRotate) }
        row { SwitchRow(stringResource(R.string.auto_zoom_after_start), state.autoZoom, onChange = actions.onAutoZoom) }
        row {
            val name = stringResource(baseLayerName(state.baseLayer))
            ActionRow(
                stringResource(R.string.base_map_layer),
                if (state.baseLayer == "system") "$name · ${systemLayerDetail()}" else name,
            ) { viewModel.dialog = SettingsDialog.BASE_MAP }
        }
        row {
            ActionRow(stringResource(R.string.radar_color_map), stringResource(paletteName(state.palette))) {
                viewModel.dialog = SettingsDialog.PALETTE
            }
        }
    }
}

@Composable
private fun AboutGroup(title: String?, state: SettingsState, viewModel: SettingsViewModel, actions: SettingsActions) {
    Group(title = title, footer = stringResource(R.string.version_label, BuildConfig.VERSION_NAME)) {
        row { ActionRow(stringResource(R.string.feedback_and_support), onClick = actions.onFeedback) }
        row { ActionRow(stringResource(R.string.contribute_on_github)) { actions.onOpen(GITHUB_URL) } }
        row { ActionRow(stringResource(R.string.imprint_privacy)) { actions.onOpen(PRIVACY_URL) } }
        row { ActionRow(stringResource(R.string.licences)) { viewModel.dialog = SettingsDialog.LICENCES } }
        row { ActionRow(stringResource(R.string.mode), stringResource(modeName(state.mode))) { viewModel.dialog = SettingsDialog.MODE } }
    }
}
