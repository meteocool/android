package com.meteocool.ui.map

import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.webkit.WebView
import kotlin.math.ceil
import kotlin.math.ln

/** Android's double-tap-and-drag gesture, delivered through the map's existing wheel input. */
internal class MapQuickScale(private val web: WebView, private val canZoom: () -> Boolean) {
    private var generation = 0
    private var onMap = false
    private var singlePointer = true
    private var consuming = false

    private val scale = ScaleGestureDetector(web.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            if (!singlePointer || !onMap || !canZoom()) return false
            consuming = true
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor.toDouble()
            if (canZoom() && factor.isFinite() && factor > 0) {
                // Convert scale into wheel input, keeping each step in OpenLayers'
                // smooth trackpad range, as in the iOS native-to-wheel bridge.
                val delta = -ln(factor) / ln(2.0) * 100
                val x = detector.focusX / web.width
                val y = detector.focusY / web.height
                if (delta != 0.0 && x.isFinite() && y.isFinite()) {
                    val steps = ceil(kotlin.math.abs(delta) / 3.5).toInt().coerceAtLeast(1)
                    web.evaluateJavascript("""(() => {
                      const x = $x * innerWidth, y = $y * innerHeight;
                      const target = document.elementFromPoint(x, y);
                      if (!($MAP_TARGET)) return;
                      for (let i = 0; i < $steps; i++) target.dispatchEvent(new WheelEvent('wheel', {
                        deltaY: ${delta / steps}, deltaMode: 0, ctrlKey: true,
                        clientX: x, clientY: y, bubbles: true, cancelable: true, composed: true
                      }));
                    })();""", null)
                }
            }
            return true
        }
    }).apply {
        isQuickScaleEnabled = true
        isStylusScaleEnabled = false
    }

    /** Keep every event in the detectors' streams; claim only a one-finger quick scale. */
    fun onTouch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            consuming = false
            onMap = false
            singlePointer = true
            val requested = ++generation
            if (canZoom() && web.width > 0 && web.height > 0) {
                val x = event.x / web.width
                val y = event.y / web.height
                web.evaluateJavascript("""(() => {
                  const target = document.elementFromPoint($x * innerWidth, $y * innerHeight);
                  return !!($MAP_TARGET);
                })();""") { result ->
                    if (requested == generation && canZoom()) onMap = result == "true"
                }
            }
        }
        singlePointer = event.pointerCount == 1
        val wasConsuming = consuming
        scale.onTouchEvent(event)
        if (consuming && !wasConsuming) {
            // End the page's pointer gesture before sending wheel zoom. It must not
            // also pan or open a long-press menu during the native quick scale.
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            try { web.onTouchEvent(cancel) } finally { cancel.recycle() }
        }
        val handled = consuming
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            generation++
            consuming = false
        }
        return handled
    }

    companion object {
        // MapLibre already implements quick zoom. Leave its input and all HTML controls alone.
        private const val MAP_TARGET = "target && target.closest('#map .ol-viewport') && " +
            "!target.closest('.maplibre-host,button,a,input,select,textarea,[role=button],[role=slider],.ol-control')"
    }
}
