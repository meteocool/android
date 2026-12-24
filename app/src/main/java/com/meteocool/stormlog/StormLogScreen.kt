package com.meteocool.stormlog

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Group
import com.meteocool.ui.components.GroupBlock
import com.meteocool.ui.components.ItemRow
import com.meteocool.ui.components.Leave
import com.meteocool.ui.components.ListDialog
import com.meteocool.ui.components.MessageDialog
import com.meteocool.ui.components.Screen
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

private val Width = Modifier.widthIn(max = ContentWidth).fillMaxWidth()

/** The storms that passed the phone's places: what is kept about them, their list, and one of them in [detail]. */
@Composable
fun StormLogScreen(
    page: StormLogPage,
    entries: List<StormPassage>,
    order: StormSort,
    detail: StormPassage?,
    onLeave: () -> Unit,
    onTurnOn: () -> Unit,
    onRefresh: () -> Unit,
    /** Deletes the log; with true, turns it off as well. */
    onWipe: (Boolean) -> Unit,
    onSort: (StormSort) -> Unit,
    onOpen: (StormPassage) -> Unit,
    onClose: () -> Unit,
    mapUrl: (StormPassage) -> String?,
    onMap: (String) -> Unit,
    onShare: (String) -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf<Boolean?>(null) }
    BackHandler(enabled = detail != null, onBack = onClose)
    if (detail != null) {
        Screen(stringResource(severity(detail.severity)), onClose) { insets ->
            Detail(detail, insets, mapUrl(detail), onMap, onShare)
        }
    } else {
        Screen(stringResource(R.string.storm_log_title), onLeave, leave = Leave.CLOSE) { insets ->
            when (page) {
                StormLogPage.Loading -> Box(Modifier.fillMaxSize().padding(insets), Alignment.Center) { CircularProgressIndicator() }
                StormLogPage.Consent -> Words(insets) {
                    for (text in CONSENT) Text(stringResource(text), Width, style = MaterialTheme.typography.bodyLarge)
                    Button(onTurnOn, Width) { Text(stringResource(R.string.storm_log_turn_on)) }
                }
                is StormLogPage.Message -> Words(insets) {
                    Text(stringResource(page.text), Width, style = MaterialTheme.typography.bodyLarge)
                    Button(page.retry, Width) { Text(stringResource(R.string.storm_log_retry)) }
                    if (page.canTurnOff) OutlinedButton({ asking = true }, Width) { Text(stringResource(R.string.storm_log_turn_off)) }
                }
                StormLogPage.Passages -> Passages(entries, order, insets, onSort, onOpen, onRefresh) { asking = it }
            }
        }
    }
    asking?.let { disable ->
        MessageDialog(
            stringResource(if (disable) R.string.storm_log_turn_off_message else R.string.storm_log_delete_message),
            onDismiss = { asking = null },
            title = stringResource(if (disable) R.string.storm_log_turn_off_title else R.string.storm_log_delete_title),
            confirm = stringResource(if (disable) R.string.storm_log_turn_off_confirm else R.string.storm_log_delete),
            dismiss = stringResource(R.string.storm_log_cancel),
        ) { asking = null; onWipe(disable) }
    }
}

private val CONSENT = listOf(
    R.string.storm_log_onboarding_message, R.string.storm_log_onboarding_saves_text, R.string.storm_log_onboarding_area_text,
    R.string.storm_log_onboarding_server_text, R.string.storm_log_onboarding_off_text, R.string.storm_log_onboarding_footnote,
)

@Composable
private fun Words(insets: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(insets).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun Passages(
    entries: List<StormPassage>,
    order: StormSort,
    insets: PaddingValues,
    onSort: (StormSort) -> Unit,
    onOpen: (StormPassage) -> Unit,
    onRefresh: () -> Unit,
    onAsk: (Boolean) -> Unit,
) {
    val sorted = remember(entries, order) { StormLogRules.sorted(entries, order) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = insets,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            if (sorted.isEmpty()) Text(stringResource(R.string.storm_log_empty), Width.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyLarge)
            else Group(Modifier.padding(vertical = 14.dp)) {
                row { ActionRow(stringResource(R.string.storm_log_sort), stringResource(sortTitle(order))) { sorting = true } }
            }
        }
        itemsIndexed(sorted) { index, passage ->
            GroupBlock(index, sorted.size, Width) {
                val ongoing = if (passage.endedAt == null) "\n" + stringResource(R.string.storm_log_ongoing) else ""
                ActionRow(
                    "${stringResource(severity(passage.severity))} · ${place(passage)}",
                    "${whenText(passage)} · ${distance(passage)}$ongoing",
                ) { onOpen(passage) }
            }
        }
        item {
            Column(Width.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.storm_log_footer), style = MaterialTheme.typography.bodyMedium)
                Button(onRefresh, Width) { Text(stringResource(R.string.storm_log_refresh)) }
                OutlinedButton({ onAsk(false) }, Width) { Text(stringResource(R.string.storm_log_delete)) }
                OutlinedButton({ onAsk(true) }, Width) { Text(stringResource(R.string.storm_log_turn_off)) }
            }
        }
    }
    if (sorting) ListDialog(
        stringResource(R.string.storm_log_sort), StormSort.entries.map { stringResource(sortTitle(it)) },
        onDismiss = { sorting = false }, selected = order.ordinal,
    ) { sorting = false; onSort(StormSort.entries[it]) }
}

@Composable
private fun Detail(p: StormPassage, insets: PaddingValues, url: String?, onMap: (String) -> Unit, onShare: (String) -> Unit) {
    Words(insets) {
        Text(stringResource(R.string.storm_log_track), Width, style = MaterialTheme.typography.titleLarge)
        StormTrack(p, Width.height(240.dp))
        Text(stringResource(R.string.storm_log_area_note), Width, style = MaterialTheme.typography.bodyMedium)
        Group(footer = if (p.endedAt == null) stringResource(R.string.storm_log_ongoing_footer) else null) {
            fun reading(@StringRes label: Int, value: @Composable () -> String) = row { ItemRow(stringResource(label), detail = value()) }
            reading(R.string.storm_log_place) { place(p) }
            reading(R.string.storm_log_when) { whenText(p) }
            reading(R.string.storm_log_closest_label) { distance(p) }
            reading(R.string.storm_log_severity) { stringResource(severity(p.severity)) }
            p.peakDbz?.let { reading(R.string.storm_log_peak) { "${number(it, 0)} dBZ" } }
            p.topKm?.let { reading(R.string.storm_log_top_label) { "${number(it, 1)} km" } }
            p.vil?.let { row { ItemRow("VIL", detail = "${number(it, 0)} kg/m²") } }
            reading(R.string.storm_log_strikes_label) { NumberFormat.getIntegerInstance().format(p.strikes) }
            if (p.hail) reading(R.string.storm_log_hail) { stringResource(R.string.storm_log_yes) }
            if (p.meso) reading(R.string.storm_log_meso) { stringResource(R.string.storm_log_yes) }
        }
        if (url != null) {
            Button({ onMap(url) }, Width) { Text(stringResource(R.string.show_radar)) }
            OutlinedButton({ onShare(url) }, Width) { Text(stringResource(R.string.map_share)) }
        }
    }
}

@Composable
private fun place(p: StormPassage) = p.placeName ?: stringResource(R.string.storm_log_my_location)

@Composable
private fun distance(p: StormPassage) =
    if (p.over) stringResource(R.string.storm_log_over)
    else stringResource(R.string.storm_log_closest, "${number(p.closestKm, if (p.closestKm < 10) 1 else 0)} km")

private fun whenText(p: StormPassage): String {
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    return format.format(Date(p.startedAt)) + (p.endedAt?.let { " – ${format.format(Date(it))}" } ?: "")
}

private fun number(value: Double, digits: Int) = NumberFormat.getNumberInstance().apply {
    minimumFractionDigits = digits
    maximumFractionDigits = digits
}.format(value)

@StringRes
private fun severity(value: Int) = listOf(
    R.string.storm_log_weak, R.string.storm_log_moderate, R.string.storm_log_strong, R.string.storm_log_extreme,
)[value.coerceIn(0, 3)]

@StringRes
private fun sortTitle(value: StormSort) = when (value) {
    StormSort.RECENT -> R.string.storm_log_sort_recent
    StormSort.SEVERITY -> R.string.storm_log_sort_severity
    StormSort.CLOSEST -> R.string.storm_log_sort_closest
    StormSort.DURATION -> R.string.storm_log_sort_duration
    StormSort.LIGHTNING -> R.string.storm_log_sort_lightning
}

private val AreaBlue = Color(35, 135, 230)
private val SeverityColors = listOf(Color(0xff2f9e44), Color(0xfff0b429), Color(0xffe03131), Color(0xff9c36b5))

/** A north-up track diagram with a coarse area, never an exact location pin. */
@Composable
private fun StormTrack(passage: StormPassage, modifier: Modifier) {
    val note = stringResource(R.string.storm_log_area_note)
    Canvas(modifier.semantics { contentDescription = note }) {
        val east = 111_195 * max(cos(Math.toRadians(passage.latitude)), 0.01)
        val radius = StormLogRules.approximateRadius(passage)
        val points = passage.track.map { point ->
            // Keep a track crossing the date line in the same local frame.
            val longitude = ((point.longitude - passage.longitude + 540) % 360) - 180
            longitude * east to (point.latitude - passage.latitude) * 111_195
        }
        val west = min(-radius, points.minOfOrNull { it.first } ?: 0.0)
        val right = max(radius, points.maxOfOrNull { it.first } ?: 0.0)
        val south = min(-radius, points.minOfOrNull { it.second } ?: 0.0)
        val north = max(radius, points.maxOfOrNull { it.second } ?: 0.0)
        val inset = 24.dp.toPx()
        val scale = min((size.width - inset * 2) / (right - west), (size.height - inset * 2) / (north - south))
        fun at(x: Double, y: Double) = Offset(
            (size.width / 2 + (x - (west + right) / 2) * scale).toFloat(),
            (size.height / 2 - (y - (south + north) / 2) * scale).toFloat(),
        )
        val area = (radius * scale).toFloat()
        drawCircle(AreaBlue, area, at(0.0, 0.0), alpha = 0.16f)
        drawCircle(AreaBlue, area, at(0.0, 0.0), style = Stroke(2.dp.toPx()))
        val color = SeverityColors[passage.severity.coerceIn(0, 3)]
        val path = Path()
        points.forEachIndexed { index, (x, y) -> at(x, y).let { if (index == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        drawPath(path, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
        points.lastOrNull()?.let { (x, y) -> drawCircle(color, 6.dp.toPx(), at(x, y)) }
    }
}
