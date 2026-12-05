package com.meteocool.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class RainMonitorPolicyTest {

    private val now = 1_800_000_000L

    @Test
    fun `active covered phases keep 60s interval and reset backoff`() {
        val policy = RainMonitorService.MonitorPolicy()
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Delay(120_000L, 240_000L), policy.onTick(null))

        val raining = RainForecast.Phase.Raining(now + 600)
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(raining))

        val approaching = RainForecast.Phase.Approaching(now + 300, now + 900)
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(approaching))

        // Streak was reset by active covered response.
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(null))
    }

    @Test
    fun `dry phase stops immediately`() {
        val policy = RainMonitorService.MonitorPolicy()
        assertEquals(RainMonitorService.TickDecision.Stop, policy.onTick(RainForecast.Phase.Dry))
    }

    @Test
    fun `consecutive failures back off up to 300s and stop at cap`() {
        val policy = RainMonitorService.MonitorPolicy()
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Delay(120_000L, 240_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Delay(240_000L, 360_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Delay(300_000L, 420_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Delay(300_000L, 420_000L), policy.onTick(null))
        assertEquals(RainMonitorService.TickDecision.Stop, policy.onTick(null))
    }

    @Test
    fun `consecutive unavailable responses stop after three ticks`() {
        val policy = RainMonitorService.MonitorPolicy()
        assertEquals(RainMonitorService.TickDecision.Delay(60_000L, 180_000L), policy.onTick(RainForecast.Phase.Unavailable))
        assertEquals(RainMonitorService.TickDecision.Delay(120_000L, 240_000L), policy.onTick(RainForecast.Phase.Unavailable))
        assertEquals(RainMonitorService.TickDecision.Stop, policy.onTick(RainForecast.Phase.Unavailable))
    }
}
