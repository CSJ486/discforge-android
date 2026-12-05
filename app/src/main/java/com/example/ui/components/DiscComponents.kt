package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.CapacityCalculator
import com.example.model.DiscCapacityConfig
import com.example.model.DiscCapacityStats
import com.example.model.ImageCreationProgress
import com.example.ui.theme.LaserError
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LaserWarning

@Composable
fun DiscCapacityMeterCard(
    stats: DiscCapacityStats,
    capacityConfig: DiscCapacityConfig,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        stats.exceedsCapacity -> LaserError
        stats.percentConsumed > 85f -> LaserWarning
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Album,
                        contentDescription = "Disc capacity",
                        tint = barColor
                    )
                    Text(
                        text = capacityConfig.mediaPreset.displayName,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                Text(
                    text = "%.1f%%".format(stats.percentConsumed),
                    style = MaterialTheme.typography.labelLarge,
                    color = barColor
                )
            }

            LinearProgressIndicator(
                progress = { (stats.percentConsumed / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricMiniLabel("Payload", CapacityCalculator.formatBytes(stats.usedDataBytes))
                MetricMiniLabel("Metadata", CapacityCalculator.formatBytes(stats.metadataOverheadBytes))
                MetricMiniLabel("Available", CapacityCalculator.formatBytes(stats.availableCapacityBytes))
                MetricMiniLabel(
                    if (capacityConfig.fullCapacityPadding) "Padded Image" else "Est. Image",
                    CapacityCalculator.formatBytes(stats.estimatedImageBytes)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${stats.fileCount} files • ${stats.folderCount} folders",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${stats.totalSectorsRequired} / ${stats.discTotalSectors} sectors (${capacityConfig.sectorMode.userDataBytes} B)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = stats.exceedsCapacity) {
                Text(
                    text = "Payload exceeds selected disc capacity. Switch to DVD/Blu-ray or Custom Capacity.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LaserError
                )
            }
        }
    }
}

@Composable
private fun MetricMiniLabel(title: String, value: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun ImageBuildProgressDialog(
    progress: ImageCreationProgress,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onMinimize: (() -> Unit)? = null
) {
    val isFinished = progress.isCompleted || progress.isCancelled || progress.errorMessage != null

    Dialog(
        onDismissRequest = { if (isFinished) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = isFinished, dismissOnClickOutside = false)
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        imageVector = when {
                            progress.errorMessage != null -> Icons.Filled.Error
                            progress.isCompleted -> Icons.Filled.CheckCircle
                            progress.isCancelled -> Icons.Filled.Cancel
                            else -> Icons.Filled.DiscFull
                        },
                        contentDescription = "Build status",
                        tint = when {
                            progress.errorMessage != null -> LaserError
                            progress.isCompleted -> LaserSuccess
                            progress.isCancelled -> LaserWarning
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = when {
                            progress.errorMessage != null -> "Image Build Failed"
                            progress.isCompleted -> "Image Created"
                            progress.isCancelled -> "Build Cancelled"
                            else -> "Mastering Optical Image"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                }

                Text(
                    text = progress.errorMessage ?: progress.currentOperation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (progress.errorMessage != null) LaserError else MaterialTheme.colorScheme.onSurface
                )

                if (!isFinished || progress.isCompleted) {
                    LinearProgressIndicator(
                        progress = { if (progress.isCompleted) 1f else progress.percentage },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${(progress.percentage * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "${CapacityCalculator.formatBytes(progress.bytesWritten)} / ${CapacityCalculator.formatBytes(progress.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Text(
                        text = "Sectors: ${progress.sectorsWritten} / ${progress.totalSectors}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (progress.currentFilename.isNotBlank()) {
                        Text(
                            text = "Item: ${progress.currentFilename}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!isFinished) {
                        Text(
                            text = "Runs in background — you can hide this dialog or open other apps and receive a default sound notification when completed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    if (!isFinished) {
                        if (onMinimize != null) {
                            TextButton(
                                onClick = onMinimize,
                                modifier = Modifier.testTag("minimize_build_dialog_button")
                            ) {
                                Text("Run in Background")
                            }
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_build_button")
                        ) {
                            Text("Cancel")
                        }
                    } else {
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_build_dialog_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}
