package com.appextender.app.service

import com.appextender.app.model.SessionStats
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar

/**
 * Tracks foreground app session duration and gesture-debounced scroll/swipe counts,
 * persisting state to disk so app updates, service restarts, and reboots never reset
 * your daily totals or active sessions.
 *
 * - Switching away briefly (< 2 min) preserves the current session.
 * - Staying away >= 2 min resets the session timer while preserving daily totals.
 * - Daily totals reset automatically when the calendar day rolls over.
 */
class AppSessionTracker(
    private val storageFile: File? = null,
    private val sessionResetGapMs: Long = 2 * 60_000L,
    private val swipeDebounceMs: Long = 420L,
    private val persistIntervalMs: Long = 5_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Serializable
    private data class PackageState(
        var sessionStartMs: Long = 0L,
        var lastActiveMs: Long = 0L,
        var accumulatedSessionMs: Long = 0L,
        var sessionSwipes: Int = 0,
        var lastSwipeMs: Long = 0L,
        var todayAccumulatedMs: Long = 0L,
        var todaySwipes: Int = 0
    )

    @Serializable
    private data class PersistedData(
        val dayKey: Int,
        val states: Map<String, PackageState> = emptyMap()
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var currentDayKey: Int = computeDayKey(clockMs())
    private var activePackage: String = ""
    private var activeTickAnchorMs: Long = 0L
    private var lastPersistMs: Long = 0L
    private var dirty: Boolean = false
    private val states = mutableMapOf<String, PackageState>()

    init {
        loadFromDisk()
    }

    @Synchronized
    fun onForegroundApp(packageName: String) {
        val now = clockMs()
        rollDayIfNeeded(now)

        if (activePackage == packageName && activeTickAnchorMs > 0L) {
            flushActiveElapsed(now)
            persistIfDue(now, force = false)
            return
        }

        // Flush previous foreground package before switching
        flushActiveElapsed(now)
        activePackage = packageName
        if (packageName.isBlank()) {
            activeTickAnchorMs = 0L
            persistIfDue(now, force = true)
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
        dirty = true
        persistIfDue(now, force = true)
    }

    @Synchronized
    fun onPauseAll() {
        val now = clockMs()
        flushActiveElapsed(now)
        activePackage = ""
        activeTickAnchorMs = 0L
        persistIfDue(now, force = true)
    }

    @Synchronized
    fun flushAndSave() {
        val now = clockMs()
        flushActiveElapsed(now)
        persistIfDue(now, force = true)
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
            dirty = true
        }
        st.lastActiveMs = now
        persistIfDue(now, force = false)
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
                persistIfDue(now, force = false)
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
        if (delta > 0L) {
            val st = states[activePackage]
            if (st != null) {
                st.accumulatedSessionMs += delta
                st.todayAccumulatedMs += delta
                st.lastActiveMs = now
                dirty = true
            }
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
                it.accumulatedSessionMs = 0L
                it.sessionSwipes = 0
            }
            dirty = true
            persistIfDue(now, force = true)
        }
    }

    private fun loadFromDisk() {
        val file = storageFile ?: return
        if (!file.exists()) return
        val parsed = runCatching {
            json.decodeFromString<PersistedData>(file.readText())
        }.getOrNull() ?: return

        val todayKey = computeDayKey(clockMs())
        if (parsed.dayKey == todayKey) {
            currentDayKey = parsed.dayKey
            states.clear()
            parsed.states.forEach { (pkg, st) ->
                states[pkg] = st.copy()
            }
        }
    }

    private fun persistIfDue(now: Long, force: Boolean) {
        val file = storageFile ?: return
        if (!dirty) return
        if (!force && (now - lastPersistMs) < persistIntervalMs) return

        runCatching {
            file.parentFile?.mkdirs()
            val payload = json.encodeToString(
                PersistedData(
                    dayKey = currentDayKey,
                    states = states.mapValues { it.value.copy() }
                )
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            dirty = false
            lastPersistMs = now
        }
    }

    private fun computeDayKey(timeMs: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }
}
