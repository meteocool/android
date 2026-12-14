package com.meteocool.notifications

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Group
import com.meteocool.ui.components.ItemRow
import com.meteocool.ui.components.MessageDialog
import com.meteocool.ui.components.Screen
import com.meteocool.ui.theme.setScreen
import java.text.DateFormat
import java.util.Date

class PastAlertsActivity : ComponentActivity() {
    private var alerts by mutableStateOf(emptyList<ReceivedAlert>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlertHistory.captureDelivered(this)
        alerts = AlertHistory.load(this)
        setScreen {
            PastAlertsScreen(alerts, onLeave = ::finish) {
                Notifications.clearAll(this)
                AlertHistory.clear(this)
                alerts = AlertHistory.load(this)
            }
        }
    }
}

@Composable
private fun PastAlertsScreen(alerts: List<ReceivedAlert>, onLeave: () -> Unit, onClear: () -> Unit) {
    var clearing by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.past_alerts), onLeave, large = true) { insets ->
        CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(16.dp)) {
            if (alerts.isEmpty()) Text(stringResource(R.string.past_alerts_empty), style = MaterialTheme.typography.bodyLarge)
            else {
                val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                Group {
                    alerts.forEach { alert ->
                        row { ItemRow(alert.title, detail = "${alert.body}\n${format.format(Date(alert.received))}") }
                    }
                }
                OutlinedButton({ clearing = true }, Modifier.widthIn(max = ContentWidth).fillMaxWidth()) {
                    Text(stringResource(R.string.past_alerts_clear))
                }
            }
        }
    }
    if (clearing) MessageDialog(
        stringResource(R.string.past_alerts_clear_confirm),
        onDismiss = { clearing = false },
        confirm = stringResource(R.string.past_alerts_clear),
    ) { clearing = false; onClear() }
}
