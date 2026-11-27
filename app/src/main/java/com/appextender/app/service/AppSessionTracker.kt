package com.appextender.app.service

import com.appextender.app.model.SessionStats
import java.util.Calendar

/**
 * Tracks foreground app session duration and gesture-debounced scroll/swipe counts.
 * - Switching away briefly (< 2 min) preserves the current session.
 * - Staying away >= 2 min (or screen turning off) resets the session timer while preserving daily totals.
 * - Daily totals reset automatically when the calendar day rolls over.
 */
class AppSessionTracker(
    private val sessionResetGapMs: Long = 2 * 60_000L,
    private val swipeDebounceMs: Long = 420L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class PackageState(
        var sessionStartMs: Long = 0L,
        var lastActiveMs: Long = 0L,
        var accumulatedSessionMs: Long = 0L,
        var sessionSwipes: Int = 0,
        var lastSwipeMs: Long = 0L,
        var todayAccumulatedMs: Long = 0L,
        var todaySwipes: Int = 0
    )

    private var currentDayKey: Int = computeDayKey(clockMs())
    private var activePackage: String = ""
    private var activeTickAnchorMs: Long = 0L
    private val states = mutableMapOf<String, PackageState>()

    @Synchronized
    fun onForegroundApp(packageName: String) {
        val now = clockMs()
        rollDayIfNeeded(now)

        if (activePackage == packageName && activeTickAnchorMs > 0L) {
            flushActiveElapsed(now)
            return
        }

        // Flush previous foreground package before switching
        flushActiveElapsed(now)
        activePackage = packageName
        if (packageName.isBlank()) {
            activeTickAnchorMs = 0L
            return
        }

        val st = states.getOrPut(packageName) { PackageState() }
        if (st.lastActiveMs == 0L || (now - st.lastActiveMs) >= sessionResetGapMs) {
            st.sessionStartMs = now
            st.accumulatedSessionMs = 0L
            st.sessionSwipes = 0
            st.lastSwipeMs = 0L
        }
        st.lastActiveMs = now
        activeTickAnchorMs = now
    }

    @Synchronized
    fun onPauseAll() {
        val now = clockMs()
        flushActiveElapsed(now)
        activePackage = ""
        activeTickAnchorMs = 0L
    }

    @Synchronized
    fun onScrollEvent(packageName: String) {
        if (packageName.isBlank()) return
        val now = clockMs()
        rollDayIfNeeded(now)
        if (activePackage != packageName) {
            onForegroundApp(packageName)
        } else {
            flushActiveElapsed(now)
        }
        val st = states.getOrPut(packageName) { PackageState(sessionStartMs = now, lastActiveMs = now) }
        if ((now - st.lastSwipeMs) >= swipeDebounceMs) {
            st.sessionSwipes += 1
            st.todaySwipes += 1
            st.lastSwipeMs = now
        }
        st.lastActiveMs = now
    }

    @Synchronized
    fun snapshot(packageName: String, eventType: String): SessionStats {
        val now = clockMs()
        rollDayIfNeeded(now)
        if (packageName.isNotBlank()) {
            if (activePackage != packageName) {
                onForegroundApp(packageName)
            } else {
                flushActiveElapsed(now)
            }
        }
        val st = states[packageName] ?: return SessionStats(packageName = packageName, eventType = eventType)
        return SessionStats(
            packageName = packageName,
            elapsedSeconds = (st.accumulatedSessionMs / 1000L).coerceAtLeast(0L),
            todaySeconds = (st.todayAccumulatedMs / 1000L).coerceAtLeast(0L),
            swipeCount = st.sessionSwipes,
            todaySwipes = st.todaySwipes,
            eventType = eventType
        )
    }

    private fun flushActiveElapsed(now: Long) {
        if (activePackage.isBlank() || activeTickAnchorMs <= 0L) return
        val delta = (now - activeTickAnchorMs).coerceIn(0L, 15_000L)
        val st = states[activePackage]
        if (st != null) {
            st.accumulatedSessionMs += delta
            st.todayAccumulatedMs += delta
            st.lastActiveMs = now
        }
        activeTickAnchorMs = now
    }

    private fun rollDayIfNeeded(now: Long) {
        val dayKey = computeDayKey(now)
        if (dayKey != currentDayKey) {
            currentDayKey = dayKey
            states.values.forEach {
                it.todayAccumulatedMs = 0L
                it.todaySwipes = 0
            }
        }
    }

    private fun computeDayKey(timeMs: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }
}
