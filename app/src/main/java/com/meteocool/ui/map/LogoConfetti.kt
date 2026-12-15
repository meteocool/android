package com.meteocool.ui.map

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

class TapRun {
    private val times = ArrayDeque<Long>()
    fun tap(now: Long): Boolean {
        while (times.isNotEmpty() && now - times.first() > 1000) times.removeFirst()
        times.addLast(now)
        if (times.size < 3) return false
        times.clear()
        return true
    }
}

private val COLORS = listOf(0xff007aff, 0xff60b3d4, 0xff34d65b, 0xffffe200, 0xffff9300, 0xffe90000, 0xff9300ef).map { Color(it) }

/** Three quick taps on the logo, at [origin]: a burst of confetti for each new count of [bursts], and a still one where animations are off. */
@Composable
fun Confetti(bursts: Int, origin: Offset) {
    var shown by remember { mutableStateOf(false) }
    var calm by remember { mutableStateOf(false) }
    var corner by remember { mutableStateOf(Offset.Zero) }
    val progress = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(bursts) {
        if (bursts == 0) return@LaunchedEffect
        calm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()
        progress.snapTo(0f)
        shown = true
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (calm) delay(600) else progress.animateTo(1f, tween(2500, easing = FastOutSlowInEasing))
        shown = false
    }
    if (!shown) return
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { corner = it.positionInRoot() }) {
        val from = origin - corner
        repeat(42) { index ->
            val angle = (index % 14) * Math.PI / 26
            val speed = (0.25 + (index % 7) * 0.06) * size.width
            val distance = if (calm) 25.0 + index else progress.value * speed
            val fall = if (calm) 0.0 else progress.value * progress.value * size.height * 0.7
            drawCircle(
                COLORS[index % COLORS.size],
                radius = 3.dp.toPx(),
                center = Offset((from.x + cos(angle) * distance).toFloat(), (from.y + sin(angle) * distance + fall).toFloat()),
                alpha = if (calm) 0.8f else 1 - progress.value,
            )
        }
    }
}
