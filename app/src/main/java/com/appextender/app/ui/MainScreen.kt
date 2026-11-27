package com.appextender.app.ui

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appextender.app.BuildConfig
import com.appextender.app.data.BuiltInExtensions
import com.appextender.app.data.UserSettings
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import com.appextender.app.ui.theme.ExtenderEmerald
import com.appextender.app.update.UpdateStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    installed: List<InstalledExtension>,
    catalog: List<ExtensionManifest>,
    settings: UserSettings,
    isServiceRunning: Boolean,
    updateStatus: UpdateStatus,
    catalogRefreshing: Boolean,
    onToggleExtension: (id: String, enabled: Boolean) -> Unit,
    onInstallCatalogExtension: (ExtensionManifest) -> Unit,
    onInstallCustomExtension: (ExtensionManifest) -> Unit,
    onUninstallExtension: (id: String) -> Unit,
    onUpdateExtensionSetting: (id: String, key: String, value: String) -> Unit,
    onSaveExtensionScript: (id: String, script: String) -> Unit,
    onResetExtensionScript: (id: String) -> Unit,
    onRefreshCatalog: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var editingExtensionId by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val editingExtension = installed.firstOrNull { it.manifest.id == editingExtensionId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "AppExtender",
                            fontWeight = FontWeight.Bold
                        )
                        val subtitle = when {
                            !isServiceRunning -> "Accessibility engine off • Open Setup"
                            !settings.masterEnabled -> "Engine paused"
                            else -> "${installed.count { it.enabled }} active extension(s)"
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = if (isServiceRunning && settings.masterEnabled) {
                                ExtenderEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                actions = {
                    if (isServiceRunning) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text(
                                text = if (settings.masterEnabled) "ON" else "OFF",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (settings.masterEnabled) ExtenderEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(6.dp))
                            Switch(
                                checked = settings.masterEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(masterEnabled = enabled) }
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateDialog = true },
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("New Extension") }
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    label = { Text("Installed") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Storefront, contentDescription = null) },
                    label = { Text("Store") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Setup") }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> InstalledTab(
                modifier = Modifier.padding(innerPadding),
                installed = installed,
                isServiceRunning = isServiceRunning,
                updateStatus = updateStatus,
                onToggleExtension = onToggleExtension,
                onOpenSettings = { editingExtensionId = it },
                onUninstall = onUninstallExtension,
                onGoToSetup = { selectedTab = 2 },
                onGoToStore = { selectedTab = 1 },
                onInstallUpdate = onInstallUpdate
            )

            1 -> StoreTab(
                modifier = Modifier.padding(innerPadding),
                catalog = catalog,
                installedIds = installed.map { it.manifest.id }.toSet(),
                refreshing = catalogRefreshing,
                onInstall = onInstallCatalogExtension,
                onRefresh = onRefreshCatalog
            )

            else -> SetupTab(
                modifier = Modifier.padding(innerPadding),
                settings = settings,
                isServiceRunning = isServiceRunning,
                updateStatus = updateStatus,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onUpdateSettings = onUpdateSettings,
                onCheckForUpdates = onCheckForUpdates,
                onInstallUpdate = onInstallUpdate
            )
        }
    }

    if (editingExtension != null) {
        val isBuiltIn = BuiltInExtensions.catalog.any { it.id == editingExtension.manifest.id }
        ExtensionDetailDialog(
            extension = editingExtension,
            canResetScript = isBuiltIn,
            onDismiss = { editingExtensionId = null },
            onUpdateSetting = { key, value ->
                onUpdateExtensionSetting(editingExtension.manifest.id, key, value)
            },
            onSaveScript = { script ->
                onSaveExtensionScript(editingExtension.manifest.id, script)
            },
            onResetScript = {
                onResetExtensionScript(editingExtension.manifest.id)
            }
        )
    }

    if (showCreateDialog) {
        CreateExtensionDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { manifest ->
                onInstallCustomExtension(manifest)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun InstalledTab(
    modifier: Modifier,
    installed: List<InstalledExtension>,
    isServiceRunning: Boolean,
    updateStatus: UpdateStatus,
    onToggleExtension: (id: String, enabled: Boolean) -> Unit,
    onOpenSettings: (id: String) -> Unit,
    onUninstall: (id: String) -> Unit,
    onGoToSetup: () -> Unit,
    onGoToStore: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (updateStatus is UpdateStatus.Available || updateStatus is UpdateStatus.Downloading) {
            item(key = "update_banner") {
                UpdateAvailableBanner(
                    updateStatus = updateStatus,
                    onInstallUpdate = onInstallUpdate
                )
            }
        }

        if (!isServiceRunning) {
            item(key = "setup_banner") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Enable the Extension Engine",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Turn on AppExtender in Android Accessibility Settings so your installed extensions can render the Dynamic Island HUD and live tags.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onGoToSetup) {
                            Text("Open Setup")
                        }
                    }
                }
            }
        }

        if (installed.isEmpty()) {
            item(key = "empty") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("No extensions installed", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Browse the Store to install extensions or tap + New Extension to write your own.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onGoToStore) {
                            Text("Browse Store")
                        }
                    }
                }
            }
        } else {
            items(installed, key = { it.manifest.id }) { ext ->
                InstalledExtensionCard(
                    extension = ext,
                    onToggle = { onToggleExtension(ext.manifest.id, it) },
                    onConfigure = { onOpenSettings(ext.manifest.id) },
                    onUninstall = { onUninstall(ext.manifest.id) }
                )
            }
        }
    }
}

@Composable
private fun InstalledExtensionCard(
    extension: InstalledExtension,
    onToggle: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onUninstall: () -> Unit
) {
    val accent = parseComposeColor(extension.manifest.accentColorHex, MaterialTheme.colorScheme.primary)
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = extension.manifest.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${extension.manifest.version} • ${formatTargets(extension.manifest.targetPackages)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = extension.enabled,
                    onCheckedChange = onToggle
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = extension.manifest.description,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onConfigure,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Settings & Code")
                }
                IconButton(onClick = onUninstall) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Uninstall extension",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreTab(
    modifier: Modifier,
    catalog: List<ExtensionManifest>,
    installedIds: Set<String>,
    refreshing: Boolean,
    onInstall: (ExtensionManifest) -> Unit,
    onRefresh: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(catalog, query) {
        val q = query.trim().lowercase()
        if (q.isBlank()) catalog
        else catalog.filter {
            it.name.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.targetPackages.any { p -> p.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "store_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search extensions or apps…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !refreshing,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync store")
                    }
                }
            }
        }

        items(filtered, key = { it.id }) { manifest ->
            val isInstalled = installedIds.contains(manifest.id)
            val accent = parseComposeColor(manifest.accentColorHex, MaterialTheme.colorScheme.primary)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(manifest.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "${manifest.category} • Targets ${formatTargets(manifest.targetPackages)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = manifest.description,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        manifest.permissions.forEach { perm ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = perm,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (isInstalled) {
                            OutlinedButton(
                                onClick = { onInstall(manifest) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ExtenderEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Installed • Re-sync")
                            }
                        } else {
                            Button(
                                onClick = { onInstall(manifest) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Install Extension")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupTab(
    modifier: Modifier,
    settings: UserSettings,
    isServiceRunning: Boolean,
    updateStatus: UpdateStatus,
    onOpenAccessibilitySettings: () -> Unit,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "accessibility_card") {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "1. Accessibility Extension Engine",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                        StatusBadge(
                            text = if (isServiceRunning) "Running" else "Off",
                            active = isServiceRunning
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Allows AppExtender to detect active apps, track scrolling sessions, and draw the camera-hole Dynamic Island HUD and extension overlays without root.\n\nAndroid 13+ sideload tip: If Android shows \"Restricted setting\", open Android Settings → Apps → AppExtender → ⋮ menu (top-right) → Allow restricted settings, then return here.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onOpenAccessibilitySettings,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (isServiceRunning) "Manage Accessibility Service"
                            else "Enable AppExtender Engine"
                        )
                    }
                }
            }
        }

        item(key = "section_app_updates") {
            AppUpdatesCard(
                settings = settings,
                updateStatus = updateStatus,
                onToggleAutoCheck = { enabled ->
                    onUpdateSettings { it.copy(autoCheckUpdates = enabled) }
                },
                onUpdateRepoSlug = { slug ->
                    onUpdateSettings { it.copy(updateRepoSlug = slug.trim()) }
                },
                onCheckForUpdates = onCheckForUpdates,
                onInstallUpdate = onInstallUpdate
            )
        }
    }
}

@Composable
private fun UpdateAvailableBanner(
    updateStatus: UpdateStatus,
    onInstallUpdate: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                when (updateStatus) {
                    is UpdateStatus.Available -> {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update ${updateStatus.info.tagName} ready",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Tap to download and install",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Button(
                            onClick = onInstallUpdate,
                            shape = CircleShape
                        ) {
                            Text("Update")
                        }
                    }

                    is UpdateStatus.Downloading -> {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Downloading ${updateStatus.info.tagName}… ${updateStatus.progressPercent}%",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { updateStatus.progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun AppUpdatesCard(
    settings: UserSettings,
    updateStatus: UpdateStatus,
    onToggleAutoCheck: (Boolean) -> Unit,
    onUpdateRepoSlug: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    var repoDraft by remember(settings.updateRepoSlug) {
        mutableStateOf(settings.updateRepoSlug)
    }
    var showRepoEditor by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (showRepoEditor) 180f else 0f,
        label = "repo_chevron"
    )
    val isBusy = updateStatus is UpdateStatus.Checking || updateStatus is UpdateStatus.Downloading

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "App Updates • v${BuildConfig.VERSION_NAME}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-check GitHub Releases", fontWeight = FontWeight.Medium)
                    Text(
                        text = "Shows a 1-tap Update banner whenever a newer APK is published.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = settings.autoCheckUpdates,
                    onCheckedChange = onToggleAutoCheck
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            val updateSubtitle = when (updateStatus) {
                is UpdateStatus.Checking -> "Checking GitHub Releases…"
                is UpdateStatus.UpToDate -> "You're on the latest version (v${BuildConfig.VERSION_NAME})"
                is UpdateStatus.Available -> "Version ${updateStatus.info.tagName} ready — tap to install"
                is UpdateStatus.Downloading -> "Downloading ${updateStatus.info.tagName}… ${updateStatus.progressPercent}%"
                is UpdateStatus.Error -> updateStatus.message
                UpdateStatus.Idle -> "Tap to check for a newer release"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isBusy) {
                        if (updateStatus is UpdateStatus.Available) {
                            onInstallUpdate()
                        } else {
                            onCheckForUpdates()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (updateStatus is UpdateStatus.Available) {
                                "Install ${updateStatus.info.tagName}"
                            } else {
                                "Check for updates"
                            },
                            fontWeight = FontWeight.SemiBold,
                            color = if (updateStatus is UpdateStatus.Available) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = updateSubtitle,
                            fontSize = 12.sp,
                            color = when (updateStatus) {
                                is UpdateStatus.Error -> MaterialTheme.colorScheme.error
                                is UpdateStatus.UpToDate -> ExtenderEmerald
                                is UpdateStatus.Available -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    when (updateStatus) {
                        is UpdateStatus.Checking -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        is UpdateStatus.Available -> Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Update",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        else -> Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Check for updates",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (updateStatus is UpdateStatus.Downloading) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { updateStatus.progressPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRepoEditor = !showRepoEditor }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("GitHub repository", fontWeight = FontWeight.Medium)
                    Text(
                        text = settings.updateRepoSlug.ifBlank { "Not configured" },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (showRepoEditor) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(chevronRotation)
                )
            }

            AnimatedVisibility(visible = showRepoEditor) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = repoDraft,
                        onValueChange = { repoDraft = it },
                        label = { Text("GitHub repository (owner/repo)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            onUpdateRepoSlug(repoDraft)
                            showRepoEditor = false
                        },
                        shape = CircleShape
                    ) {
                        Text("Save repo")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, active: Boolean) {
    Surface(
        color = if (active) ExtenderEmerald.copy(alpha = 0.16f) else Color(0x22888888),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) ExtenderEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private fun parseComposeColor(hex: String, fallback: Color): Color {
    return runCatching { Color(AndroidColor.parseColor(hex)) }.getOrDefault(fallback)
}
