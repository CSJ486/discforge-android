package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DiscMediaPreset
import com.example.model.FileSystemPreset
import com.example.storage.AppSettings
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LaserWarning
import com.example.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClearRecentProjects: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                )
            }
        }

        HorizontalDivider()
        Text("Authoring Defaults", style = MaterialTheme.typography.titleMedium)

        FileSystemPreset.entries.forEach { preset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onUpdateSettings { it.copy(defaultFileSystemPreset = preset) } }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = settings.defaultFileSystemPreset == preset,
                    onClick = { onUpdateSettings { it.copy(defaultFileSystemPreset = preset) } }
                )
                Text(preset.displayName, style = MaterialTheme.typography.bodyMedium)
            }
        }

        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Preserve Legacy VCD Autorun Files", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Include AUTORUN.INF, VCD_PLAY.EXE, and desktop.ini when instantiating VCD 2.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.preserveLegacyVcdFiles,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(preserveLegacyVcdFiles = checked) } }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Enable Gemini Disc Assistant", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Optional online AI recommendations and volume label suggestions. Core authoring stays 100% offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.enableGeminiAssistant,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(enableGeminiAssistant = checked) } }
            )
        }

        HorizontalDivider()
        OutlinedButton(
            onClick = onClearRecentProjects,
            modifier = Modifier.fillMaxWidth().testTag("clear_recent_button")
        ) {
            Icon(Icons.Filled.DeleteSweep, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Clear Recent Projects History")
        }
    }
}

@Composable
fun AboutScreen() {
    val matrix = listOf(
        Triple("ISO 9660 (Levels 1, 2, 3 >4GB)", "Implemented & Tested", true),
        Triple("Joliet Unicode Extension (UCS-2BE)", "Implemented & Tested", true),
        Triple("Rock Ridge POSIX (SUSP/NM/PX/TF)", "Implemented & Tested", true),
        Triple("El Torito Bootable Catalog & Image", "Implemented & Tested", true),
        Triple("UDF 1.02 / 1.50 / 2.00 / 2.01 / 2.50 / 2.60", "Implemented & Tested", true),
        Triple("Hybrid & Bridge (ISO+Joliet+UDF)", "Implemented & Tested", true),
        Triple("BIN / CUE Raw 2352-byte Output", "Implemented & Tested", true),
        Triple("VCD 2.0 Archive + INFO/ENTRIES Authoring", "Folder Layout + Control Data", false),
        Triple("DVD-Video (VIDEO_TS / AUDIO_TS Bridge)", "Folder Template (Import IFO/VOB)", false),
        Triple("Direct Hardware Optical Burner Drive", "Not Supported on Android API", false)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("About DiscForge", style = MaterialTheme.typography.headlineSmall)
        Text(
            "DiscForge is a native offline Android optical disc authoring engine built with Kotlin, Jetpack Compose, Storage Access Framework, and deterministic streaming sector pipelines.",
            style = MaterialTheme.typography.bodyMedium
        )

        Text("Format Compatibility Matrix", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                matrix.forEach { (format, status, full) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(format, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.55f))
                        Text(
                            status,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (full) LaserSuccess else LaserWarning,
                            modifier = Modifier.weight(0.45f)
                        )
                    }
                }
            }
        }
    }
}
