package com.appextender.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class SettingType {
    SLIDER,
    TOGGLE,
    TEXT,
    SELECT
}

@Serializable
data class SettingOption(
    val value: String,
    val label: String
)

@Serializable
data class SettingDefinition(
    val key: String,
    val title: String,
    val description: String = "",
    val type: SettingType,
    val defaultValue: String,
    val min: Float = 0f,
    val max: Float = 100f,
    val step: Float = 1f,
    val options: List<SettingOption> = emptyList()
)

@Serializable
data class ExtensionManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "AppExtender",
    val description: String,
    val category: String = "Social",
    val accentColorHex: String = "#38BDF8",
    val targetPackages: List<String>,
    val permissions: List<String> = listOf("ui.read", "overlay.draw", "storage"),
    val settingsSchema: List<SettingDefinition> = emptyList(),
    val script: String
) {
    fun matchesPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return targetPackages.any { target ->
            target == "*" || target.equals(packageName, ignoreCase = true)
        }
    }

    fun hasPermission(permission: String): Boolean {
        return permissions.any { it.equals(permission, ignoreCase = true) }
    }
}

@Serializable
data class ExtensionCatalogFile(
    val catalogVersion: Int = 1,
    val extensions: List<ExtensionManifest> = emptyList()
)

@Serializable
data class InstalledExtension(
    val manifest: ExtensionManifest,
    val enabled: Boolean = true,
    val settings: Map<String, String> = emptyMap(),
    val installedAtMs: Long = 0L,
    val isCustom: Boolean = false
) {
    fun resolvedSetting(key: String, fallback: String = ""): String {
        settings[key]?.let { return it }
        manifest.settingsSchema.firstOrNull { it.key == key }?.let { return it.defaultValue }
        return fallback
    }
}

@Serializable
data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

@Serializable
data class UiNodeSnapshot(
    val id: Int,
    val parentId: Int = -1,
    val text: String = "",
    val contentDescription: String = "",
    val className: String = "",
    val viewId: String = "",
    val bounds: ScreenBounds,
    val depth: Int = 0,
    val isClickable: Boolean = false,
    val isScrollable: Boolean = false,
    val childCount: Int = 0
)

@Serializable
data class SessionStats(
    val packageName: String,
    val elapsedSeconds: Long = 0L,
    val todaySeconds: Long = 0L,
    val swipeCount: Int = 0,
    val todaySwipes: Int = 0,
    val eventType: String = "content"
)

@Serializable
data class ScreenSnapshot(
    val packageName: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val timestampMs: Long = System.currentTimeMillis(),
    val nodes: List<UiNodeSnapshot> = emptyList(),
    val session: SessionStats? = null
)

@Serializable
data class OverlayTag(
    val extensionId: String,
    val bounds: ScreenBounds,
    val label: String,
    val sublabel: String = "",
    val badgeColorHex: String = "#DC2626",
    val textColorHex: String = "#FFFFFF",
    val borderColorHex: String = "#EF4444",
    val dimOpacity: Float = 0.25f,
    val badgePosition: String = "top_right",
    val style: String = "tag" // "tag" or "mask" (clean opaque cover with no border/label)
)

@Serializable
data class HudPill(
    val extensionId: String,
    val label: String = "",
    val sublabel: String = "",
    val leftText: String = "",
    val rightText: String = "",
    val badgeColorHex: String = "#000000",
    val textColorHex: String = "#F8FAFC",
    val accentColorHex: String = "#10B981",
    val position: String = "island",
    val progress: Float = -1f,
    val progressStyle: String = "bar",
    val verticalOffsetDp: Float = 0f
)

@Serializable
data class UiAction(
    val extensionId: String,
    val type: String, // "click_bounds", "tap", "double_tap"
    val x: Int,
    val y: Int,
    val targetText: String = "",
    val targetViewId: String = ""
)

data class ExtensionLogEntry(
    val timestampMs: Long,
    val extensionId: String,
    val level: String,
    val message: String
)

data class ExtensionRunResult(
    val extensionId: String,
    val tags: List<OverlayTag>,
    val hudPills: List<HudPill> = emptyList(),
    val actions: List<UiAction> = emptyList(),
    val logs: List<ExtensionLogEntry>,
    val durationMs: Long,
    val error: String? = null
)
