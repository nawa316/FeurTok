package com.feurtok.app.core

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

enum class RefillPeriod(val key: String, val label: String, val description: String) {
    DAILY("daily", "Daily", "Refills every day at midnight"),
    WEEKLY("weekly", "Weekly", "Refills every Monday at midnight");

    companion object {
        fun fromKey(key: String?): RefillPeriod =
            entries.firstOrNull { it.key == key } ?: DAILY
    }
}

data class TimerState(
    val enabled: Boolean,
    val period: RefillPeriod,
    val allowanceMinutes: Int,
    val unlockedSurfaces: Set<Surface>,
    val remainingMs: Long,
    val sessionRunning: Boolean,
    val sessionStartedAtMs: Long,
    val lastRefillKey: Long,
) {
    fun effectiveRemainingMs(nowMs: Long): Long {
        if (!sessionRunning) return remainingMs.coerceAtLeast(0L)
        val elapsed = (nowMs - sessionStartedAtMs).coerceAtLeast(0L)
        return (remainingMs - elapsed).coerceAtLeast(0L)
    }

    fun isActivelyUnlocking(nowMs: Long): Boolean =
        enabled && sessionRunning && effectiveRemainingMs(nowMs) > 0L

    fun isSurfaceUnlocked(surface: Surface, nowMs: Long): Boolean =
        isActivelyUnlocking(nowMs) && surface in unlockedSurfaces
}

/**
 * Manages FeurTok's Unlock Timer: a bounded daily or weekly time allowance
 * during which selected blocked surfaces temporarily work again.
 *
 * Under Permanent Lock, the timer stays usable but can only be narrowed
 * (lower allowance, fewer unlocked surfaces, or daily -> weekly), never expanded.
 */
class UnlockTimerManager(
    private val store: KeyValueStore,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {

    fun state(nowMs: Long = System.currentTimeMillis()): TimerState {
        syncRefill(nowMs)
        val enabled = store.getBoolean(KEY_ENABLED, false)
        val period = RefillPeriod.fromKey(store.getString(KEY_PERIOD, RefillPeriod.DAILY.key))
        val allowanceMin = store.getInt(KEY_ALLOWANCE_MIN, DEFAULT_ALLOWANCE_MINUTES)
            .coerceIn(MIN_ALLOWANCE_MINUTES, MAX_ALLOWANCE_MINUTES)
        val surfaces = store.getStringSet(KEY_SURFACES, emptySet())
            .mapNotNull { Surface.fromKey(it) }
            .toSet()
        val remainingMs = store.getLong(KEY_REMAINING_MS, allowanceMin * 60_000L)
        val running = store.getBoolean(KEY_RUNNING, false)
        val startedAt = store.getLong(KEY_STARTED_AT_MS, 0L)
        val refillKey = store.getLong(KEY_LAST_REFILL_KEY, 0L)

        val current = TimerState(
            enabled = enabled,
            period = period,
            allowanceMinutes = allowanceMin,
            unlockedSurfaces = surfaces,
            remainingMs = remainingMs,
            sessionRunning = running,
            sessionStartedAtMs = startedAt,
            lastRefillKey = refillKey,
        )

        if (current.sessionRunning && current.effectiveRemainingMs(nowMs) <= 0L) {
            store.putBoolean(KEY_RUNNING, false)
            store.putLong(KEY_REMAINING_MS, 0L)
            store.putLong(KEY_STARTED_AT_MS, 0L)
            return current.copy(remainingMs = 0L, sessionRunning = false, sessionStartedAtMs = 0L)
        }

        return current
    }

    fun setEnabled(enabled: Boolean, permanentLock: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = state(nowMs)
        if (permanentLock && !current.enabled && enabled) {
            return false
        }
        store.putBoolean(KEY_ENABLED, enabled)
        if (!enabled && current.sessionRunning) {
            pauseSession(nowMs)
        }
        if (enabled && store.getLong(KEY_LAST_REFILL_KEY, 0L) == 0L) {
            val refillKey = computeRefillKey(current.period, nowMs)
            store.putLong(KEY_LAST_REFILL_KEY, refillKey)
            store.putLong(KEY_REMAINING_MS, current.allowanceMinutes * 60_000L)
        }
        return true
    }

    fun setPeriod(period: RefillPeriod, permanentLock: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = state(nowMs)
        if (permanentLock && current.period == RefillPeriod.WEEKLY && period == RefillPeriod.DAILY) {
            return false
        }
        store.putString(KEY_PERIOD, period.key)
        store.putLong(KEY_LAST_REFILL_KEY, computeRefillKey(period, nowMs))
        val capped = current.remainingMs.coerceAtMost(current.allowanceMinutes * 60_000L)
        store.putLong(KEY_REMAINING_MS, capped)
        return true
    }

    fun setAllowanceMinutes(
        minutes: Int,
        permanentLock: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val clamped = minutes.coerceIn(MIN_ALLOWANCE_MINUTES, MAX_ALLOWANCE_MINUTES)
        val current = state(nowMs)
        if (permanentLock && clamped > current.allowanceMinutes) {
            return false
        }
        store.putInt(KEY_ALLOWANCE_MIN, clamped)
        val maxMs = clamped * 60_000L
        val effective = current.effectiveRemainingMs(nowMs)
        val newRemaining = if (current.lastRefillKey == 0L) maxMs else effective.coerceAtMost(maxMs)
        store.putLong(KEY_REMAINING_MS, newRemaining)
        if (current.sessionRunning) {
            store.putLong(KEY_STARTED_AT_MS, nowMs)
        }
        return true
    }

    fun toggleSurface(
        surface: Surface,
        include: Boolean,
        permanentLock: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val current = state(nowMs)
        if (permanentLock && include && surface !in current.unlockedSurfaces) {
            return false
        }
        val updated = if (include) {
            current.unlockedSurfaces + surface
        } else {
            current.unlockedSurfaces - surface
        }
        store.putStringSet(KEY_SURFACES, updated.map { it.key }.toSet())
        return true
    }

    fun startOrResumeSession(nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = state(nowMs)
        if (!current.enabled || current.unlockedSurfaces.isEmpty()) return false
        if (current.sessionRunning) return true
        if (current.remainingMs <= 0L) return false
        store.putBoolean(KEY_RUNNING, true)
        store.putLong(KEY_STARTED_AT_MS, nowMs)
        return true
    }

    fun pauseSession(nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = state(nowMs)
        if (!current.sessionRunning) return false
        val remaining = current.effectiveRemainingMs(nowMs)
        store.putLong(KEY_REMAINING_MS, remaining)
        store.putBoolean(KEY_RUNNING, false)
        store.putLong(KEY_STARTED_AT_MS, 0L)
        return true
    }

    fun skipSession(nowMs: Long = System.currentTimeMillis()) {
        syncRefill(nowMs)
        store.putBoolean(KEY_RUNNING, false)
        store.putLong(KEY_REMAINING_MS, 0L)
        store.putLong(KEY_STARTED_AT_MS, 0L)
    }

    fun effectiveBlockedSurfaces(config: ConfigSnapshot, nowMs: Long = System.currentTimeMillis()): Set<Surface> {
        val timer = state(nowMs)
        if (!timer.isActivelyUnlocking(nowMs)) return config.blockedSurfaces
        return config.blockedSurfaces - timer.unlockedSurfaces
    }

    private fun syncRefill(nowMs: Long) {
        val period = RefillPeriod.fromKey(store.getString(KEY_PERIOD, RefillPeriod.DAILY.key))
        val allowanceMin = store.getInt(KEY_ALLOWANCE_MIN, DEFAULT_ALLOWANCE_MINUTES)
            .coerceIn(MIN_ALLOWANCE_MINUTES, MAX_ALLOWANCE_MINUTES)
        val expectedKey = computeRefillKey(period, nowMs)
        val storedKey = store.getLong(KEY_LAST_REFILL_KEY, 0L)

        if (storedKey != expectedKey) {
            store.putLong(KEY_LAST_REFILL_KEY, expectedKey)
            store.putLong(KEY_REMAINING_MS, allowanceMin * 60_000L)
            store.putBoolean(KEY_RUNNING, false)
            store.putLong(KEY_STARTED_AT_MS, 0L)
        }
    }

    internal fun computeRefillKey(period: RefillPeriod, nowMs: Long): Long {
        val date = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return when (period) {
            RefillPeriod.DAILY -> date.year * 10_000L + date.monthValue * 100L + date.dayOfMonth
            RefillPeriod.WEEKLY -> {
                val wf = WeekFields.ISO
                val weekYear = date.get(wf.weekBasedYear())
                val week = date.get(wf.weekOfWeekBasedYear())
                weekYear * 100L + week
            }
        }
    }

    companion object {
        const val DEFAULT_ALLOWANCE_MINUTES = 30
        const val MIN_ALLOWANCE_MINUTES = 5
        const val MAX_ALLOWANCE_MINUTES = 1440
        val PRESET_MINUTES = listOf(15, 30, 60, 120, 300)

        private const val KEY_ENABLED = "timer_enabled"
        private const val KEY_PERIOD = "timer_period"
        private const val KEY_ALLOWANCE_MIN = "timer_allowance_min"
        private const val KEY_SURFACES = "timer_surfaces"
        private const val KEY_REMAINING_MS = "timer_remaining_ms"
        private const val KEY_RUNNING = "timer_running"
        private const val KEY_STARTED_AT_MS = "timer_started_at_ms"
        private const val KEY_LAST_REFILL_KEY = "timer_last_refill_key"

        fun formatDuration(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) + 999L) / 1000L
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
