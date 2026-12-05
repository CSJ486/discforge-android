package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.CapacityCalculator
import com.example.engine.DetectedOpticalImageLayout
import com.example.model.DiscConvertFormat

@Composable
fun DiscConverterScreen(
    sourceFilename: String?,
    sourceBytes: Long,
    detectedLayout: DetectedOpticalImageLayout?,
    isConverting: Boolean,
    conversionProgress: Float,
    statusMessage: String?,
    onPickSourceImage: () -> Unit,
    onConvertClick: (DiscConvertFormat) -> Unit
) {
    var targetFormat by remember { mutableStateOf(DiscConvertFormat.ISO) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("CDs & Optical Image Converter", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Convert optical disc images offline between .ISO, .BIN/.CUE, .MDF/.MDS, and raw 2048/2352/2448 optical formats.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Source Disc Image (.iso / .bin / .mdf / .img)", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = onPickSourceImage,
                    enabled = !isConverting,
                    modifier = Modifier.fillMaxWidth().testTag("converter_pick_source_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(sourceFilename ?: "Select Source Disc Image")
                }

                if (detectedLayout != null && sourceFilename != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Detected: ${detectedLayout.detectedFormatLabel}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${CapacityCalculator.formatBytes(sourceBytes)} • ${detectedLayout.sectorCount} sectors x ${detectedLayout.physicalSectorSize} B",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Output Format", style = MaterialTheme.typography.titleMedium)
                DiscConvertFormat.entries.forEach { fmt ->
                    val selected = targetFormat == fmt
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isConverting) { targetFormat = fmt }
                            .testTag("converter_target_${fmt.name.lowercase()}"),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(selected = selected, onClick = { if (!isConverting) targetFormat = fmt })
                            Column {
                                Text(fmt.label, style = MaterialTheme.typography.titleSmall)
                                Text(fmt.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (isConverting) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Converting sectors (${(conversionProgress * 100).toInt()}%)...", style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(progress = { conversionProgress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Album, contentDescription = null)
                    Text(msg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Button(
            onClick = { onConvertClick(targetFormat) },
            enabled = detectedLayout != null && !isConverting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("converter_start_button")
        ) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Convert & Save as ${targetFormat.label}")
        }
    }
}
