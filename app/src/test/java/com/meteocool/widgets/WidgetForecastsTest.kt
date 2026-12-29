package com.meteocool.widgets

import com.meteocool.network.ApiClient
import com.meteocool.weather.RainForecast
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WidgetForecastsTest {
    @Test fun `places are read three at a time, in order, and one that fails leaves the others`() = runBlocking {
        val three = CountDownLatch(3)
        val open = AtomicInteger()
        val most = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    most.accumulateAndGet(open.incrementAndGet(), ::maxOf)
                    // The first answers come only once three requests wait for one.
                    three.countDown()
                    val together = three.await(5, TimeUnit.SECONDS)
                    val place = request.requestUrl!!.queryParameter("place")!!.toInt()
                    Thread.sleep(50L * (6 - place))
                    open.decrementAndGet()
                    return if (place == 2 || !together) MockResponse().setResponseCode(503)
                    else MockResponse().setBody("""{"frames":{"1800000000":{"source":"observation","dbz":$place},"1800000300":{"source":"forecast","dbz":0}}}""")
                }
            }
            server.start()
            val rain = (0..5).toList().mapThreeAtATime { place ->
                ApiClient(userAgent = { "test" }).request(server.url("/").toString(), "v3/radar/timeseries?place=$place")
                    ?.takeIf { it.status == 200 }?.let { RainForecast.fromTimeseries(it.body, 20.0) }
            }
            assertEquals(listOf(0.0, 1.0, null, 3.0, 4.0, 5.0), rain.map { it?.dbz?.first() })
            assertTrue("${most.get()} at a time", most.get() == 3)
        }
    }
}
