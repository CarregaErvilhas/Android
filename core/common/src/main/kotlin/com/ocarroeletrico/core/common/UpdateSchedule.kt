package com.ocarroeletrico.core.common

/**
 * When the app checks `versions.json` for a newer version. The app checks only when it is
 * opened (zero background timers); this decides whether that open is due.
 *
 * Window after installing a version:
 *  - first 48 h: every 8 h, to catch a quick hotfix the same day;
 *  - then every 24 h until day 5;
 *  - from day 5 on: at most every 7 days, never 30, so an important fix reaches everyone
 *    within a week even after months of stability.
 */
class UpdateSchedule(
    private val installedAtMs: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The current interval, measured from [installedAtMs]. */
    fun intervalMs(nowMs: Long = clock()): Long {
        val sinceInstall = (nowMs - installedAtMs).coerceAtLeast(0)
        return when {
            sinceInstall < HOTFIX_WINDOW_MS -> HOTFIX_INTERVAL_MS
            sinceInstall < DAILY_UNTIL_MS -> DAILY_INTERVAL_MS
            else -> MAX_INTERVAL_MS
        }
    }

    /** Whether a check is due on this open. A missing or future last check counts as due. */
    fun isDue(lastCheckedAtMs: Long?, nowMs: Long = clock()): Boolean {
        if (lastCheckedAtMs == null || lastCheckedAtMs <= 0L) return true
        if (nowMs < lastCheckedAtMs) return true
        return nowMs - lastCheckedAtMs >= intervalMs(nowMs)
    }

    /**
     * When the next check becomes due, given the last one: the earliest future timestamp at which
     * [isDue] is true. The interval can grow while we wait (at 48 h and at day 5 after install),
     * so a timestamp that was due under the shorter interval may not be due any more.
     */
    fun nextCheckAt(lastCheckedAtMs: Long?, nowMs: Long = clock()): Long {
        if (isDue(lastCheckedAtMs, nowMs)) return nowMs
        val last = lastCheckedAtMs!!
        var candidate = last + intervalMs(nowMs)
        repeat(4) {
            if (isDue(last, candidate)) return candidate
            val next = last + intervalMs(candidate)
            if (next <= candidate) return candidate
            candidate = next
        }
        return candidate
    }

    companion object {
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 24 * HOUR_MS
        const val HOTFIX_WINDOW_MS = 48 * HOUR_MS
        const val DAILY_UNTIL_MS = 5 * DAY_MS
        const val HOTFIX_INTERVAL_MS = 8 * HOUR_MS
        const val DAILY_INTERVAL_MS = DAY_MS
        const val MAX_INTERVAL_MS = 7 * DAY_MS
    }
}
