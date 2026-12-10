package com.meteocool.shared

import com.meteocool.shared.api.MeteocoolApi
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MeteocoolApiTest {
    private val server = MockWebServer()
    private lateinit var api: MeteocoolApi

    @Before
    fun setUp() {
        server.start()
        api = MeteocoolApi(OkHttpClient(), api = server.url("/"), data = server.url("/"))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `asks for the merged timeseries`() = runTest {
        server.enqueue(MockResponse().setBody("""{"products":{"merged":{"60":{"values":{"tile_id":"t","encoding":"rvp6-u8"}}}}}"""))
        val frames = api.radarFrames()
        assertEquals("/v3/radar/timeseries?products=merged", server.takeRequest().path)
        assertEquals(60L, frames?.newestObservation)
    }

    @Test
    fun `asks for storms in the box since an hour ago`() = runTest {
        server.enqueue(MockResponse().setBody("""{"type":"FeatureCollection","features":[]}"""))
        val geoJson = api.storms(doubleArrayOf(-10.0, 35.0, 30.0, 60.5), nowSeconds = 3600)
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/storms?bbox=-10.00%2C35.00%2C30.00%2C60.50&since=1970-01-01T00%3A00%3A00Z"))
        assertTrue(geoJson!!.contains("FeatureCollection"))
    }

    @Test
    fun `a failed request is null`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertNull(api.lightning())
        server.shutdown()
        assertNull(api.motion())
    }
}
