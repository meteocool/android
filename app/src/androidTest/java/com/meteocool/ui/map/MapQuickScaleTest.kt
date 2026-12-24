package com.meteocool.ui.map

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.ui.MeteocoolActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real Android touch input through the app's WebView to the map's wheel-input boundary. */
@RunWith(AndroidJUnit4::class)
class MapQuickScaleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MeteocoolActivity>
    private lateinit var web: WebView
    private var ready = false
    private var downTime = 0L

    @Before fun openMap() {
        instrumentation.runOnMainSync {
            val prefs = instrumentation.targetContext.app.prefs
            prefs.notification = false
            prefs.onboardingDone = true
            prefs.mapZoom = false
            MeteocoolEnvironment.testMapOverride = URL
            MeteocoolEnvironment.testApiOverride = "https://127.0.0.1/"
        }
        scenario = ActivityScenario.launch(MeteocoolActivity::class.java)
        scenario.onActivity { activity ->
            web = activity.findViewById<android.view.ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
            web.stopLoading()
            web.loadDataWithBaseURL(URL, PAGE, "text/html", "UTF-8", URL)
        }
        await { js("window.ready === true") == "true" }
        instrumentation.runOnMainSync { assertEquals("Fixture origin", URL, web.url) }
        assertEquals("Readiness function", "true", js(MapRecovery.PROBE_SCRIPT))
        instrumentation.runOnMainSync { web.evaluateJavascript("Android.requestSettings()", null) }
        await { scenario.onActivity { ready = ViewModelProvider(it)[MapViewModel::class.java].pageReady }; ready }
    }

    @After fun closeMap() {
        if (::scenario.isInitialized) scenario.close()
        instrumentation.runOnMainSync {
            MeteocoolEnvironment.testMapOverride = null
            MeteocoolEnvironment.testApiOverride = null
        }
    }

    @Test fun doubleTapDragDownZoomsIn() {
        tapDrag(180f)
        await { js("window.wheels.length").toInt() > 0 }
        assertTrue(js("window.wheels.reduce((sum, wheel) => sum + wheel.deltaY, 0)").toDouble() < 0)
        assertEquals("true", js("window.wheels.every(wheel => wheel.ctrlKey && Math.abs(wheel.deltaY) < 4)"))
        assertTrue(js("window.cancels").toInt() > 0)
    }

    @Test fun doubleTapDragUpZoomsOut() {
        tapDrag(-180f)
        await { js("window.wheels.length").toInt() > 0 }
        assertTrue(js("window.wheels.reduce((sum, wheel) => sum + wheel.deltaY, 0)").toDouble() > 0)
    }

    @Test fun ordinaryPanStillReachesThePage() {
        val (x, y) = point()
        send(MotionEvent.ACTION_DOWN, x, y)
        move(x, y, 140f, 0f)
        send(MotionEvent.ACTION_UP, x + 140, y)
        await { js("window.moves").toInt() > 0 }
        assertEquals("0", js("window.wheels.length"))
    }

    @Test fun ordinaryDoubleTapStillReachesThePage() {
        val (x, y) = point()
        repeat(2) { tap(x, y); SystemClock.sleep(60) }
        await { js("window.ups").toInt() == 2 }
        assertEquals("0", js("window.wheels.length"))
    }

    @Test fun horizontalDragOnTheSecondTapStillPans() {
        val (x, y) = point()
        tap(x, y)
        SystemClock.sleep(60)
        send(MotionEvent.ACTION_DOWN, x, y)
        move(x, y, 180f, 0f)
        send(MotionEvent.ACTION_UP, x + 180, y)
        await { js("window.moves").toInt() > 0 }
        assertEquals("0", js("window.wheels.length"))
    }

    @Test fun wheelZoomDoesNotGoThroughAControlMovedOverTheAnchor() {
        val (x, y) = point()
        tap(x, y)
        SystemClock.sleep(60)
        send(MotionEvent.ACTION_DOWN, x, y)
        // Let the down-point probe finish, then move a control over the anchor.
        SystemClock.sleep(60)
        js("document.getElementById('control').style.top='25%'")
        move(x, y, 0f, 180f)
        send(MotionEvent.ACTION_UP, x, y + 180)
        await { js("window.cancels").toInt() > 0 }
        assertEquals("0", js("window.wheels.length"))
    }

    @Test fun longPressStillReachesThePage() {
        val (x, y) = point()
        send(MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(650)
        send(MotionEvent.ACTION_UP, x, y)
        await { js("window.holds").toInt() == 1 }
        assertEquals("0", js("window.wheels.length"))
    }

    @Test fun doubleTapDragOnAControlIsNotMapZoom() {
        tapDrag(140f, onControl = true)
        await { js("window.moves").toInt() > 0 }
        assertEquals("0", js("window.wheels.length"))
        assertEquals("0", js("window.cancels"))
    }

    @Test fun mapLibreKeepsItsOwnGestureHandling() {
        js("document.querySelector('.ol-viewport').classList.add('maplibre-host')")
        tapDrag(180f)
        await { js("window.moves").toInt() > 0 }
        assertEquals("0", js("window.wheels.length"))
        assertEquals("0", js("window.cancels"))
    }

    @Test fun pinchStillReachesThePage() {
        val (x, y) = point()
        send(MotionEvent.ACTION_DOWN, x, y)
        twoPointers(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x, y, 80f)
        for (step in 1..12) {
            SystemClock.sleep(16)
            twoPointers(MotionEvent.ACTION_MOVE, x, y, 80f + step * 8)
        }
        twoPointers(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x, y, 176f)
        send(MotionEvent.ACTION_UP, x, y)
        await { js("window.ups").toInt() == 2 }
        assertEquals("0", js("window.wheels.length"))
        assertEquals("0", js("window.cancels"))
    }

    @Test fun panWorksAfterQuickScaleEnds() {
        tapDrag(180f)
        await { js("window.wheels.length").toInt() > 0 }
        val before = js("window.moves").toInt()
        SystemClock.sleep(350)
        val (x, y) = point()
        send(MotionEvent.ACTION_DOWN, x, y)
        move(x, y, 140f, 0f)
        send(MotionEvent.ACTION_UP, x + 140, y)
        await { js("window.moves").toInt() > before }
    }

    private fun point(onControl: Boolean = false): Pair<Float, Float> {
        var result = 0f to 0f
        instrumentation.runOnMainSync {
            val at = IntArray(2)
            web.getLocationOnScreen(at)
            result = at[0] + web.width * 0.35f to at[1] + web.height * if (onControl) 0.65f else 0.35f
        }
        return result
    }

    private fun tapDrag(distance: Float, onControl: Boolean = false) {
        val (x, y) = point(onControl)
        tap(x, y)
        SystemClock.sleep(60)
        send(MotionEvent.ACTION_DOWN, x, y)
        move(x, y, 0f, distance)
        send(MotionEvent.ACTION_UP, x, y + distance)
        SystemClock.sleep(250)
    }

    private fun tap(x: Float, y: Float) {
        send(MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(35)
        send(MotionEvent.ACTION_UP, x, y)
    }

    private fun move(x: Float, y: Float, dx: Float, dy: Float) {
        for (step in 1..12) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, x + dx * step / 12, y + dy * step / 12)
        }
    }

    private fun send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val event = MotionEvent.obtain(downTime, now, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
    }

    private fun twoPointers(action: Int, x: Float, y: Float, span: Float) {
        val properties = Array(2) { index -> MotionEvent.PointerProperties().apply {
            id = index
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        val coordinates = Array(2) { index -> MotionEvent.PointerCoords().apply {
            this.x = x + if (index == 0) 0f else span
            this.y = y
            pressure = 1f
            size = 1f
        } }
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 2,
            properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
    }

    private fun js(script: String): String {
        var result = "null"
        val answer = CountDownLatch(1)
        instrumentation.runOnMainSync { web.evaluateJavascript(script) { result = it; answer.countDown() } }
        check(answer.await(5, TimeUnit.SECONDS)) { "WebView did not answer: $script" }
        return result
    }

    private fun await(check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 10_000
        do { if (check()) return; SystemClock.sleep(50) } while (SystemClock.uptimeMillis() < until)
        fail("The expected WebView input did not arrive")
    }

    companion object {
        private const val URL = "https://127.0.0.1/map"
        private const val PAGE = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
<style>html,body,#map,.ol-viewport,canvas{margin:0;width:100%;height:100%;touch-action:none}canvas{background:#dbe7ed}button{position:absolute;left:20%;top:60%;width:50%;height:25%;touch-action:none}</style>
<div id="map"><div class="ol-viewport"><canvas></canvas><button id="control">Timeline control</button></div></div>
<script>
window.wheels=[];window.moves=0;window.ups=0;window.cancels=0;window.holds=0;
let held=null;
document.addEventListener('pointerdown',()=>{clearTimeout(held);held=setTimeout(()=>window.holds++,450)});
document.addEventListener('pointermove',()=>{window.moves++;clearTimeout(held)});
document.addEventListener('pointerup',()=>{window.ups++;clearTimeout(held)});
document.addEventListener('pointercancel',()=>{window.cancels++;clearTimeout(held)});
document.addEventListener('wheel',event=>{window.wheels.push({deltaY:event.deltaY,ctrlKey:event.ctrlKey});event.preventDefault()},{passive:false});
window.settings={injectSettings:()=>{}};window.lm={updateLocation:()=>{}};window.ready=true;Android.requestSettings();
</script>"""
    }
}
