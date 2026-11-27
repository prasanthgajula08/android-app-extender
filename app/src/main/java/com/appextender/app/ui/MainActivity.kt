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

        // Silently sync remote Store catalog on launch so remote extensions appear automatically
        lifecycleScope.launch {
            app.repository.refreshRemoteCatalog(app.preferences.settings.value.catalogUrl)
        }

        setContent {
            AppExtenderTheme {
                val installed by app.repository.installed.collectAsState()
                val catalog by app.repository.catalog.collectAsState()
                val settings by app.preferences.settings.collectAsState()
                val isServiceRunning by ExtenderAccessibilityService.isRunning.collectAsState()

                MainScreen(
                    installed = installed,
                    catalog = catalog,
                    settings = settings,
                    isServiceRunning = isServiceRunning,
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
                        ExtenderAccessibilityService.instance?.requestImmediateRefresh()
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
