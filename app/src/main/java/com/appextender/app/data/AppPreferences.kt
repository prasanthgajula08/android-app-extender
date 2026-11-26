package com.appextender.app.data

import android.content.Context
import com.appextender.app.update.GitHubAppUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserSettings(
    val masterEnabled: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val updateRepoSlug: String = GitHubAppUpdater.DEFAULT_REPO_SLUG,
    val catalogUrl: String = GitHubAppUpdater.DEFAULT_CATALOG_URL,
    val captureDebugSnapshots: Boolean = true
)

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_extender_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun load(): UserSettings {
        return UserSettings(
            masterEnabled = prefs.getBoolean(KEY_MASTER_ENABLED, true),
            autoCheckUpdates = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true),
            updateRepoSlug = prefs.getString(KEY_UPDATE_REPO_SLUG, GitHubAppUpdater.DEFAULT_REPO_SLUG)
                ?: GitHubAppUpdater.DEFAULT_REPO_SLUG,
            catalogUrl = prefs.getString(KEY_CATALOG_URL, GitHubAppUpdater.DEFAULT_CATALOG_URL)
                ?: GitHubAppUpdater.DEFAULT_CATALOG_URL,
            captureDebugSnapshots = prefs.getBoolean(KEY_CAPTURE_DEBUG_SNAPSHOTS, true)
        )
    }

    fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putBoolean(KEY_MASTER_ENABLED, next.masterEnabled)
            .putBoolean(KEY_AUTO_CHECK_UPDATES, next.autoCheckUpdates)
            .putString(KEY_UPDATE_REPO_SLUG, next.updateRepoSlug)
            .putString(KEY_CATALOG_URL, next.catalogUrl)
            .putBoolean(KEY_CAPTURE_DEBUG_SNAPSHOTS, next.captureDebugSnapshots)
            .apply()
    }

    companion object {
        private const val KEY_MASTER_ENABLED = "master_enabled"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_UPDATE_REPO_SLUG = "update_repo_slug"
        private const val KEY_CATALOG_URL = "catalog_url"
        private const val KEY_CAPTURE_DEBUG_SNAPSHOTS = "capture_debug_snapshots"
    }
}
