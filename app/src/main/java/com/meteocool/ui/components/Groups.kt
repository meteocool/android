package com.meteocool.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * Lists in groups, as Android's own Settings has them: a title, the rows as
 * one rounded block with a hairline of background between them, and a note
 * under it.
 */

/** Lines of text and rows stay readable on a tablet. */
val ContentWidth = 640.dp

private const val DISABLED = 0.38f

/** The rows of one [Group], each of them a block of its own. */
class GroupRows internal constructor() {
    internal val rows = mutableListOf<@Composable () -> Unit>()

    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

@Composable
fun Group(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: GroupRows.() -> Unit,
) {
    val rows = GroupRows().apply(content).rows
    Column(modifier.widthIn(max = ContentWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        title?.let { GroupTitle(it) }
        rows.forEachIndexed { index, row -> GroupBlock(index, rows.size, content = row) }
        footer?.let { GroupFooter(it) }
    }
}

@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 6.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
fun GroupFooter(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

/** Row [index] of [count]: round where the group ends, almost square where the next row follows. */
@Composable
fun GroupBlock(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceBright,
    content: @Composable () -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = groupShape(index, count), color = color, content = content)
}

private fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 20.dp else 4.dp
    val bottom = if (index == count - 1) 20.dp else 4.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** A row: what it is, what it is set to under that, and whatever stands at its end. */
@Composable
fun ItemRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        modifier = modifier.alpha(if (enabled) 1f else DISABLED),
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
fun ActionRow(
    title: String,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    ItemRow(title, Modifier.clickable(enabled = enabled, onClick = onClick), detail, icon, enabled, trailing)
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    detail: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    ItemRow(
        title,
        Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        detail,
        enabled = enabled,
        trailing = { Switch(checked, onCheckedChange = null) },
    )
}

/**
 * A slider with one stop per entry of [names], as the iOS app's Intensity
 * Threshold and Notification Timeframe are: it ticks on every step, the name
 * follows while dragging, and [onPick] hears of it only on release, so the
 * registration is posted once rather than at every step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepSliderRow(title: String, names: List<String>, selected: Int, enabled: Boolean = true, onPick: (Int) -> Unit) {
    var position by remember(selected) { mutableIntStateOf(selected) }
    val haptics = LocalHapticFeedback.current
    Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp).alpha(if (enabled) 1f else DISABLED)) {
        // The slider says both.
        Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(
                names[position],
                Modifier.padding(start = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Slider(
            value = position.toFloat(),
            onValueChange = {
                val step = it.roundToInt()
                if (step != position) {
                    position = step
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = names[position]
            },
            enabled = enabled,
            valueRange = 0f..names.lastIndex.toFloat(),
            steps = names.size - 2,
            onValueChangeFinished = { if (position != selected) onPick(position) },
        )
    }
}

/** Centres a list's groups once the window is wider than [ContentWidth]. */
@Composable
fun CenteredColumn(modifier: Modifier = Modifier, spacing: Int = 16, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}
