package com.meteocool.environment

import com.meteocool.notifications.Registration
import com.meteocool.preferences.Prefs
import com.meteocool.testing.FakeSharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeteocoolEnvironmentTest {

    @After
    fun backToApp() = MeteocoolEnvironment.init(Prefs(FakeSharedPreferences("environment" to "app")))

    @Test
    fun `the stored mode is used`() {
        assertEquals(MeteocoolEnvironment.STAGING, MeteocoolEnvironment.stored(Prefs(FakeSharedPreferences("environment" to "staging"))))
        assertEquals(MeteocoolEnvironment.APP, MeteocoolEnvironment.stored(Prefs(FakeSharedPreferences())))
    }

    /** Demo's API no longer answers, so a registration there must not hold up the one at production. */
    @Test
    fun `the retired demo becomes production, and its registration is forgotten`() {
        val demoApi = "https://api-demo.meteocool.com/"
        val sp = FakeSharedPreferences(
            "environment" to "demo", "registration_origin" to demoApi,
            "push_token" to "t".repeat(64), "notification" to true, "settings_version" to 4,
        )
        val prefs = Prefs(sp)
        assertTrue(Registration.livesElsewhere(prefs.registrationOrigin, MeteocoolEnvironment.APP.apiBase))

        MeteocoolEnvironment.init(prefs)

        assertEquals(MeteocoolEnvironment.APP, MeteocoolEnvironment.current)
        assertEquals("https://app.meteocool.com/", MeteocoolEnvironment.currentApiBase)
        assertFalse(Registration.livesElsewhere(prefs.registrationOrigin, MeteocoolEnvironment.currentApiBase))
        // Everything else is kept: alerts stay on, and the token registers at production.
        assertEquals(
            mapOf("environment" to "app", "push_token" to "t".repeat(64), "notification" to true, "settings_version" to 4),
            sp.all,
        )
        MeteocoolEnvironment.init(prefs)
        assertEquals("app", prefs.environment)
    }

    @Test
    fun `a registration left on demo by an earlier switch is forgotten, the mode kept`() {
        val prefs = Prefs(FakeSharedPreferences("environment" to "staging", "registration_origin" to "https://api-demo.meteocool.com/"))
        MeteocoolEnvironment.init(prefs)
        assertEquals(MeteocoolEnvironment.STAGING, MeteocoolEnvironment.current)
        assertEquals("staging", prefs.environment)
        assertNull(prefs.registrationOrigin)
    }

    @Test
    fun `registrations on other deployments are still removed there first`() {
        listOf("https://app.meteocool.com/", "https://api-next.meteocool.com/", "https://staging.meteocool.com/").forEach {
            val prefs = Prefs(FakeSharedPreferences("environment" to "staging", "registration_origin" to it))
            MeteocoolEnvironment.init(prefs)
            assertEquals(it, prefs.registrationOrigin)
        }
        val fresh = FakeSharedPreferences()
        MeteocoolEnvironment.init(Prefs(fresh))
        assertTrue(fresh.all.isEmpty())
    }

    @Test
    fun `a registration has to move only off another api`() {
        assertFalse(Registration.livesElsewhere(null, "https://app.meteocool.com/"))
        assertFalse(Registration.livesElsewhere("https://app.meteocool.com/", "https://app.meteocool.com/"))
        assertTrue(Registration.livesElsewhere("https://api-next.meteocool.com/", "https://app.meteocool.com/"))
    }

    @Test
    fun `selecting a mode stores it and tells its followers`() {
        val prefs = Prefs(FakeSharedPreferences())
        MeteocoolEnvironment.init(prefs)
        MeteocoolEnvironment.select(MeteocoolEnvironment.STAGING, prefs)
        assertEquals(MeteocoolEnvironment.STAGING, MeteocoolEnvironment.current)
        assertEquals(MeteocoolEnvironment.STAGING, MeteocoolEnvironment.changes.value)
        assertEquals("staging", prefs.environment)
    }

    @Test
    fun `map and api come from the same deployment`() {
        assertEquals("https://app.meteocool.com/", MeteocoolEnvironment.APP.apiBase)
        assertEquals("https://next.meteocool.com", MeteocoolEnvironment.STAGING.webHost)
        assertEquals("https://api-next.meteocool.com/", MeteocoolEnvironment.STAGING.apiBase)
    }

    @Test
    fun `map url names the app version`() {
        assertEquals(
            "https://app.meteocool.com/android.html?version=${com.meteocool.BuildConfig.VERSION_NAME}",
            MeteocoolEnvironment.APP.mapUrl,
        )
        assertEquals("app.meteocool.com", MeteocoolEnvironment.APP.webHostName)
    }

    @Test
    fun `links name the site's own address in production`() {
        assertEquals("meteocool.com", MeteocoolEnvironment.APP.linkHostName)
        assertEquals("next.meteocool.com", MeteocoolEnvironment.STAGING.linkHostName)
        listOf("meteocool.com", "app.meteocool.com", "next.meteocool.com").forEach { assertTrue(it, MeteocoolEnvironment.isMapHost(it)) }
        assertFalse(MeteocoolEnvironment.isMapHost("api-next.meteocool.com"))
    }

    @Test
    fun `a flight opens the map page in meteoair mode`() {
        val version = com.meteocool.BuildConfig.VERSION_NAME
        assertEquals(
            "https://app.meteocool.com/android.html?version=$version&fly=46.31,10.24#meteoair",
            MeteocoolEnvironment.APP.flightUrl("fly=46.31,10.24"),
        )
        assertEquals("https://app.meteocool.com/android.html?version=$version#meteoair", MeteocoolEnvironment.APP.flightUrl(""))
    }

    @Test
    fun `tells the page of a flight from the map`() {
        assertTrue(MeteocoolEnvironment.isFlightPage(MeteocoolEnvironment.APP.flightUrl("fly=46.31,10.24")))
        assertFalse(MeteocoolEnvironment.isFlightPage(MeteocoolEnvironment.APP.mapUrl))
        assertFalse(MeteocoolEnvironment.isFlightPage(null))
    }

    @Test
    fun `stored origins map to their api`() {
        assertEquals("https://api-next.meteocool.com/", MeteocoolEnvironment.apiBaseFor("https://staging.meteocool.com/"))
        assertNull(MeteocoolEnvironment.apiBaseFor("https://api.ng.meteocool.com/"))
    }
}
