package com.meteocool.ui.map

import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.MeteocoolLocation
import com.meteocool.location.service.ForegroundLocationService
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.map.MapViewModel.LocationButtonState
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** What a page that reloads itself, as core's service worker makes it, is told about the position. */
@RunWith(AndroidJUnit4::class)
class MapReloadTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MeteocoolActivity>
    private lateinit var web: WebView
    private lateinit var viewModel: MapViewModel
    private val pages = AtomicInteger()
    private lateinit var server: MockWebServer

    @Before fun openMap() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path != "/map") return MockResponse().setResponseCode(404)
                return MockResponse().setHeader("Content-Type", "text/html")
                    .setBody(PAGE.replace("PAGE_NUMBER", "${pages.incrementAndGet()}"))
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val url = "http://127.0.0.1:${server.port}/map"
        instrumentation.runOnMainSync {
            val prefs = instrumentation.targetContext.app.prefs
            prefs.notification = false
            prefs.onboardingDone = true
            prefs.mapZoom = false
            MeteocoolEnvironment.testMapOverride = url
            MeteocoolEnvironment.testApiOverride = "https://127.0.0.1/"
        }
        scenario = ActivityScenario.launch(MeteocoolActivity::class.java)
        scenario.onActivity { activity ->
            web = activity.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
            viewModel = ViewModelProvider(activity)[MapViewModel::class.java]
            // Running as far as the app knows, so the device's own fixes stay out of this.
            viewModel.locationService.stop()
            ForegroundLocationService::class.java.getDeclaredField("isRunning")
                .apply { isAccessible = true }.setBoolean(viewModel.locationService, true)
        }
        awaitPage(1)
    }

    @After fun closeMap() {
        if (::scenario.isInitialized) scenario.close()
        instrumentation.runOnMainSync {
            instrumentation.targetContext.app.prefs.mapZoom = false
            MeteocoolEnvironment.testMapOverride = null
            MeteocoolEnvironment.testApiOverride = null
        }
        server.shutdown()
    }

    @Test fun centresAgainOnTheLastFix() {
        locate()
        reload()
        assertEquals(listOf("48.1,11.5,false,true"), updates(1))
        // Once: later fixes only move the dot.
        onMain { deliver(fix(48.2)) }
        assertEquals("48.2,11.5,false,false", updates(2).last())
    }

    @Test fun zoomsAgainWithAutoZoom() {
        locate()
        onMain { viewModel.prefs.mapZoom = true }
        reload()
        assertEquals(listOf("48.1,11.5,true,true"), updates(1))
    }

    @Test fun zoomsAgainWhileFollowing() {
        locate()
        onMain {
            viewModel.autoFocus = true
            viewModel.setButtonState(LocationButtonState.TRACKING)
        }
        reload()
        assertEquals(listOf("48.1,11.5,true,true"), updates(1))
    }

    @Test fun anOldFixIsNotCentredOn() {
        locate(fix(48.1, ageMinutes = 10))
        reload()
        onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,true"), updates(1))
    }

    @Test fun staysWhereALinkPlacedTheView() {
        locate()
        onMain { viewModel.openLink("?view=50,8,9") }
        reload()
        onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,false"), updates(1))
    }

    @Test fun theFlightPageIsNotCentred() {
        locate()
        js("location.hash = '#meteoair'")
        reload()
        onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,false"), updates(1))
    }

    @Test fun thePlainMapIsCentredWhateverLinkWasOpenBefore() {
        locate()
        onMain { viewModel.openLink("?view=50,8,9") }
        onMain { viewModel.reloadMap() }
        awaitPage(2)
        assertEquals(listOf("48.1,11.5,false,true"), updates(1))
    }

    /** The location button on, and its first fix already spent on the page that is up. */
    private fun locate(fix: MeteocoolLocation = fix(48.1)) {
        onMain {
            viewModel.setButtonState(LocationButtonState.ACTIVE)
            deliver(fix)
            viewModel.autoFocusOnce = false
            viewModel.zoomOnce = false
        }
    }

    private fun fix(latitude: Double, ageMinutes: Long = 0) = MeteocoolLocation(
        latitude, 11.5, -1.0, 15f, -1f, -1f, -1f, System.currentTimeMillis() - ageMinutes * 60_000,
        SystemClock.elapsedRealtimeNanos() - TimeUnit.MINUTES.toNanos(ageMinutes),
    )

    private fun deliver(fix: MeteocoolLocation) {
        (viewModel.fixes as MutableLiveData<MeteocoolLocation>).value = fix
    }

    private fun reload() {
        js("location.reload()")
        awaitPage(2)
    }

    /** Waits for the page's settings, which the app injects once the page has reported in. */
    private fun awaitPage(number: Int) = await { js("window.page === $number && window.ready === true") == "true" }

    /** The updateLocation() calls of the page that is up, once there are [count]. */
    private fun updates(count: Int): List<String> {
        await { js("window.updates.length").toInt() >= count }
        return js("window.updates.join(';')").trim('"').split(';')
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun js(script: String): String {
        var result = "null"
        val answer = CountDownLatch(1)
        onMain { web.evaluateJavascript(script) { result = it; answer.countDown() } }
        check(answer.await(5, TimeUnit.SECONDS)) { "WebView did not answer: $script" }
        return result
    }

    private fun await(check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 10_000
        do { if (check()) return; SystemClock.sleep(50) } while (SystemClock.uptimeMillis() < until)
        fail("The page was not told in time")
    }

    companion object {
        /** Reports in a moment after it loads, as core's page does. */
        private const val PAGE = """<!doctype html><div id="map"></div>
<script>
window.updates=[];window.page=PAGE_NUMBER;
window.lm={updateLocation:(lat,lon,accuracy,zoom,focus)=>window.updates.push([lat,lon,zoom,focus].join())};
window.openLink=()=>{};
window.settings={injectSettings:()=>{window.ready=true}};
setTimeout(()=>Android.requestSettings(),300);
</script>"""
    }
}
