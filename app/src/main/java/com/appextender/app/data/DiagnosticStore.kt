package com.appextender.app.data

import com.appextender.app.model.ExtensionLogEntry
import com.appextender.app.model.HudPill
import com.appextender.app.model.OverlayTag
import com.appextender.app.model.ScreenSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RuntimeTelemetry(
    val activePackage: String = "",
    val activeExtensionIds: List<String> = emptyList(),
    val activeTags: List<OverlayTag> = emptyList(),
    val activeHudPills: List<HudPill> = emptyList(),
    val lastEvalMs: Long = 0L,
    val lastUpdatedMs: Long = 0L
)

class DiagnosticStore {
    private val _telemetry = MutableStateFlow(RuntimeTelemetry())
    val telemetry: StateFlow<RuntimeTelemetry> = _telemetry.asStateFlow()

    private val _logs = MutableStateFlow<List<ExtensionLogEntry>>(emptyList())
    val logs: StateFlow<List<ExtensionLogEntry>> = _logs.asStateFlow()

    private val _lastCapturedSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
    val lastCapturedSnapshot: StateFlow<ScreenSnapshot?> = _lastCapturedSnapshot.asStateFlow()

    fun updateTelemetry(
        activePackage: String,
        activeExtensionIds: List<String>,
        activeTags: List<OverlayTag>,
        activeHudPills: List<HudPill> = emptyList(),
        lastEvalMs: Long
    ) {
        _telemetry.value = RuntimeTelemetry(
            activePackage = activePackage,
            activeExtensionIds = activeExtensionIds,
            activeTags = activeTags,
            activeHudPills = activeHudPills,
            lastEvalMs = lastEvalMs,
            lastUpdatedMs = System.currentTimeMillis()
        )
    }

    fun recordSnapshot(snapshot: ScreenSnapshot) {
        _lastCapturedSnapshot.value = snapshot
    }

    fun appendLogs(newEntries: List<ExtensionLogEntry>) {
        if (newEntries.isEmpty()) return
        val combined = (_logs.value + newEntries).takeLast(MAX_LOG_ENTRIES)
        _logs.value = combined
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 120
    }
}
