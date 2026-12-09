package com.meteocool.preferences

import com.meteocool.location.MeteocoolLocation
import com.meteocool.testing.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsTest {

    @Test
    fun `ahead stays within what the backend accepts`() {
        assertEquals(15, Prefs.clampAhead(null))
        assertEquals(5, Prefs.clampAhead(0))
        assertEquals(45, Prefs.clampAhead(60))
        assertEquals(25, Prefs.clampAhead(25))
        assertEquals(20, Prefs.clampAhead(23))
    }

    @Test
    fun `intensity is one of the offered thresholds`() {
        assertEquals(20, Prefs.clampIntensity(10))
        assertEquals(20, Prefs.clampIntensity(null))
        assertEquals(41, Prefs.clampIntensity(41))
        assertEquals(14, Prefs.clampIntensity(14))
    }

    @Test
    fun `settings from before 4·0 are dropped, onboarding with them`() {
        val sp = FakeSharedPreferences("is_intro_completed" to true, "notification" to true, "map_rotate" to true)
        val legacy = FakeSharedPreferences("fb_token" to "old")
        val prefs = Prefs(sp)
        assertTrue(prefs.resetOldSettings(legacy))
        assertEquals(mapOf(Prefs.SETTINGS_VERSION to Prefs.CURRENT_SETTINGS_VERSION), sp.all)
        assertTrue(legacy.all.isEmpty())
        assertFalse(prefs.onboardingDone)
    }

    @Test
    fun `a fresh install is only stamped, a current one left alone`() {
        val fresh = FakeSharedPreferences()
        assertFalse(Prefs(fresh).resetOldSettings(FakeSharedPreferences()))
        assertEquals(Prefs.CURRENT_SETTINGS_VERSION, fresh.getInt(Prefs.SETTINGS_VERSION, 0))

        val current = FakeSharedPreferences(Prefs.SETTINGS_VERSION to 4, "onboarding_done" to true)
        assertFalse(Prefs(current).resetOldSettings(FakeSharedPreferences()))
        assertTrue(Prefs(current).onboardingDone)
    }

    @Test
    fun `lastPostedLocation persists full coordinates independently of lastLocation`() {
        val prefs = Prefs(FakeSharedPreferences())
        val posted = MeteocoolLocation(48.137154, 11.576124, 520.5, 12.5f, 3.2f, 1.5f, 90f, 1_790_000_000_123L, 42_000_000_000L)
        prefs.lastPostedLocation = posted
        prefs.registrationFingerprint = "fp-1"
        assertEquals(posted, prefs.lastPostedLocation)
        assertEquals("fp-1", prefs.registrationFingerprint)
        assertNull(prefs.lastLocation(300_000))

        prefs.lastPostedLocation = null
        prefs.registrationFingerprint = null
        assertNull(prefs.lastPostedLocation)
        assertNull(prefs.registrationFingerprint)
    }

    @Test
    fun `alert mute is not in listener-triggered registration settings`() {
        assertFalse(Prefs.ALERT_MUTE in Prefs.REGISTRATION_SETTINGS)
    }

    @Test
    fun `the forecast sheet remembers being collapsed`() {
        val sp = FakeSharedPreferences()
        assertFalse(Prefs(sp).forecastSheetCollapsed)
        Prefs(sp).forecastSheetCollapsed = true
        // A new Prefs over the same file: the next app start.
        assertTrue(Prefs(sp).forecastSheetCollapsed)
        Prefs(sp).forecastSheetCollapsed = false
        assertFalse(Prefs(sp).forecastSheetCollapsed)
    }

    @Test
    fun `details mode is off until it is switched on, and survives a restart`() {
        val sp = FakeSharedPreferences()
        assertFalse(Prefs(sp).mapDetailsMode)
        Prefs(sp).mapDetailsMode = true
        assertTrue(Prefs(sp).mapDetailsMode)
        assertTrue(sp.getBoolean(Prefs.MAP_DETAILS_MODE, false))
        Prefs(sp).mapDetailsMode = false
        assertFalse(Prefs(sp).mapDetailsMode)
    }

    @Test
    fun `alerts seen until survives a restart`() {
        val sp = FakeSharedPreferences()
        Prefs(sp).alertsSeenUntil = 1_800_000_000_000L
        assertEquals(1_800_000_000_000L, Prefs(sp).alertsSeenUntil)
    }

    @Test
    fun `alerts seen until starts at the first read, so earlier alerts are not unseen`() {
        val sp = FakeSharedPreferences()
        assertEquals(1_700_000_000_000L, Prefs(sp) { 1_700_000_000_000L }.alertsSeenUntil)
        // Kept: a later read, even on another start, does not move it on.
        assertEquals(1_700_000_000_000L, Prefs(sp) { 1_800_000_000_000L }.alertsSeenUntil)
    }
}
