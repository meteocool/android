package com.meteocool.preferences

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.meteocool.R
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.Group
import timber.log.Timber

/** One entry of assets/licences.json: the notice a piece of software's licence asks to reproduce. */
internal class Licence(
    @SerializedName("name") val name: String,
    @SerializedName("licence") val licence: String,
    @SerializedName("text") val text: String,
)

/** The names in assets/licences.json (scripts/licences.py) that are translated. */
private val LICENCE_NAMES = mapOf(
    "Android Libraries" to R.string.licence_android_libraries,
    "Py-ART Colour Maps" to R.string.licence_pyart,
    "Web Map Libraries" to R.string.licence_web_map,
)

/** From assets/licences.json, which scripts/licences.py writes. */
private fun loadLicences(context: Context): List<Licence> = try {
    context.assets.open("licences.json").bufferedReader().use {
        Gson().fromJson(it, Array<Licence>::class.java).toList()
    }
} catch (e: Exception) {
    Timber.e(e, "licences.json missing or malformed")
    emptyList()
}

/** The open-source licences, a page of Settings. Each opens in full. */
@Composable
fun LicencesPage(padding: PaddingValues) {
    val context = LocalContext.current
    val licences = remember { loadLicences(context) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun nameOf(licence: Licence) = LICENCE_NAMES[licence.name]?.let { stringResource(it) } ?: licence.name

    CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(padding)) {
        Group(footer = stringResource(R.string.open_source_footer)) {
            licences.forEach { licence -> row { ActionRow(nameOf(licence), licence.licence) { open = licence.name } } }
        }
    }
    licences.firstOrNull { it.name == open }?.let { licence ->
        LicenceDialog(nameOf(licence), licence.text) { open = null }
    }
}

/** One licence in full, selectable so it can be copied; paragraph by paragraph, as the map's alone runs to 50,000 letters. */
@Composable
private fun LicenceDialog(title: String, text: String, onDismiss: () -> Unit) {
    val paragraphs = remember(text) { text.trim().split("\n\n") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            SelectionContainer {
                LazyColumn {
                    items(paragraphs) {
                        // The rule between two notices.
                        if (it.all { letter -> letter == '─' }) HorizontalDivider(Modifier.padding(bottom = 12.dp))
                        else Text(it, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}
