package com.meteocool.widgets

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.preferences.Prefs
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Group
import com.meteocool.ui.components.GroupFooter
import com.meteocool.ui.components.GroupTitle
import com.meteocool.ui.components.ItemRow
import com.meteocool.ui.components.Leave
import com.meteocool.ui.components.ListDialog
import com.meteocool.ui.components.Screen
import com.meteocool.ui.components.screenInsets

/** One thing to choose about a widget: its [entries], the one picked now, and the setup with another. */
private class Option(
    @param:StringRes val title: Int,
    @param:ArrayRes val entries: Int,
    val selected: (WidgetConfig) -> Int,
    val pick: WidgetConfig.(Int) -> WidgetConfig,
)

private fun optionsOf(kind: WidgetKind): List<Option> = buildList {
    if (kind == WidgetKind.FORECAST || kind == WidgetKind.PLACES) {
        add(Option(R.string.widget_range, R.array.widget_ranges, { it.range.ordinal }) { copy(range = WidgetRange.entries[it]) })
    }
    if (kind == WidgetKind.RADAR) {
        add(Option(R.string.widget_area, R.array.widget_areas, { WidgetConfig.zooms.indexOf(it.zoom) }) { copy(zoom = WidgetConfig.zooms[it]) })
        add(Option(R.string.widget_overlay, R.array.widget_overlays, { it.overlay }) { copy(overlay = it) })
    }
    if (kind == WidgetKind.CLOCK) {
        add(Option(R.string.widget_dial, R.array.widget_dials, { it.dialHours - 1 }) { copy(dialHours = it + 1) })
    }
    // The first entry, "as in the app", is no threshold of the widget's own.
    add(Option(R.string.widget_intensity, R.array.widget_intensities, { Prefs.INTENSITIES.indexOf(it.threshold) + 1 }) {
        copy(threshold = Prefs.INTENSITIES.getOrNull(it - 1))
    })
}

/** A widget's setup: its places, what it shows, and Save held at the bottom. */
@Composable
fun WidgetConfigScreen(
    kind: WidgetKind,
    config: WidgetConfig,
    found: List<WidgetPlace>,
    @StringRes searchError: Int?,
    busy: Boolean,
    canSave: Boolean,
    followsInBackground: Boolean,
    onConfig: (WidgetConfig) -> Unit,
    onSearch: (String) -> Unit,
    onQueryChanged: () -> Unit,
    /** One of [found], or null when none was it. */
    onPicked: (WidgetPlace?) -> Unit,
    onCurrentLocation: () -> Unit,
    onLocationAccess: () -> Unit,
    onLeave: () -> Unit,
    onSave: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf<Int?>(null) }
    val focus = LocalFocusManager.current
    val options = optionsOf(kind)
    val onePlace = kind != WidgetKind.PLACES
    val room = onePlace || config.places.size < WidgetConfig.MAX_PLACES
    val current = config.places.any { it.current }

    Screen(
        stringResource(kind.title), onLeave, Modifier.imePadding(), Leave.CLOSE,
        bottomBar = { SaveBar(busy, canSave, onSave) },
    ) { insets ->
        CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(16.dp)) {
            Column(Modifier.widthIn(max = ContentWidth)) {
                if (config.places.isEmpty()) GroupTitle(stringResource(R.string.widget_choose_place))
                else Group(title = stringResource(R.string.widget_choose_place)) {
                    config.places.forEach { place ->
                        row {
                            val name = if (place.current) stringResource(R.string.widget_current_location) else place.name
                            ItemRow(
                                name,
                                icon = if (place.current) R.drawable.ic_location_active else R.drawable.ic_place,
                                trailing = if (onePlace) null else {
                                    {
                                        IconButton(onClick = { onConfig(config.copy(places = config.places - place)) }) {
                                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.widget_remove) + ": " + name)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; onQueryChanged() },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    enabled = room,
                    label = { Text(stringResource(R.string.widget_search_hint)) },
                    leadingIcon = {
                        IconButton(onClick = { focus.clearFocus(); onSearch(query) }, enabled = room) {
                            Icon(painterResource(R.drawable.ic_search), stringResource(R.string.widget_search))
                        }
                    },
                    trailingIcon = if (query.isEmpty()) null else {
                        {
                            IconButton(onClick = { query = ""; onQueryChanged() }) {
                                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.widget_remove))
                            }
                        }
                    },
                    supportingText = searchError?.let { { Text(stringResource(it)) } },
                    isError = searchError != null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch(query) }),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                if (room && !current) {
                    OutlinedButton(onClick = onCurrentLocation, Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                        Icon(painterResource(R.drawable.ic_location_active), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                        Text(stringResource(R.string.widget_current_location), Modifier.padding(start = ButtonDefaults.IconSpacing))
                    }
                }
                GroupFooter(stringResource(R.string.widget_location_help))
                if (current && !followsInBackground) {
                    GroupFooter(stringResource(R.string.widget_background_location_help))
                    TextButton(onClick = onLocationAccess, Modifier.padding(start = 4.dp)) {
                        Text(stringResource(R.string.location_access))
                    }
                }
            }
            Group {
                options.forEachIndexed { index, option ->
                    row {
                        ActionRow(
                            stringResource(option.title),
                            stringArrayResource(option.entries)[option.selected(config).coerceAtLeast(0)],
                        ) { choosing = index }
                    }
                }
            }
        }
    }

    if (found.isNotEmpty()) ListDialog(
        stringResource(R.string.widget_choose_place), found.map { it.name }, onDismiss = { onPicked(null) },
    ) { query = ""; onPicked(found[it]) }
    choosing?.let { options.getOrNull(it) }?.let { option ->
        ListDialog(
            stringResource(option.title), stringArrayResource(option.entries).toList(),
            onDismiss = { choosing = null }, selected = option.selected(config),
        ) { choosing = null; onConfig(option.pick(config, it)) }
    }
}

@Composable
private fun SaveBar(busy: Boolean, enabled: Boolean, onSave: () -> Unit) {
    Column(Modifier.fillMaxWidth().windowInsetsPadding(screenInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)), horizontalAlignment = Alignment.CenterHorizontally) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        Row(Modifier.widthIn(max = ContentWidth + 32.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(onSave, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
                Text(stringResource(R.string.widget_save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
