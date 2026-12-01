package com.appextender.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import com.appextender.app.model.SettingType
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionDetailDialog(
    extension: InstalledExtension,
    canResetScript: Boolean,
    onDismiss: () -> Unit,
    onUpdateSetting: (key: String, value: String) -> Unit,
    onSaveScript: (newScript: String) -> Unit,
    onResetScript: () -> Unit
) {
    var activeSection by remember { mutableIntStateOf(0) } // 0 = Settings, 1 = JS Code
    var scriptDraft by remember(extension.manifest.script) {
        mutableStateOf(extension.manifest.script)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(extension.manifest.name, fontWeight = FontWeight.Bold)
                Text(
                    text = "v${extension.manifest.version} • Targets: ${formatTargets(extension.manifest.targetPackages)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeSection == 0,
                        onClick = { activeSection = 0 },
                        label = { Text("Settings") }
                    )
                    FilterChip(
                        selected = activeSection == 1,
                        onClick = { activeSection = 1 },
                        label = { Text("JS Code") }
                    )
                }

                if (activeSection == 0) {
                    Text(
                        text = extension.manifest.description,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Permissions: ${extension.manifest.permissions.joinToString(", ")}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (extension.manifest.settingsSchema.isEmpty()) {
                        Text(
                            text = "This extension has no configurable settings.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        HorizontalDivider()
                        extension.manifest.settingsSchema.forEach { def ->
                            val currentVal = extension.resolvedSetting(def.key, def.defaultValue)
                            when (def.type) {
                                SettingType.SLIDER -> {
                                    val numeric = currentVal.toFloatOrNull()
                                        ?: def.defaultValue.toFloatOrNull()
                                        ?: def.min
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(def.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text(
                                                text = numeric.roundToInt().toString(),
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontSize = 14.sp
                                            )
                                        }
                                        if (def.description.isNotBlank()) {
                                            Text(
                                                text = def.description,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Slider(
                                            value = numeric.coerceIn(def.min, def.max),
                                            onValueChange = { v ->
                                                onUpdateSetting(def.key, v.roundToInt().toString())
                                            },
                                            valueRange = def.min..def.max
                                        )
                                    }
                                }

                                SettingType.TOGGLE -> {
                                    val checked = currentVal.equals("true", ignoreCase = true)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text(def.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            if (def.description.isNotBlank()) {
                                                Text(
                                                    text = def.description,
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = checked,
                                            onCheckedChange = { onUpdateSetting(def.key, it.toString()) }
                                        )
                                    }
                                }

                                SettingType.TEXT -> {
                                    var textDraft by remember(def.key, currentVal) {
                                        mutableStateOf(currentVal)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(def.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        if (def.description.isNotBlank()) {
                                            Text(
                                                text = def.description,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedTextField(
                                            value = textDraft,
                                            onValueChange = {
                                                textDraft = it
                                                onUpdateSetting(def.key, it)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    }
                                }

                                SettingType.SELECT -> {
                                    var expanded by remember(def.key) { mutableStateOf(false) }
                                    val selectedLabel = def.options
                                        .firstOrNull { it.value.equals(currentVal, ignoreCase = true) }
                                        ?.label
                                        ?: currentVal
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(def.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        if (def.description.isNotBlank()) {
                                            Text(
                                                text = def.description,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        ExposedDropdownMenuBox(
                                            expanded = expanded,
                                            onExpandedChange = { expanded = !expanded }
                                        ) {
                                            OutlinedTextField(
                                                value = selectedLabel,
                                                onValueChange = {},
                                                readOnly = true,
                                                singleLine = true,
                                                trailingIcon = {
                                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                                                },
                                                modifier = Modifier
                                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                                    .fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            ExposedDropdownMenu(
                                                expanded = expanded,
                                                onDismissRequest = { expanded = false }
                                            ) {
                                                def.options.forEach { opt ->
                                                    DropdownMenuItem(
                                                        text = { Text(opt.label) },
                                                        onClick = {
                                                            onUpdateSetting(def.key, opt.value)
                                                            expanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Edit extension JavaScript live. Changes recompile immediately.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = scriptDraft,
                        onValueChange = { scriptDraft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp),
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveScript(scriptDraft) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Save Script")
                        }
                        if (canResetScript) {
                            OutlinedButton(
                                onClick = onResetScript,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Reset Default")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

@Composable
fun CreateExtensionDialog(
    onDismiss: () -> Unit,
    onCreate: (ExtensionManifest) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var targetPkg by remember { mutableStateOf("com.twitter.android") }
    var description by remember { mutableStateOf("Custom JavaScript extension") }
    var script by remember {
        mutableStateOf(
            """
            function onScreenUpdate(screen) {
              var nodes = screen.nodes || [];
              for (var i = 0; i < nodes.length; i++) {
                var n = nodes[i];
                var txt = (n.text || n.contentDescription || "");
                if (txt.toLowerCase().indexOf("breaking") !== -1) {
                  ext.overlay.drawTag(n.bounds, {
                    label: "Custom Tag",
                    sublabel: "Matched keyword",
                    badgeColor: "#0EA5E9",
                    dimOpacity: 0.15
                  });
                }
              }
            }
            """.trimIndent()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Custom Extension", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Extension name") },
                    placeholder = { Text("e.g. Spoiler Shield") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetPkg,
                    onValueChange = { targetPkg = it },
                    label = { Text("Target app package (or * for all)") },
                    placeholder = { Text("com.twitter.android") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "JavaScript (must define onScreenUpdate(screen))",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = script,
                    onValueChange = { script = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim().ifBlank { "My Extension" }
                    val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                        .ifBlank { "custom-ext" }
                    val targets = targetPkg.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        .ifEmpty { listOf("*") }
                    onCreate(
                        ExtensionManifest(
                            id = "custom-$slug-${System.currentTimeMillis() % 10000}",
                            name = cleanName,
                            version = "1.0.0",
                            author = "You",
                            description = description.trim().ifBlank { "Custom user extension" },
                            category = "Custom",
                            accentColorHex = "#38BDF8",
                            targetPackages = targets,
                            permissions = listOf("ui.read", "overlay.draw", "storage"),
                            script = script
                        )
                    )
                }
            ) {
                Text("Install")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

fun formatTargets(packages: List<String>): String {
    val labels = packages.map { pkg ->
        when (pkg) {
            "com.twitter.android" -> "X"
            "com.instagram.android" -> "Instagram"
            "com.google.android.youtube" -> "YouTube"
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> "TikTok"
            "com.linkedin.android" -> "LinkedIn"
            "com.reddit.frontpage" -> "Reddit"
            "com.facebook.katana" -> "Facebook"
            "com.instagram.barcelona" -> "Threads"
            "*" -> "All Apps"
            else -> pkg
        }
    }.distinct()
    return if (labels.size <= 3) labels.joinToString(", ")
    else labels.take(3).joinToString(", ") + " +${labels.size - 3} more"
}
