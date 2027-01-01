package com.meteocool.ui.map

import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.service.ForegroundLocationService
import com.meteocool.ui.MeteocoolActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.fail
import org.junit.rules.ExternalResource
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The map's screen, showing [body] in place of core's page.
 *
 * A server on the device hands the page out, so the app loads it as it loads
 * the real one. A page put into the WebView over an address that does not
 * answer is lost again when MapRecovery retries that address.
 */
class MapPageRule(private val body: String) : ExternalResource() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = MockWebServer()
    private val pages = AtomicInteger()
    private var scenario: ActivityScenario<MeteocoolActivity>? = null
    lateinit var web: WebView
        private set
    lateinit var viewModel: MapViewModel
        private set

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path != "/map") return MockResponse().setResponseCode(404)
                return MockResponse().setHeader("Content-Type", "text/html")
                    .setBody(body + START.replace("PAGE_NUMBER", "${pages.incrementAndGet()}"))
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val url = "http://127.0.0.1:${server.port}/map"
        onMain {
            val prefs = instrumentation.targetContext.app.prefs
            prefs.notification = false
            prefs.onboardingDone = true
            prefs.mapZoom = false
            MeteocoolEnvironment.testMapOverride = url
            MeteocoolEnvironment.testApiOverride = "https://127.0.0.1/"
        }
        // A rule whose before() fails gets no after().
        try {
            open()
        } catch (e: Throwable) {
            after()
            throw e
        }
    }

    private fun open() {
        scenario = ActivityScenario.launch(MeteocoolActivity::class.java).onActivity { activity ->
            web = activity.findViewById<ViewGroup>(R.id.webContainer).getChildAt(0) as WebView
            viewModel = ViewModelProvider(activity)[MapViewModel::class.java]
            // Running as far as the app knows, so the device's own fixes stay out of the tests.
            viewModel.locationService.stop()
            ForegroundLocationService::class.java.getDeclaredField("isRunning")
                .apply { isAccessible = true }.setBoolean(viewModel.locationService, true)
        }
        awaitPage(1)
    }

    override fun after() {
        scenario?.close()
        onMain {
            instrumentation.targetContext.app.prefs.mapZoom = false
            MeteocoolEnvironment.testMapOverride = null
            MeteocoolEnvironment.testApiOverride = null
        }
        server.shutdown()
    }

    /** Waits for load [number] of the page to have its settings, which the app injects once the page has reported in. */
    fun awaitPage(number: Int) =
        await(PAGE_TIMEOUT_MS) { js("window.page === $number && window.ready === true") == "true" }

    fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    fun js(script: String): String {
        var result = "null"
        val answer = CountDownLatch(1)
        onMain { web.evaluateJavascript(script) { result = it; answer.countDown() } }
        check(answer.await(5, TimeUnit.SECONDS)) { "WebView did not answer: $script" }
        return result
    }

    fun await(timeoutMs: Long = 10_000, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + timeoutMs
        do { if (check()) return; SystemClock.sleep(50) } while (SystemClock.uptimeMillis() < until)
        fail("What the test waits for on the map's page did not happen")
    }

    private companion object {
        /** The first page also waits for the WebView's own start, which takes a busy emulator more than ten seconds. */
        const val PAGE_TIMEOUT_MS = 30_000L

        /** Reports in a moment after the page loads, as core's does. */
        const val START = """<script>
window.page=PAGE_NUMBER;
window.settings={injectSettings:()=>{window.ready=true}};
setTimeout(()=>Android.requestSettings(),300);
</script>"""
    }
}
