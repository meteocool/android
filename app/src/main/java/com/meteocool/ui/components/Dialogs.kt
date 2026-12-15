package com.meteocool.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.meteocool.R

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text) }
}

/**
 * A message with one or two ways on. [onDismiss] is the second button and
 * what tapping beside the dialog does; without a [confirm] it is the only one.
 */
@Composable
fun MessageDialog(
    message: String,
    onDismiss: () -> Unit,
    title: String? = null,
    confirm: String? = null,
    dismiss: String = stringResource(R.string.dismiss),
    cancelable: Boolean = true,
    onConfirm: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = title?.let { { Text(it) } },
        text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            if (confirm != null) DialogButton(confirm, onConfirm) else DialogButton(dismiss, onDismiss)
        },
        dismissButton = confirm?.let { { DialogButton(dismiss, onDismiss) } },
        properties = DialogProperties(dismissOnBackPress = cancelable, dismissOnClickOutside = cancelable),
    )
}

/** A picker whose choice applies on OK; [content] is its rows and notes. */
@Composable
fun PickerDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { DialogButton(stringResource(android.R.string.ok), onConfirm) },
        dismissButton = { DialogButton(stringResource(android.R.string.cancel), onDismiss) },
    )
}

/**
 * A list to pick one [entries] from, which closes it: with the current one
 * marked when there is a [selected], plain rows otherwise.
 */
@Composable
fun ListDialog(
    title: String,
    entries: List<String>,
    onDismiss: () -> Unit,
    selected: Int? = null,
    dismiss: String = stringResource(android.R.string.cancel),
    onPick: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                entries.forEachIndexed { index, entry ->
                    if (selected != null) ChoiceRow(entry, index == selected) { onPick(index) }
                    else Text(
                        entry,
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(index) }.padding(vertical = 14.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
        confirmButton = { DialogButton(dismiss, onDismiss) },
    )
}

/** One choice of several in a dialog: its name, and a line or a picture on what it means. */
@Composable
fun ChoiceRow(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true,
    picture: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 16.dp).alpha(if (enabled) 1f else 0.38f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            picture?.invoke()
        }
    }
}

/** Small print in a dialog, on what its choices do. */
@Composable
fun DialogNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
}
