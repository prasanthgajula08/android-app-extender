package com.appextender.app.data

import android.content.Context
import com.appextender.app.model.ExtensionCatalogFile
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class ExtensionRepository(
    context: Context,
    private val onScriptChanged: (String) -> Unit = {}
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val storageFile = File(context.filesDir, "installed_extensions.json")
    private val prefs = context.getSharedPreferences("app_extender_repo_meta", Context.MODE_PRIVATE)

    private val _catalog = MutableStateFlow<List<ExtensionManifest>>(BuiltInExtensions.catalog)
    val catalog: StateFlow<List<ExtensionManifest>> = _catalog.asStateFlow()

    private val _installed = MutableStateFlow<List<InstalledExtension>>(loadOrSeedInstalled())
    val installed: StateFlow<List<InstalledExtension>> = _installed.asStateFlow()

    private fun loadOrSeedInstalled(): List<InstalledExtension> {
        if (storageFile.exists()) {
            val loaded = runCatching {
                json.decodeFromString<List<InstalledExtension>>(storageFile.readText())
            }.getOrNull()
            if (loaded != null) {
                var changed = false
                val migrated = loaded.map { ext ->
                    if (!ext.isCustom) {
                        val bundled = BuiltInExtensions.catalog.firstOrNull { it.id == ext.manifest.id }
                        if (bundled != null && bundled.version != ext.manifest.version) {
                            changed = true
                            ext.copy(manifest = bundled)
                        } else {
                            ext
                        }
                    } else {
                        ext
                    }
                }.toMutableList()

                // Auto-install Doomscroll Speedometer once for existing users upgrading to v1.1.0
                val seededDoomscroll = prefs.getBoolean("seeded_doomscroll_v1", false)
                if (!seededDoomscroll && migrated.none { it.manifest.id == BuiltInExtensions.DOOMSCROLL_ID }) {
                    migrated.add(
                        0,
                        InstalledExtension(
                            manifest = BuiltInExtensions.doomscrollSpeedometer(),
                            enabled = true,
                            settings = emptyMap(),
                            installedAtMs = System.currentTimeMillis(),
                            isCustom = false
                        )
                    )
                    prefs.edit().putBoolean("seeded_doomscroll_v1", true).apply()
                    changed = true
                }

                if (changed) {
                    persist(migrated)
                }
                return migrated
            }
        }
        // First launch: pre-install Doomscroll Speedometer + X AI Slop Tagger
        prefs.edit().putBoolean("seeded_doomscroll_v1", true).apply()
        val initial = listOf(
            InstalledExtension(
                manifest = BuiltInExtensions.doomscrollSpeedometer(),
                enabled = true,
                settings = emptyMap(),
                installedAtMs = System.currentTimeMillis(),
                isCustom = false
            ),
            InstalledExtension(
                manifest = BuiltInExtensions.xAiSlopTagger(),
                enabled = true,
                settings = emptyMap(),
                installedAtMs = System.currentTimeMillis(),
                isCustom = false
            )
        )
        persist(initial)
        return initial
    }

    fun getEnabledExtensionsForPackage(packageName: String): List<InstalledExtension> {
        return _installed.value.filter { it.enabled && it.manifest.matchesPackage(packageName) }
    }

    fun isInstalled(extensionId: String): Boolean {
        return _installed.value.any { it.manifest.id == extensionId }
    }

    fun installOrUpdateFromCatalog(manifest: ExtensionManifest) {
        val current = _installed.value.toMutableList()
        val idx = current.indexOfFirst { it.manifest.id == manifest.id }
        if (idx >= 0) {
            val existing = current[idx]
            current[idx] = existing.copy(manifest = manifest)
        } else {
            current.add(
                InstalledExtension(
                    manifest = manifest,
                    enabled = true,
                    settings = emptyMap(),
                    installedAtMs = System.currentTimeMillis(),
                    isCustom = false
                )
            )
        }
        updateInstalled(current)
        onScriptChanged(manifest.id)
    }

    fun installCustomExtension(manifest: ExtensionManifest) {
        val current = _installed.value.toMutableList()
        val idx = current.indexOfFirst { it.manifest.id == manifest.id }
        val entry = InstalledExtension(
            manifest = manifest,
            enabled = true,
            settings = if (idx >= 0) current[idx].settings else emptyMap(),
            installedAtMs = System.currentTimeMillis(),
            isCustom = true
        )
        if (idx >= 0) {
            current[idx] = entry
        } else {
            current.add(entry)
        }
        updateInstalled(current)
        onScriptChanged(manifest.id)
    }

    fun uninstall(extensionId: String) {
        val next = _installed.value.filterNot { it.manifest.id == extensionId }
        updateInstalled(next)
        onScriptChanged(extensionId)
    }

    fun setEnabled(extensionId: String, enabled: Boolean) {
        val next = _installed.value.map {
            if (it.manifest.id == extensionId) it.copy(enabled = enabled) else it
        }
        updateInstalled(next)
    }

    fun updateSetting(extensionId: String, key: String, value: String) {
        val next = _installed.value.map { ext ->
            if (ext.manifest.id == extensionId) {
                ext.copy(settings = ext.settings + (key to value))
            } else {
                ext
            }
        }
        updateInstalled(next)
    }

    fun updateScript(extensionId: String, newScript: String) {
        val next = _installed.value.map { ext ->
            if (ext.manifest.id == extensionId) {
                ext.copy(manifest = ext.manifest.copy(script = newScript))
            } else {
                ext
            }
        }
        updateInstalled(next)
        onScriptChanged(extensionId)
    }

    fun resetBuiltInScript(extensionId: String) {
        val stock = BuiltInExtensions.catalog.firstOrNull { it.id == extensionId } ?: return
        updateScript(extensionId, stock.script)
    }

    suspend fun refreshRemoteCatalog(catalogUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = catalogUrl.trim()
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "Catalog URL must start with http:// or https://"
            }
            val request = Request.Builder()
                .url(cleanUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "AppExtenderAndroid")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Catalog HTTP ${response.code}")
                }
                val raw = response.body?.string().orEmpty()
                val parsed = json.decodeFromString<ExtensionCatalogFile>(raw)
                // Merge remote extensions with built-ins (remote overrides same ID)
                val merged = LinkedHashMap<String, ExtensionManifest>()
                BuiltInExtensions.catalog.forEach { merged[it.id] = it }
                parsed.extensions.forEach { merged[it.id] = it }
                _catalog.value = merged.values.toList()
                parsed.extensions.size
            }
        }
    }

    private fun updateInstalled(next: List<InstalledExtension>) {
        _installed.value = next
        persist(next)
    }

    private fun persist(list: List<InstalledExtension>) {
        runCatching {
            storageFile.writeText(json.encodeToString(list))
        }
    }
}
