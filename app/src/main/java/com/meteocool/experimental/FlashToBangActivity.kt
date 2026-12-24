package com.meteocool.experimental

import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.meteocool.R
import com.meteocool.permissions.PermUtils
import com.meteocool.ui.components.CenteredColumn
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.Screen
import com.meteocool.ui.theme.setScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/** What the screen says right now; [FlashToBangActivity.update] makes a new one ten times a second. */
private data class FlashToBangState(
    val ready: Boolean = false,
    val status: String = "",
    val report: String = "",
    val target: String = "",
    val hint: String = "",
    val matched: Boolean = false,
)

class FlashToBangActivity : ExperimentalActivity() {
    private val session = FlashToBangRules.Session()
    private val strikes = LinkedHashSet<Strike>()
    private lateinit var feed: StormFeed
    private var state by mutableStateOf(FlashToBangState())
    private var feedOk = false
    private var locating = false
    private var manualLocation: Job? = null
    private var lastTick = 0.0
    private val wallAnchor = System.currentTimeMillis() / 1_000.0
    private val monoAnchor = SystemClock.elapsedRealtime()
    private fun now() = wallAnchor + (SystemClock.elapsedRealtime() - monoAnchor) / 1_000.0
    private fun decimal(n: Double) = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(n)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!enabled) return
        feed = StormFeed()
        state = FlashToBangState(status = getString(R.string.experimental_ar_finding_location))
        setScreen {
            FlashToBangScreen(
                state, onLeave = ::finish, onLocate = ::requestLocation, onAppSettings = ::appSettings, onTap = ::tap,
                onMap = {
                    session.measurement?.match?.strike?.point?.let { openMap("?layer=lightning&lat=${it.latitude}&lon=${it.longitude}&zoom=12") }
                },
            )
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { refreshLocation(); while (true) { delay(30_000); refreshLocation() } }
                launch {
                    while (true) {
                        place?.let { point ->
                            val found = feed.strikes(point, now())
                            feedOk = found != null
                            if (found != null) {
                                val additions = found.filter { it !in strikes }
                                strikes.addAll(found)
                                if (now() - lastTick > 0.2 && additions.any { now() - it.time < 10 && GeoMath.distance(point, it.point) <= FlashToBangRules.TICK_WITHIN }) {
                                    lastTick = now(); haptic(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                            update()
                        }
                        delay(3_000)
                    }
                }
                launch { while (true) { update(); delay(100) } }
            }
        }
        if (!PermUtils.isLocationPermissionGranted(this)) requestLocation()
    }

    private fun haptic(effect: Int) = window.decorView.performHapticFeedback(effect)

    private fun tap() {
        val point = place ?: return
        when (session.tap(now(), point)) {
            FlashToBangRules.Session.Tap.FLASH -> haptic(HapticFeedbackConstants.VIRTUAL_KEY)
            FlashToBangRules.Session.Tap.BANG -> haptic(HapticFeedbackConstants.LONG_PRESS)
            FlashToBangRules.Session.Tap.IGNORED -> Unit
        }
        update()
    }

    override fun permissionsChanged() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        manualLocation?.cancel()
        manualLocation = lifecycleScope.launch { refreshLocation() }
    }
    private suspend fun refreshLocation() {
        if (locating) return
        locating = true
        try { locate() } finally { locating = false }
        update()
    }
    private fun update() {
        val now = now()
        strikes.removeAll { now - it.time > FlashToBangRules.KEEP_FOR }
        val previous = session.measurement?.match
        session.update(now, strikes)
        if (previous == null && session.measurement?.match != null) haptic(HapticFeedbackConstants.LONG_PRESS)
        val status = when {
            place == null -> getString(R.string.experimental_ar_location_denied)
            !feedOk -> getString(R.string.experimental_ar_status_failed)
            else -> ""
        }
        val counting = session.phase == FlashToBangRules.Session.Phase.COUNTING
        val measurement = session.measurement
        val report = when {
            session.phase == FlashToBangRules.Session.Phase.TOO_FAR -> getString(R.string.experimental_no_thunder)
            measurement == null -> ""
            else -> buildString {
                val match = measurement.match
                if (match != null) {
                    append("${decimal(match.distance / 1_000)} km ${GeoMath.compass8(match.bearing)} (${match.bearing.toInt()}°)\n")
                    val quality = when (match.quality) {
                        FlashToBangRules.Quality.CLOSE -> R.string.experimental_flash_bang_close
                        FlashToBangRules.Quality.FAIR -> R.string.experimental_flash_bang_fair
                        FlashToBangRules.Quality.LOOSE -> R.string.experimental_flash_bang_loose
                    }
                    append(getString(R.string.experimental_flash_bang_matched, DateFormat.getTimeInstance().format(Date((match.strike.time * 1_000).toLong())), getString(quality)))
                    append('\n')
                } else {
                    append(getString(R.string.experimental_flash_bang_about, decimal(measurement.estimate / 1_000))); append('\n')
                    append(getString(if (measurement.searching) R.string.experimental_flash_bang_searching else R.string.experimental_flash_bang_no_match)); append('\n')
                }
                append(getString(R.string.experimental_flash_bang_counted_about, decimal(measurement.gap), decimal(measurement.estimate / 1_000)))
                if (measurement.withinStrikingRange) append("\n" + getString(R.string.experimental_flash_bang_shelter))
            }
        }
        state = FlashToBangState(
            ready = place != null,
            status = status,
            report = report,
            target = getString(if (counting) R.string.experimental_flash_bang_thunder else R.string.experimental_flash_bang_flash) +
                if (counting) "\n${decimal((now - session.flash).coerceAtLeast(0.0))} s" else "",
            hint = getString(if (counting) R.string.experimental_flash_bang_thunder_hint else R.string.experimental_flash_bang_flash_hint),
            matched = measurement?.match != null,
        )
    }
    override fun onStop() {
        manualLocation?.cancel()
        if (session.phase == FlashToBangRules.Session.Phase.COUNTING) session.reset()
        session.measurement?.searching = false
        super.onStop()
    }
}

@Composable
private fun FlashToBangScreen(
    state: FlashToBangState,
    onLeave: () -> Unit,
    onLocate: () -> Unit,
    onAppSettings: () -> Unit,
    onTap: () -> Unit,
    onMap: () -> Unit,
) {
    Screen(stringResource(R.string.experimental_flash_bang), onLeave) { insets ->
        CenteredColumn(Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(16.dp), spacing = 12) {
            val width = Modifier.widthIn(max = ContentWidth).fillMaxWidth()
            Text(stringResource(R.string.experimental_safety), width, style = MaterialTheme.typography.bodyMedium)
            if (state.status.isNotEmpty()) Text(state.status, width, style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onLocate, width) { Text(stringResource(R.string.location_button)) }
            OutlinedButton(onAppSettings, width) { Text(stringResource(R.string.experimental_ar_open_settings)) }
            if (state.report.isNotEmpty()) Text(state.report, width, style = MaterialTheme.typography.titleLarge)
            DownButton(state.target, state.hint, state.ready, width, onTap)
            Text(stringResource(R.string.experimental_flash_bang_flash_hint), width, style = MaterialTheme.typography.bodyMedium)
            if (state.matched) Button(onMap, width) { Text(stringResource(R.string.experimental_flash_bang_show)) }
        }
    }
}

/** A button that counts from the moment it is touched, as every tenth of a second is 34 metres. */
@Composable
private fun DownButton(text: String, hint: String, enabled: Boolean, modifier: Modifier, onDown: () -> Unit) {
    val down by rememberUpdatedState(onDown)
    Surface(
        modifier.heightIn(min = 100.dp).alpha(if (enabled) 1f else 0.38f)
            .pointerInput(enabled) {
                if (enabled) awaitEachGesture {
                    awaitFirstDown().consume()
                    down()
                }
            }
            .clearAndSetSemantics {
                contentDescription = hint
                role = Role.Button
                if (enabled) onClick { down(); true } else disabled()
            },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primary,
    ) {
        Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
        }
    }
}
