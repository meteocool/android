package com.meteocool.notifications

import android.content.SharedPreferences
import com.google.gson.JsonParser
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.location.MeteocoolLocation
import com.meteocool.network.ApiClient
import com.meteocool.preferences.Prefs
import com.meteocool.testing.FakeSharedPreferences
import com.meteocool.weather.RainForecast
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RegistrationManagerTest {

    private lateinit var server: MockWebServer

    private class FakePlatform : RegistrationManager.Platform {
        var pushSupported = true
        var notificationsEnabled = true
        var locationGranted = true
        var backgroundLocationGranted = true
        var reportedPermission = "always"
        var language = "en"
        var pressureReads = 0
        var pressureHpa = 1013.25f
        var forecastCalls = 0
        var forecast: RainForecast? = null
        var elapsedNanos = 1_000L * 1_000_000_000L
        var timeMillis = 1_800_000_000_000L

        override fun pushSupported(prefs: Prefs): Boolean = pushSupported
        override fun areNotificationsEnabled(): Boolean = notificationsEnabled
        override fun isLocationPermissionGranted(): Boolean = locationGranted
        override fun isBackgroundLocationPermissionGranted(): Boolean = backgroundLocationGranted
        override fun reportedPermission(): String = reportedPermission
        override fun language(): String = language
        override suspend fun readPressure(): Float {
            pressureReads += 1
            return pressureHpa
        }
        override suspend fun forecast(lat: Double, lon: Double): RainForecast? {
            forecastCalls += 1
            return forecast
        }
        override fun clearNotifications() = Unit
        override fun elapsedRealtimeNanos(): Long = elapsedNanos
        override fun currentTimeMillis(): Long = timeMillis
    }

    private fun fix(
        lat: Double = 48.14,
        lon: Double = 11.58,
        accuracy: Float = 20f,
        elapsedNanos: Long = 1_000L * 1_000_000_000L,
        timeMillis: Long = 1_800_000_000_000L,
    ) = MeteocoolLocation(lat, lon, 520.0, accuracy, -1f, -1f, -1f, timeMillis, elapsedNanos)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        MeteocoolEnvironment.testApiOverride = server.url("/").toString()
        MeteocoolEnvironment.init(Prefs(FakeSharedPreferences("environment" to "app")))
    }

    @After
    fun tearDown() {
        MeteocoolEnvironment.testApiOverride = null
        MeteocoolEnvironment.init(Prefs(FakeSharedPreferences("environment" to "app")))
        server.shutdown()
    }

    private fun manager(
        prefs: Prefs,
        platform: FakePlatform,
        scope: TestScope,
        currentLocation: suspend () -> MeteocoolLocation? = { null },
    ) = RegistrationManager(
        prefs = prefs,
        api = ApiClient(),
        scope = scope.backgroundScope,
        currentLocation = currentLocation,
        platform = platform,
    )

    private fun validPrefs(): Prefs = Prefs(
        FakeSharedPreferences(
            Prefs.NOTIFICATION to true,
            Prefs.PUSH_TOKEN to "a".repeat(64),
        )
    )

    @Test
    fun `an update that can show silent alerts registers that on the next fix, moved or not`() = runTest {
        val prefs = validPrefs()
        repeat(2) { server.enqueue(MockResponse().setBody("""{"success":true}""")) }
        assertTrue(manager(prefs, FakePlatform(), this).submit(fix(), background = true))
        assertTrue(manager(prefs, FakePlatform(), this).submit(fix(), background = true))
        assertEquals("nothing is new", 1, server.requestCount)

        // What the version before left behind.
        prefs.registrationFingerprint = JsonParser.parseString(prefs.registrationFingerprint).asJsonObject
            .apply { assertTrue(remove("androidSilentAlerts").asBoolean) }.toString()
        assertTrue(manager(prefs, FakePlatform(), this).submit(fix(), background = true))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `refreshRegistration after submit does not re-POST when only pressure differs`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))

        val f = fix()
        assertTrue(reg.submit(f, background = false))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // Same fix and settings via refreshRegistration(readPressure = false): no second POST.
        reg.refreshRegistration().join()
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)
    }

    @Test
    fun `stationary background submit skips barometer and POST across cold restarts`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))

        val initial = manager(prefs, platform, this)
        val firstFix = fix()
        assertTrue(initial.submit(firstFix, background = false))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // New RegistrationManager instance simulates a fresh cold WorkManager process.
        val coldWorkerManager = manager(prefs, platform, this)
        platform.elapsedNanos += 900L * 1_000_000_000L
        platform.timeMillis += 900_000L
        val stationaryFix = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        assertTrue(coldWorkerManager.submit(stationaryFix, background = true))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // Moving > 500m after >= 60s in background MUST read barometer and POST.
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val movedFix = fix(lat = 48.15, elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        assertTrue(coldWorkerManager.submit(movedFix, background = true))
        assertEquals(2, server.requestCount)
        assertEquals(2, platform.pressureReads)
    }

    @Test
    fun `stationary background submit still runs on rain mute or settings drift`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))

        val initial = manager(prefs, platform, this)
        assertTrue(initial.submit(fix(), background = false))
        assertEquals(1, server.requestCount)

        // Settings drift (aheadMinutes changed): must NOT skip background post.
        prefs.sp.edit().putString(Prefs.NOTIFICATION_TIME, "30").commit()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val coldWorkerManager = manager(prefs, platform, this)
        assertTrue(coldWorkerManager.submit(fix(), background = true))
        assertEquals(2, server.requestCount)
        assertEquals(2, platform.pressureReads)

        // Active "rain" mute: must keep updating even while stationary.
        val nowSec = platform.timeMillis / 1000
        val rainForecast = RainForecast(nowSec, 300, listOf(25.0, 25.0, 0.0), 1, 20.0)
        platform.forecast = rainForecast
        AlertMute.save(prefs, AlertMute.rain(rainForecast, nowSec))
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(coldWorkerManager.submit(fix(), background = true))
        assertEquals(3, server.requestCount)
        assertEquals(3, platform.pressureReads)

        // Timed mute expiry must also trigger a background update to clear pausedUntil.
        AlertMute.save(prefs, AlertMute("day", nowSec + 60))
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(coldWorkerManager.submit(fix(), background = true))
        assertEquals(4, server.requestCount)

        platform.timeMillis += 120_000L
        platform.elapsedNanos += 120L * 1_000_000_000L
        val afterExpiry = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(coldWorkerManager.submit(afterExpiry, background = true))
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `transient HTTP failure preserves persisted lastPostedLocation`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        val priorFingerprint = prefs.registrationFingerprint
        assertNotNull(priorFingerprint)

        // Settings change followed by transient 500 failure must keep prior lastPostedLocation & fingerprint.
        prefs.sp.edit().putString(Prefs.NOTIFICATION_TIME, "40").commit()
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"success":false}"""))
        assertFalse(reg.submit(fix(), background = true))
        assertEquals(firstFix, prefs.lastPostedLocation)
        assertEquals(priorFingerprint, prefs.registrationFingerprint)
    }

    @Test
    fun `AlertMute save inside postLocked does not trigger settings listener loop`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val nowSec = platform.timeMillis / 1000
        // Set up an active "rain" mute whose forecast now shows dry -> postLocked clears it.
        AlertMute.save(prefs, AlertMute("rain", nowSec + 300, rainBegan = true))
        platform.forecast = RainForecast(nowSec, 300, listOf(0.0, 0.0, 0.0), 1, 20.0)

        var listenerRefreshes = 0
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in Prefs.REGISTRATION_SETTINGS) {
                listenerRefreshes += 1
                reg.refreshRegistration()
            }
        }
        prefs.sp.registerOnSharedPreferenceChangeListener(listener)

        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(fix(), background = true))
        assertEquals(0, listenerRefreshes)
        assertEquals(1, server.requestCount)
    }

    private fun takeIntensity(): Int =
        JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject.get("intensity").asInt

    @Test
    fun `stationary foreground submit posts intensity change after failed refresh without location`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this, currentLocation = { null })
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(20, takeIntensity())

        // Age lastFix past MAX_FIX_AGE_NANOS so refreshRegistration must call currentLocation (returns null).
        platform.elapsedNanos += 301L * 1_000_000_000L
        platform.timeMillis += 301_000L
        prefs.sp.edit().putString(Prefs.NOTIFICATION_INTENSITY, "41").commit()
        reg.refreshRegistration().join()
        assertTrue(reg.syncFailed.value)
        assertEquals(1, server.requestCount)

        // Subsequent stationary foreground fix must still POST intensity 41 and clear syncFailed.
        val stationaryFix = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(stationaryFix, background = false))
        assertEquals(2, server.requestCount)
        assertFalse(reg.syncFailed.value)
        assertEquals(41, takeIntensity())
    }

    @Test
    fun `stationary foreground submit posts intensity change even without prior syncFailed`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(20, takeIntensity())
        assertFalse(reg.syncFailed.value)

        prefs.sp.edit().putString(Prefs.NOTIFICATION_INTENSITY, "41").commit()
        assertFalse(reg.syncFailed.value)

        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(2, server.requestCount)
        assertFalse(reg.syncFailed.value)
        assertEquals(41, takeIntensity())
    }

    @Test
    fun `reverting intensity after failed update still posts reverted value`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(20, takeIntensity())

        prefs.sp.edit().putString(Prefs.NOTIFICATION_INTENSITY, "41").commit()
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"success":false}"""))
        reg.refreshRegistration().join()
        assertTrue(reg.syncFailed.value)
        assertEquals(41, takeIntensity())

        prefs.sp.edit().putString(Prefs.NOTIFICATION_INTENSITY, "20").commit()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        reg.refreshRegistration().join()
        assertEquals(3, server.requestCount)
        assertFalse(reg.syncFailed.value)
        assertEquals(20, takeIntensity())
    }

    @Test
    fun `stationary foreground submit with active rain mute does not re-read barometer or re-POST`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)

        val nowSec = platform.timeMillis / 1000
        val rainForecast = RainForecast(nowSec, 300, listOf(25.0, 25.0, 0.0), 1, 20.0)
        platform.forecast = rainForecast
        AlertMute.save(prefs, AlertMute.rain(rainForecast, nowSec))

        // First foreground fix after enabling rain mute posts the updated pausedUntil once.
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(2, server.requestCount)
        assertEquals(2, platform.pressureReads)
        assertEquals(1, platform.forecastCalls)

        // Consecutive stationary foreground fix must NOT read barometer or POST again.
        platform.elapsedNanos += 10L * 1_000_000_000L
        platform.timeMillis += 10_000L
        val nextFix = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        assertTrue(reg.submit(nextFix, background = false))
        assertEquals(2, server.requestCount)
        assertEquals(2, platform.pressureReads)
        assertEquals(1, platform.forecastCalls)
    }

    @Test
    fun `failing mute forecast is not hammered on subsequent fixes within cooldown`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val nowSec = platform.timeMillis / 1000
        val rainForecast = RainForecast(nowSec, 300, listOf(25.0, 25.0, 0.0), 1, 20.0)
        platform.forecast = null
        AlertMute.save(prefs, AlertMute.rain(rainForecast, nowSec))

        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(fix(), background = false))
        assertEquals(1, platform.forecastCalls)

        // Moved fix 60 s later still triggers post_location, but must not re-call failing forecast within 600 s.
        platform.elapsedNanos += 60L * 1_000_000_000L
        platform.timeMillis += 60_000L
        val movedFix = fix(lat = 48.15, elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(movedFix, background = false))
        assertEquals(2, server.requestCount)
        assertEquals(1, platform.forecastCalls)
    }

    @Test
    fun `stationary foreground submit with stale fix returns false`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        val firstFix = fix()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        assertTrue(reg.submit(firstFix, background = false))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)

        platform.elapsedNanos += 301L * 1_000_000_000L
        platform.timeMillis += 301_000L
        assertFalse(reg.submit(firstFix, background = false))
        assertEquals(1, server.requestCount)
        assertEquals(1, platform.pressureReads)
    }

    @Test
    fun `stationary foreground submit with pending checkCoverage respects retry cooldown and skips barometer`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        reg.checkCoverageAfterRegistration()

        // Initial submit succeeds on post_location, coverage request fails with 500.
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"fail"}"""))
        assertTrue(reg.submit(fix(), background = false))
        assertEquals(2, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // 10 s later: still within 30 s cooldown -> no barometer read, no POST, no coverage request.
        platform.elapsedNanos += 10L * 1_000_000_000L
        platform.timeMillis += 10_000L
        val fix10s = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        assertTrue(reg.submit(fix10s, background = false))
        assertEquals(2, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // 35 s total: cooldown elapsed -> retries POST + coverage without reading barometer; coverage succeeds.
        platform.elapsedNanos += 25L * 1_000_000_000L
        platform.timeMillis += 25_000L
        val fix35s = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        server.enqueue(MockResponse().setBody("""{"domain":"de"}"""))
        assertTrue(reg.submit(fix35s, background = false))
        assertEquals(4, server.requestCount)
        assertEquals(1, platform.pressureReads)

        // 40 s later: coverage already resolved -> no further retries.
        platform.elapsedNanos += 40L * 1_000_000_000L
        platform.timeMillis += 40_000L
        val fix75s = fix(elapsedNanos = platform.elapsedNanos, timeMillis = platform.timeMillis)
        assertTrue(reg.submit(fix75s, background = false))
        assertEquals(4, server.requestCount)
        assertEquals(1, platform.pressureReads)
    }

    @Test
    fun `canRegisterInBackground requires background location permission`() = runTest {
        val prefs = validPrefs()
        val platform = FakePlatform()
        val reg = manager(prefs, platform, this)
        assertTrue(reg.canRegister())
        assertTrue(reg.canRegisterInBackground())

        platform.backgroundLocationGranted = false
        assertTrue(reg.canRegister())
        assertFalse(reg.canRegisterInBackground())
    }
}
