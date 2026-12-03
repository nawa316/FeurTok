package com.feurtok.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class UnlockTimerManagerTest {

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun sessionUnlocksChosenSurfacesAndCountsDown() {
        val store = InMemoryStore()
        val config = FeurConfig(store)
        val timer = UnlockTimerManager(store, ZoneOffset.UTC)
        val start = epoch(2026, 6, 1, 10, 0)

        assertTrue(timer.setEnabled(true, permanentLock = false, nowMs = start))
        assertTrue(timer.setAllowanceMinutes(30, permanentLock = false, nowMs = start))
        assertTrue(timer.toggleSurface(Surface.LIVE, true, permanentLock = false, nowMs = start))
        assertTrue(timer.startOrResumeSession(start))

        val mid = epoch(2026, 6, 1, 10, 10)
        val effective = timer.effectiveBlockedSurfaces(config.snapshot(), mid)
        assertFalse(Surface.LIVE in effective)
        assertTrue(Surface.INFINITE_SCROLL in effective)
        assertEquals(20 * 60_000L, timer.state(mid).effectiveRemainingMs(mid))

        // Pause preserves remaining 20m and re-blocks LIVE.
        assertTrue(timer.pauseSession(mid))
        val afterPause = timer.effectiveBlockedSurfaces(config.snapshot(), epoch(2026, 6, 1, 10, 25))
        assertTrue(Surface.LIVE in afterPause)
        assertEquals(20 * 60_000L, timer.state(epoch(2026, 6, 1, 10, 25)).remainingMs)
    }

    @Test
    fun dailyRefillResetsAtMidnight() {
        val store = InMemoryStore()
        val timer = UnlockTimerManager(store, ZoneOffset.UTC)
        val day1 = epoch(2026, 6, 1, 22, 0)

        timer.setEnabled(true, permanentLock = false, nowMs = day1)
        timer.setAllowanceMinutes(15, permanentLock = false, nowMs = day1)
        timer.toggleSurface(Surface.SHOP, true, permanentLock = false, nowMs = day1)
        timer.skipSession(day1)
        assertEquals(0L, timer.state(day1).remainingMs)

        val day2 = epoch(2026, 6, 2, 0, 5)
        assertEquals(15 * 60_000L, timer.state(day2).remainingMs)
    }

    @Test
    fun permanentLockAllowsNarrowingTimerOnly() {
        val store = InMemoryStore()
        val timer = UnlockTimerManager(store, ZoneOffset.UTC)
        val now = epoch(2026, 6, 1, 12, 0)

        timer.setEnabled(true, permanentLock = false, nowMs = now)
        timer.setAllowanceMinutes(60, permanentLock = false, nowMs = now)
        timer.toggleSurface(Surface.LIVE, true, permanentLock = false, nowMs = now)

        assertFalse(timer.setAllowanceMinutes(120, permanentLock = true, nowMs = now))
        assertFalse(timer.toggleSurface(Surface.SHOP, true, permanentLock = true, nowMs = now))

        assertTrue(timer.setAllowanceMinutes(30, permanentLock = true, nowMs = now))
        assertTrue(timer.setPeriod(RefillPeriod.WEEKLY, permanentLock = true, nowMs = now))
        assertFalse(timer.setPeriod(RefillPeriod.DAILY, permanentLock = true, nowMs = now))
        assertTrue(timer.toggleSurface(Surface.LIVE, false, permanentLock = true, nowMs = now))
    }

    @Test
    fun formatDurationHandlesMinutesAndHours() {
        assertEquals("05:00", UnlockTimerManager.formatDuration(5 * 60_000L))
        assertEquals("1:05:30", UnlockTimerManager.formatDuration((3600 + 330) * 1000L))
    }
}
