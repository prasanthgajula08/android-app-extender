package com.appextender.app.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.appextender.app.AppExtenderApplication
import com.appextender.app.BuildConfig
import com.appextender.app.model.ExtensionRunResult
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.SessionStats
import com.appextender.app.model.UiNodeSnapshot
import com.appextender.app.service.ExtenderAccessibilityService
import com.appextender.app.ui.theme.AppExtenderTheme
import com.appextender.app.update.InstallLaunchResult
import com.appextender.app.update.ReleaseUpdateInfo
import com.appextender.app.update.UpdateStatus
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
    private var catalogRefreshing by mutableStateOf(false)
    private var pendingDownloadedApk: File? = null
    private var awaitingInstallPermission: Boolean = false
    private var lastAutoUpdateCheckMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as AppExtenderApplication

        setContent {
            AppExtenderTheme {
                val installed by app.repository.installed.collectAsState()
                val catalog by app.repository.catalog.collectAsState()
                val settings by app.preferences.settings.collectAsState()
                val isServiceRunning by ExtenderAccessibilityService.isRunning.collectAsState()
                val telemetry by app.diagnostics.telemetry.collectAsState()
                val logs by app.diagnostics.logs.collectAsState()
                val lastSnapshot by app.diagnostics.lastCapturedSnapshot.collectAsState()

                MainScreen(
                    installed = installed,
                    catalog = catalog,
                    settings = settings,
                    isServiceRunning = isServiceRunning,
                    telemetry = telemetry,
                    logs = logs,
                    lastSnapshot = lastSnapshot,
                    updateStatus = updateStatus,
                    catalogRefreshing = catalogRefreshing,
                    onToggleExtension = { id, enabled ->
                        app.repository.setEnabled(id, enabled)
                        ExtenderAccessibilityService.instance?.requestImmediateRefresh()
                    },
                    onInstallCatalogExtension = { manifest ->
                        app.repository.installOrUpdateFromCatalog(manifest)
                        Toast.makeText(this, "Installed ${manifest.name}", Toast.LENGTH_SHORT).show()
                    },
                    onInstallCustomExtension = { manifest ->
                        app.repository.installCustomExtension(manifest)
                        Toast.makeText(this, "Installed ${manifest.name}", Toast.LENGTH_SHORT).show()
                    },
                    onUninstallExtension = { id ->
                        app.repository.uninstall(id)
                        Toast.makeText(this, "Extension uninstalled", Toast.LENGTH_SHORT).show()
                    },
                    onUpdateExtensionSetting = { id, key, value ->
                        app.repository.updateSetting(id, key, value)
                    },
                    onSaveExtensionScript = { id, script ->
                        app.repository.updateScript(id, script)
                        Toast.makeText(this, "Extension script saved", Toast.LENGTH_SHORT).show()
                    },
                    onResetExtensionScript = { id ->
                        app.repository.resetBuiltInScript(id)
                        Toast.makeText(this, "Reset script to default", Toast.LENGTH_SHORT).show()
                    },
                    onRefreshCatalog = { refreshCatalog() },
                    onRunSandboxTest = { extId, postText -> runSandboxTest(extId, postText) },
                    onClearLogs = { app.diagnostics.clearLogs() },
                    onOpenAccessibilitySettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    },
                    onUpdateSettings = { transform ->
                        app.preferences.update(transform)
                        ExtenderAccessibilityService.instance?.requestImmediateRefresh()
                    },
                    onCheckForUpdates = { checkForUpdates(manual = true) },
                    onInstallUpdate = { downloadAndInstallUpdate() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumePendingInstallIfPermitted()
        val app = application as AppExtenderApplication
        if (app.preferences.settings.value.autoCheckUpdates) {
            checkForUpdates(manual = false)
        }
    }

    private fun runSandboxTest(extensionId: String, postText: String): ExtensionRunResult? {
        val app = application as AppExtenderApplication
        val ext = app.repository.installed.value.firstOrNull { it.manifest.id == extensionId } ?: return null
        val targetPkg = ext.manifest.targetPackages.firstOrNull { it != "*" } ?: "com.twitter.android"
        val syntheticSnapshot = ScreenSnapshot(
            packageName = targetPkg,
            screenWidth = 1080,
            screenHeight = 2400,
            session = SessionStats(
                packageName = targetPkg,
                elapsedSeconds = 495L,
                todaySeconds = 1320L,
                swipeCount = 34,
                todaySwipes = 96,
                eventType = "tick"
            ),
            nodes = listOf(
                UiNodeSnapshot(
                    id = 0,
                    parentId = -1,
                    className = "android.widget.FrameLayout",
                    bounds = ScreenBounds(0, 0, 1080, 2400),
                    depth = 0,
                    childCount = 1
                ),
                UiNodeSnapshot(
                    id = 1,
                    parentId = 0,
                    className = "android.view.ViewGroup",
                    viewId = "com.twitter.android:id/row",
                    bounds = ScreenBounds(0, 320, 1080, 920),
                    depth = 1,
                    isClickable = true,
                    childCount = 1
                ),
                UiNodeSnapshot(
                    id = 2,
                    parentId = 1,
                    text = postText,
                    className = "android.widget.TextView",
                    viewId = "com.twitter.android:id/tweet_content_text",
                    bounds = ScreenBounds(120, 380, 1040, 860),
                    depth = 2,
                    childCount = 0
                )
            )
        )
        // Clear cached scores for fresh sandbox tuning runs
        app.jsRuntime.clearStorage(ext.manifest.id)
        return app.jsRuntime.runExtension(ext, syntheticSnapshot)
    }

    private fun refreshCatalog() {
        val app = application as AppExtenderApplication
        val url = app.preferences.settings.value.catalogUrl
        catalogRefreshing = true
        lifecycleScope.launch {
            val res = app.repository.refreshRemoteCatalog(url)
            catalogRefreshing = false
            res.onSuccess { count ->
                Toast.makeText(
                    this@MainActivity,
                    "Store synced ($count remote extension(s))",
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    "Using built-in catalog (${err.message})",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        val app = application as AppExtenderApplication
        val repo = app.preferences.settings.value.updateRepoSlug.trim()
        if (repo.isBlank()) {
            if (manual) updateStatus = UpdateStatus.Error("Set a GitHub repo (owner/repo) first")
            return
        }

        val now = System.currentTimeMillis()
        if (!manual && (now - lastAutoUpdateCheckMs) < 2 * 60_000L) {
            return
        }
        lastAutoUpdateCheckMs = now

        if (manual) {
            updateStatus = UpdateStatus.Checking
        }

        lifecycleScope.launch {
            val result = app.appUpdater.checkForUpdate(repo, BuildConfig.VERSION_NAME)
            result.onSuccess { info ->
                if (info != null) {
                    updateStatus = UpdateStatus.Available(info)
                } else if (manual) {
                    updateStatus = UpdateStatus.UpToDate
                    Toast.makeText(
                        this@MainActivity,
                        "AppExtender v${BuildConfig.VERSION_NAME} is up to date",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                if (manual) {
                    updateStatus = UpdateStatus.Error(err.message ?: "Could not check GitHub Releases")
                }
            }
        }
    }

    private fun downloadAndInstallUpdate(info: ReleaseUpdateInfo? = null) {
        val targetInfo = info ?: when (val s = updateStatus) {
            is UpdateStatus.Available -> s.info
            else -> return
        }

        val existingApk = pendingDownloadedApk
        if (existingApk != null && existingApk.exists()) {
            launchDownloadedApk(existingApk, targetInfo)
            return
        }

        val app = application as AppExtenderApplication
        lifecycleScope.launch {
            updateStatus = UpdateStatus.Downloading(targetInfo, 0)
            val result = app.appUpdater.downloadApk(app, targetInfo) { pct ->
                updateStatus = UpdateStatus.Downloading(targetInfo, pct)
            }
            result.onSuccess { apkFile ->
                pendingDownloadedApk = apkFile
                launchDownloadedApk(apkFile, targetInfo)
            }.onFailure { err ->
                updateStatus = UpdateStatus.Error(err.message ?: "Download failed")
                Toast.makeText(
                    this@MainActivity,
                    "Update download failed: ${err.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun resumePendingInstallIfPermitted() {
        if (!awaitingInstallPermission) return
        val apk = pendingDownloadedApk ?: return
        val info = (updateStatus as? UpdateStatus.Available)?.info ?: return
        if (apk.exists() && packageManager.canRequestPackageInstalls()) {
            awaitingInstallPermission = false
            launchDownloadedApk(apk, info)
        }
    }

    private fun launchDownloadedApk(apkFile: File, info: ReleaseUpdateInfo) {
        val app = application as AppExtenderApplication
        when (app.appUpdater.launchInstaller(this, apkFile)) {
            InstallLaunchResult.LAUNCHED_INSTALLER -> {
                awaitingInstallPermission = false
                updateStatus = UpdateStatus.Available(info)
            }
            InstallLaunchResult.NEEDS_INSTALL_PERMISSION -> {
                awaitingInstallPermission = true
                updateStatus = UpdateStatus.Available(info)
                Toast.makeText(
                    this,
                    "Enable \"Allow from this source\" for AppExtender, then return to install",
                    Toast.LENGTH_LONG
                ).show()
            }
            InstallLaunchResult.FAILED -> {
                awaitingInstallPermission = false
                updateStatus = UpdateStatus.Error("Could not launch Android installer")
            }
        }
    }
}
