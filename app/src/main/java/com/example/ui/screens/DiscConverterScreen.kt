package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.CapacityCalculator
import com.example.engine.DetectedOpticalImageLayout
import com.example.model.ChdOutputMode
import com.example.model.ConvertFormatCategory
import com.example.model.ConverterSectorOverride
import com.example.model.DiscConversionOptions
import com.example.model.DiscConversionReport
import com.example.model.DiscConvertFormat
import com.example.model.Iso9660Level
import com.example.model.ParsedCueOrCcdSheet
import com.example.model.UdfRevision
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DiscConverterScreen(
    sourceFilename: String?,
    sourceBytes: Long,
    detectedLayout: DetectedOpticalImageLayout?,
    descriptorFilename: String?,
    parsedSheet: ParsedCueOrCcdSheet?,
    options: DiscConversionOptions,
    lastReport: DiscConversionReport?,
    isConverting: Boolean,
    conversionProgress: Float,
    statusMessage: String?,
    onPickSourceImage: () -> Unit,
    onPickDescriptorSheet: () -> Unit,
    onClearDescriptorSheet: () -> Unit,
    onClearSource: () -> Unit,
    onUpdateOptions: ((DiscConversionOptions) -> DiscConversionOptions) -> Unit,
    onCancelConversion: () -> Unit,
    onInspectInExplorer: () -> Unit,
    onConvertClick: (DiscConvertFormat) -> Unit
) {
    var targetFormat by remember { mutableStateOf(DiscConvertFormat.ISO_9660_JOLIET) }
    var activeCategory by remember { mutableStateOf(ConvertFormatCategory.FILESYSTEM) }
    var showTracksInspector by remember { mutableStateOf(false) }
    var showSidecarPreview by remember { mutableStateOf(false) }

    val missingRequiredFilesystem = targetFormat.isFilesystemRebuild &&
        detectedLayout != null &&
        !detectedLayout.isDescriptorOnly &&
        !detectedLayout.hasOpticalFilesystem

    val canConvert = detectedLayout != null &&
        !detectedLayout.isDescriptorOnly &&
        (detectedLayout.chdInfo?.isReadableCodec ?: true) &&
        !missingRequiredFilesystem &&
        !isConverting

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Banner
        Surface(
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 2.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.SwapHoriz,
                            contentDescription = "Optical Image Converter",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "CDs & Optical Image Converter",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        "Convert filesystems (ISO 9660, Joliet, Rock Ridge, UDF, Bridge) and disc containers (.ISO, .BIN/.CUE, .CCD/.IMG, .TOC/.BIN, .NRG, .CSO, .CHD, .MDF/.MDS).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 1. Source Disc Image Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "1. Source Optical Image",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (sourceFilename != null && !isConverting) {
                        TextButton(
                            onClick = onClearSource,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("converter_clear_source_button")
                        ) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear source image", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }

                Text(
                    "Supported inputs: .iso, .bin, .ccd, .img, .chd, .cso, .nrg, .mdf, .cue",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onPickSourceImage,
                    enabled = !isConverting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("converter_pick_source_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (detectedLayout?.isDescriptorOnly == true) {
                            "Select Paired .IMG / .BIN Data Image"
                        } else {
                            sourceFilename ?: "Select Source Optical Image"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Optional Descriptor Pairing (.CCD / .CUE)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onPickDescriptorSheet,
                        enabled = !isConverting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("converter_pick_descriptor_button")
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            descriptorFilename ?: "Attach .CCD / .CUE Sheet",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (descriptorFilename != null && !isConverting) {
                        IconButton(
                            onClick = onClearDescriptorSheet,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("converter_clear_descriptor_button")
                        ) {
                            Icon(Icons.Filled.Clear, contentDescription = "Detach descriptor sheet")
                        }
                    }
                }

                if (detectedLayout != null && sourceFilename != null) {
                    val isWarn = detectedLayout.isDescriptorOnly || (detectedLayout.chdInfo?.isReadableCodec == false)
                    Surface(
                        color = if (isWarn) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        if (isWarn) Icons.Filled.Warning else Icons.Filled.Album,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        detectedLayout.detectedFormatLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (detectedLayout.isDescriptorOnly) {
                                Text(
                                    "CloneCD/CUE descriptor loaded. Tap \"Select Paired .IMG / .BIN Data Image\" above to finish loading.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else {
                                Text(
                                    "${CapacityCalculator.formatBytes(sourceBytes)} • ${detectedLayout.sectorCount} sectors x ${detectedLayout.physicalSectorSize} B" +
                                        if (detectedLayout.subchannelBytes > 0) " (+${detectedLayout.subchannelBytes}B subchannel)" else "",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (detectedLayout.hasOpticalFilesystem) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        detectedLayout.filesystemSummary?.let { fs ->
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    fs,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        detectedLayout.volumeLabel?.let { vol ->
                                            Text(
                                                "Label: $vol",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            detectedLayout.chdInfo?.let { chd ->
                                Text(
                                    "CHD v${chd.version} • ${chd.totalHunks} hunks (${chd.hunkBytes} B/hunk, unit ${chd.unitBytes} B) • Raw SHA-1: ${chd.rawSha1Hex.take(12)}...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (chd.unsupportedCodecReason != null) {
                                    Text(
                                        chd.unsupportedCodecReason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            detectedLayout.csoInfo?.let { cso ->
                                Text(
                                    "CISO v${cso.version} • ${cso.totalBlocks} compressed blocks (${CapacityCalculator.formatBytes(cso.totalBytes)} logical)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Track & metadata collapsible inspector + Explore handoff
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val tracks = detectedLayout.tracks.ifEmpty { parsedSheet?.tracks.orEmpty() }
                                if (tracks.isNotEmpty() || detectedLayout.chdInfo != null) {
                                    TextButton(
                                        onClick = { showTracksInspector = !showTracksInspector },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("converter_toggle_tracks_button")
                                    ) {
                                        Icon(
                                            if (showTracksInspector) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = "Toggle track details",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("${tracks.size.coerceAtLeast(1)} Track(s)")
                                    }
                                }
                                if (!detectedLayout.isDescriptorOnly && (detectedLayout.chdInfo?.isReadableCodec != false)) {
                                    TextButton(
                                        onClick = onInspectInExplorer,
                                        enabled = !isConverting,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("converter_inspect_explorer_button")
                                    ) {
                                        Icon(Icons.Filled.Search, contentDescription = "Open in Explorer", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Explore Files")
                                    }
                                }
                            }

                            AnimatedVisibility(visible = showTracksInspector) {
                                val tracks = detectedLayout.tracks.ifEmpty { parsedSheet?.tracks.orEmpty() }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (tracks.isEmpty()) {
                                        Text(
                                            "Single data track (LBA 0 • ${detectedLayout.sectorCount} sectors)",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    } else {
                                        tracks.forEach { trk ->
                                            Text(
                                                "Track %02d • %s • LBA %d (%d frames)".format(
                                                    Locale.US,
                                                    trk.trackNumber,
                                                    trk.modeLabel,
                                                    trk.startLba,
                                                    trk.frameCount
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Output Format Card (Grouped by Filesystem vs Container/Raw)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "2. Target Output Format",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            targetFormat.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConvertFormatCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = activeCategory == cat,
                            onClick = { activeCategory = cat },
                            label = {
                                Text(
                                    cat.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            enabled = !isConverting,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("converter_category_${cat.name.lowercase(Locale.US)}")
                        )
                    }
                }

                DiscConvertFormat.entries
                    .filter { it.category == activeCategory }
                    .forEach { fmt ->
                        val selected = targetFormat == fmt
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isConverting) { targetFormat = fmt }
                                .testTag("converter_target_${fmt.name.lowercase(Locale.US)}"),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { if (!isConverting) targetFormat = fmt },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(fmt.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        if (fmt.sidecarExtension != null) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    "+.${fmt.sidecarExtension.uppercase(Locale.US)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        } else if (fmt == DiscConvertFormat.CHD || fmt == DiscConvertFormat.CSO) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.tertiaryContainer
                                            ) {
                                                Text(
                                                    "COMPRESSED",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        } else if (fmt.isFilesystemRebuild) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    "REBUILD FS",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        fmt.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                if (missingRequiredFilesystem) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = "No ISO or UDF filesystem detected",
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                "This source has no ISO 9660 or UDF filesystem (e.g. Audio CD or raw binary). Switch to 'CD Track, Raw & Archive' and pick ISO Direct Copy or BIN / CUE.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        // 3. Conversion Options Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "3. Conversion Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                // Filesystem Rebuild Settings (ISO 9660, Joliet, Rock Ridge, UDF, Bridge)
                AnimatedVisibility(visible = targetFormat.isFilesystemRebuild) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                "Target Filesystem Configuration",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedTextField(
                            value = options.customVolumeLabel,
                            onValueChange = { text ->
                                onUpdateOptions { it.copy(customVolumeLabel = text.take(32)) }
                            },
                            label = { Text("Volume Label Override (Optional)") },
                            placeholder = {
                                Text(detectedLayout?.volumeLabel ?: "Preserve source volume label")
                            },
                            singleLine = true,
                            enabled = !isConverting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("converter_volume_label_input")
                        )

                        if (targetFormat != DiscConvertFormat.UDF) {
                            Text(
                                "ISO 9660 Conformance Level",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    Iso9660Level.LEVEL_1 to "Level 1",
                                    Iso9660Level.LEVEL_2 to "Level 2",
                                    Iso9660Level.LEVEL_3 to "Level 3"
                                ).forEach { (lvl, shortLbl) ->
                                    FilterChip(
                                        selected = options.isoLevel == lvl,
                                        onClick = {
                                            if (!isConverting) onUpdateOptions { it.copy(isoLevel = lvl) }
                                        },
                                        label = { Text(shortLbl) },
                                        enabled = !isConverting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("converter_iso_level_${lvl.name.lowercase(Locale.US)}")
                                    )
                                }
                            }
                        }

                        if (targetFormat == DiscConvertFormat.UDF || targetFormat == DiscConvertFormat.ISO_UDF_BRIDGE) {
                            Text(
                                "UDF Standard Revision",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    UdfRevision.REV_1_02 to "1.02",
                                    UdfRevision.REV_1_50 to "1.50",
                                    UdfRevision.REV_2_01 to "2.01",
                                    UdfRevision.REV_2_50 to "2.50"
                                ).forEach { (rev, shortLbl) ->
                                    FilterChip(
                                        selected = options.udfRevision == rev,
                                        onClick = {
                                            if (!isConverting) onUpdateOptions { it.copy(udfRevision = rev) }
                                        },
                                        label = { Text(shortLbl) },
                                        enabled = !isConverting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("converter_udf_rev_${shortLbl.replace(".", "_")}")
                                    )
                                }
                            }
                        }

                        if (targetFormat == DiscConvertFormat.ISO_UDF_BRIDGE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        "Include Joliet in Bridge",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        "Adds Joliet UCS-2 descriptor alongside ISO 9660 + UDF.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = options.bridgeIncludeJoliet,
                                    onCheckedChange = { checked ->
                                        if (!isConverting) onUpdateOptions { it.copy(bridgeIncludeJoliet = checked) }
                                    },
                                    enabled = !isConverting,
                                    modifier = Modifier.testTag("converter_bridge_joliet_switch")
                                )
                            }
                        }

                        if (targetFormat != DiscConvertFormat.UDF) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        "Preserve El Torito Boot Catalog",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        "Carries BIOS / UEFI boot images from bootable source discs.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = options.preserveElToritoBoot,
                                    onCheckedChange = { checked ->
                                        if (!isConverting) onUpdateOptions { it.copy(preserveElToritoBoot = checked) }
                                    },
                                    enabled = !isConverting,
                                    modifier = Modifier.testTag("converter_preserve_boot_switch")
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }

                Text(
                    "Sector Layout Handling",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ConverterSectorOverride.AUTO to "Auto",
                        ConverterSectorOverride.MODE_1 to "Mode 1",
                        ConverterSectorOverride.MODE_2_XA to "Mode 2 XA"
                    ).forEach { (mode, shortText) ->
                        FilterChip(
                            selected = options.sectorOverride == mode,
                            onClick = {
                                if (!isConverting) onUpdateOptions { it.copy(sectorOverride = mode) }
                            },
                            label = { Text(shortText) },
                            enabled = !isConverting,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("converter_sector_${mode.name.lowercase(Locale.US)}")
                        )
                    }
                }

                AnimatedVisibility(visible = targetFormat == DiscConvertFormat.CHD) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                "MAME CHD Archive Settings",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ChdOutputMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = options.chdOutputMode == mode,
                                    onClick = {
                                        if (!isConverting) onUpdateOptions { it.copy(chdOutputMode = mode) }
                                    },
                                    label = { Text(mode.shortLabel) },
                                    enabled = !isConverting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("converter_chd_mode_${mode.name.lowercase(Locale.US)}")
                                )
                            }
                        }

                        if (options.chdOutputMode == ChdOutputMode.V4_ZLIB) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Deflate Compression Level", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "Level ${options.chdZlibLevel} (${compressionLevelLabel(options.chdZlibLevel)})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = options.chdZlibLevel.toFloat(),
                                    onValueChange = { raw ->
                                        onUpdateOptions { it.copy(chdZlibLevel = raw.roundToInt().coerceIn(1, 9)) }
                                    },
                                    valueRange = 1f..9f,
                                    steps = 7,
                                    enabled = !isConverting,
                                    modifier = Modifier.testTag("converter_chd_zlib_slider")
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = targetFormat == DiscConvertFormat.CSO) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                "CISO (.cso) Compression Settings",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Zlib Deflate Level", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Level ${options.csoZlibLevel} (${compressionLevelLabel(options.csoZlibLevel)})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = options.csoZlibLevel.toFloat(),
                            onValueChange = { raw ->
                                onUpdateOptions { it.copy(csoZlibLevel = raw.roundToInt().coerceIn(1, 9)) }
                            },
                            valueRange = 1f..9f,
                            steps = 7,
                            enabled = !isConverting,
                            modifier = Modifier.testTag("converter_cso_zlib_slider")
                        )
                    }
                }

                AnimatedVisibility(visible = targetFormat == DiscConvertFormat.CCD_IMG) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    "CloneCD Raw + 96B Subchannels (2448 B)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Off writes standard 2352 B/sector .img + .ccd; On appends 96-byte P-W subcode frames.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = options.ccdInclude2448Subchannel,
                                onCheckedChange = { checked ->
                                    if (!isConverting) onUpdateOptions { it.copy(ccdInclude2448Subchannel = checked) }
                                },
                                enabled = !isConverting,
                                modifier = Modifier.testTag("converter_ccd_subchannel_switch")
                            )
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Column {
                            Text(
                                "Compute SHA-1 & CRC-32 Checksums",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "Generates verification hashes for converted output files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = options.verifyChecksums,
                        onCheckedChange = { checked ->
                            if (!isConverting) onUpdateOptions { it.copy(verifyChecksums = checked) }
                        },
                        enabled = !isConverting,
                        modifier = Modifier.testTag("converter_verify_checksums_switch")
                    )
                }
            }
        }

        // Progress Card
        if (isConverting) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Converting sectors (${(conversionProgress * 100).toInt()}%)...",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = onCancelConversion,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("converter_cancel_button")
                        ) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel conversion", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }
                    LinearProgressIndicator(
                        progress = { conversionProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Album, contentDescription = null)
                    Text(msg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Conversion Report & Sidecar Preview Card
        lastReport?.let { report ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.testTag("converter_report_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = "Conversion completed",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Conversion Summary",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        "${report.primaryOutputFilename} (${CapacityCalculator.formatBytes(report.outputBytes)})" +
                            (report.sidecarOutputFilename?.let { " + $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    report.filesystemSummary?.takeIf { report.targetFormat.isFilesystemRebuild }?.let { fs ->
                        Text(
                            "Filesystem: $fs",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        "Sectors: ${report.sectorCount} x ${report.outputSectorSize} B • Time: ${report.elapsedMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    report.compressionSavedPercent?.let { saved ->
                        val label = if (saved >= 0.0) {
                            "Space saved: ${"%.1f".format(Locale.US, saved)}% (${CapacityCalculator.formatBytes(report.inputBytes)} -> ${CapacityCalculator.formatBytes(report.outputBytes)})"
                        } else {
                            "Archive overhead: ${CapacityCalculator.formatBytes(report.outputBytes)}"
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    report.crc32Hex?.let { crc ->
                        Text(
                            "CRC-32: $crc",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    report.sha1Hex?.let { sha ->
                        Text(
                            "SHA-1: $sha",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    if (!report.generatedSidecarPreview.isNullOrBlank()) {
                        TextButton(
                            onClick = { showSidecarPreview = !showSidecarPreview },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("converter_sidecar_preview_button")
                        ) {
                            Icon(
                                if (showSidecarPreview) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle sidecar preview",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Preview Generated Sidecar")
                        }
                        AnimatedVisibility(visible = showSidecarPreview) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    report.generatedSidecarPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = { onConvertClick(targetFormat) },
            enabled = canConvert,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("converter_start_button")
        ) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Convert & Save as ${targetFormat.label}")
        }
    }
}

private fun compressionLevelLabel(level: Int): String = when {
    level <= 3 -> "Fast"
    level <= 6 -> "Balanced"
    else -> "Best Ratio"
}
