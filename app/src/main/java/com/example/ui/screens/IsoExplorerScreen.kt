package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.CapacityCalculator
import com.example.model.AudioRipFormat
import com.example.model.ImageChecksumResult
import com.example.model.ImageInspectionResult
import com.example.model.InspectedAudioTrack
import com.example.model.InspectedDiscEntry
import com.example.ui.theme.LaserError
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LaserWarning

@Composable
fun IsoExplorerScreen(
    inspected: ImageInspectionResult?,
    isInspecting: Boolean,
    statusMessage: String?,
    extractionMessage: String?,
    onOpenIsoClick: () -> Unit,
    onOpenCueSheetClick: () -> Unit = {},
    onLocateAudioBinClick: () -> Unit = {},
    onRipAudioTrackClick: (InspectedAudioTrack, AudioRipFormat) -> Unit = { _, _ -> },
    onRipAllAudioTracksClick: (AudioRipFormat) -> Unit = {},
    onExtractAllClick: () -> Unit,
    onExtractFolderClick: (String) -> Unit,
    onExtractFileClick: (InspectedDiscEntry) -> Unit,
    onEditInWorkspaceClick: () -> Unit,
    onInspectPropertiesClick: () -> Unit,
    onDismissExtraction: () -> Unit
) {
    var currentPath by remember(inspected?.uriString, inspected?.filename) { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedRipFormat by remember { mutableStateOf(AudioRipFormat.WAV) }

    BackHandler(enabled = searchQuery.isNotBlank() || currentPath.isNotEmpty()) {
        if (searchQuery.isNotBlank()) {
            searchQuery = ""
        } else {
            currentPath = currentPath.substringBeforeLast('/', "")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 600.dp
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ISO / UDF Explorer",
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = inspected?.filename ?: "Open an .iso, .bin, or .cue disc image to browse & extract",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenCueSheetClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("explorer_open_cue_button")
                        ) {
                            Icon(Icons.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open .CUE", maxLines = 1)
                        }
                        Button(
                            onClick = onOpenIsoClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("explorer_open_iso_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Image", maxLines = 1)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "ISO / UDF Explorer",
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = inspected?.filename ?: "Open an .iso, .bin, or .cue disc image to browse & extract",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenCueSheetClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("explorer_open_cue_button")
                        ) {
                            Icon(Icons.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open .CUE", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = onOpenIsoClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("explorer_open_iso_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Image", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        val visibleEntries = remember(inspected?.entries, currentPath, searchQuery) {
            if (inspected == null) emptyList()
            else {
                val base = if (searchQuery.isNotBlank()) {
                    inspected.entries.filter { it.name.contains(searchQuery, ignoreCase = true) }
                } else {
                    inspected.entries.filter { entry ->
                        val parent = entry.path.substringBeforeLast('/', "")
                        parent == currentPath
                    }
                }
                base.sortedWith(compareByDescending<InspectedDiscEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isInspecting) {
                item(key = "inspecting_bar") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            extractionMessage?.let { msg ->
                item(key = "extraction_message") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = onDismissExtraction) { Text("Dismiss") }
                        }
                    }
                }
            }

            if (inspected == null) {
                item(key = "empty_explorer_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DiscFull,
                                contentDescription = "No image opened",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("No Disc Image Loaded", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tap Open Image to inspect ISO 9660, Joliet, Rock Ridge, UDF, El Torito, or BIN images directly from Storage Access Framework without root.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            statusMessage?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall, color = LaserError)
                            }
                        }
                    }
                }
            } else {
                item(key = "image_summary_card") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(inspected.volumeLabel, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${inspected.filesystemSummary} • ${inspected.fileCount} files, ${inspected.directoryCount} folders",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Icon(
                                    imageVector = if (inspected.integrity.isValid) Icons.Filled.Verified else Icons.Filled.Warning,
                                    contentDescription = inspected.integrity.summary,
                                    tint = if (inspected.integrity.isValid) LaserSuccess else LaserWarning
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (inspected.isAudioCd) {
                                    if (inspected.uriString.isBlank()) {
                                        Button(
                                            onClick = onLocateAudioBinClick,
                                            modifier = Modifier.testTag("locate_audio_bin_button")
                                        ) {
                                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Locate .BIN")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onRipAllAudioTracksClick(selectedRipFormat) },
                                            modifier = Modifier.testTag("rip_all_tracks_button")
                                        ) {
                                            Icon(Icons.Filled.LibraryMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Rip All (${selectedRipFormat.extension.uppercase()})")
                                        }
                                        if (inspected.entries.isNotEmpty()) {
                                            FilledTonalButton(
                                                onClick = onExtractAllClick,
                                                modifier = Modifier.testTag("extract_all_button")
                                            ) {
                                                Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Extract Data")
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onLocateAudioBinClick,
                                        modifier = Modifier.testTag("attach_cue_or_bin_button")
                                    ) {
                                        Text(if (inspected.uriString.isBlank()) "Select .BIN" else "Switch .BIN")
                                    }
                                } else {
                                    Button(
                                        onClick = onExtractAllClick,
                                        modifier = Modifier.testTag("extract_all_button")
                                    ) {
                                        Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Extract All")
                                    }
                                    FilledTonalButton(
                                        onClick = onEditInWorkspaceClick,
                                        modifier = Modifier.testTag("edit_iso_in_workspace_button")
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Edit in Author")
                                    }
                                    if (currentPath.isNotEmpty()) {
                                        FilledTonalButton(onClick = { onExtractFolderClick(currentPath) }) {
                                            Text("Extract Folder")
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = onInspectPropertiesClick,
                                    modifier = Modifier.testTag("view_properties_button")
                                ) {
                                    Text("Properties")
                                }
                            }
                        }
                    }
                }

                if (inspected.isAudioCd) {
                    item(key = "audio_ripper_format_card") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Audio CD Ripper Format",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AudioRipFormat.entries.forEach { fmt ->
                                        FilterChip(
                                            selected = selectedRipFormat == fmt,
                                            onClick = { selectedRipFormat = fmt },
                                            label = { Text(fmt.label) },
                                            modifier = Modifier.testTag("rip_format_${fmt.name.lowercase()}")
                                        )
                                    }
                                }
                                if (inspected.publisherId.isNotBlank()) {
                                    Text(
                                        text = "Performer: ${inspected.publisherId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    items(inspected.audioTracks, key = { "audio_track_${it.trackNumber}_${it.startSector}" }) { track ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Audiotrack,
                                    contentDescription = track.title,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Track %02d • %s".format(track.trackNumber, track.title),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    val metaParts = buildList {
                                        add(track.durationMsf)
                                        add("${track.sectorCount} sec")
                                        if (track.performer.isNotBlank()) add(track.performer)
                                        if (track.isrc.isNotBlank()) add("ISRC ${track.isrc}")
                                        if (track.flags.isNotEmpty()) add("FLAGS ${track.flags.joinToString(",") { it.code }}")
                                    }
                                    Text(
                                        text = metaParts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onRipAudioTrackClick(track, selectedRipFormat) },
                                    enabled = inspected.uriString.isNotBlank() && track.sectorCount > 0L,
                                    modifier = Modifier.testTag("rip_track_${track.trackNumber}")
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Rip ${selectedRipFormat.extension.uppercase()}")
                                }
                            }
                        }
                    }
                }
                if (!inspected.isAudioCd || inspected.entries.isNotEmpty()) {
                    item(key = "explorer_search_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (currentPath.isNotEmpty()) {
                                FilledTonalIconButton(
                                    onClick = { currentPath = currentPath.substringBeforeLast('/', "") },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Up directory")
                                }
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Filter in ${currentPath.ifEmpty { "/" }}...") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    items(visibleEntries, key = { it.path }) { entry ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (entry.isDirectory) {
                                        currentPath = entry.path
                                        searchQuery = ""
                                    } else {
                                        onExtractFileClick(entry)
                                    }
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                    contentDescription = entry.name,
                                    tint = if (entry.isDirectory) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (entry.isDirectory) entry.path
                                        else if (entry.inlineData != null) "${CapacityCalculator.formatBytes(entry.sizeBytes)} • Inline UDF"
                                        else "${CapacityCalculator.formatBytes(entry.sizeBytes)} • LBA ${entry.extentLba}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (entry.isDirectory) {
                                    IconButton(onClick = { onExtractFolderClick(entry.path) }) {
                                        Icon(Icons.Filled.DriveFolderUpload, contentDescription = "Extract folder")
                                    }
                                } else {
                                    IconButton(onClick = { onExtractFileClick(entry) }) {
                                        Icon(Icons.Filled.Download, contentDescription = "Extract file")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImagePropertiesScreen(
    inspected: ImageInspectionResult?,
    checksumResult: ImageChecksumResult?,
    isComputingChecksums: Boolean,
    onComputeChecksums: () -> Unit,
    onOpenIsoClick: () -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Image Properties & Integrity",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onOpenIsoClick,
                modifier = Modifier.testTag("properties_open_iso_button")
            ) {
                Text("Open ISO", maxLines = 1)
            }
        }

        if (inspected == null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("No image selected", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Open an existing .iso or .bin optical image to inspect volume descriptors, UDF revision, ISO 9660 level, sector counts, bootable status, checksums, and run an integrity audit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            // Integrity Banner
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (inspected.integrity.isValid)
                        LaserSuccess.copy(alpha = 0.14f) else LaserWarning.copy(alpha = 0.14f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (inspected.integrity.isValid) Icons.Filled.Verified else Icons.Filled.Warning,
                            contentDescription = "Integrity check",
                            tint = if (inspected.integrity.isValid) LaserSuccess else LaserWarning
                        )
                        Text(inspected.integrity.summary, style = MaterialTheme.typography.titleMedium)
                    }
                    inspected.integrity.checks.forEach { chk ->
                        Text("✓ $chk", style = MaterialTheme.typography.bodySmall)
                    }
                    inspected.integrity.warnings.forEach { warn ->
                        Text("! $warn", style = MaterialTheme.typography.bodySmall, color = LaserError)
                    }
                }
            }

            // Checksums (MD5 / SHA-1 / SHA-256) Verification Card
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Cryptographic Checksums", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Verify MD5, SHA-1, and SHA-256 hashes of the disc image file.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = onComputeChecksums,
                            enabled = !isComputingChecksums,
                            modifier = Modifier.testTag("compute_checksums_button")
                        ) {
                            Text(if (isComputingChecksums) "Hashing..." else "Compute")
                        }
                    }

                    if (isComputingChecksums) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    checksumResult?.let { hash ->
                        ChecksumRow("MD5", hash.md5) { clipboard.setText(AnnotatedString(hash.md5)) }
                        ChecksumRow("SHA-1", hash.sha1) { clipboard.setText(AnnotatedString(hash.sha1)) }
                        ChecksumRow("SHA-256", hash.sha256) { clipboard.setText(AnnotatedString(hash.sha256)) }
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PropertyRow("Image Filename", inspected.filename)
                    PropertyRow("Image Format", inspected.imageFormat)
                    PropertyRow("Filesystem Type", inspected.filesystemSummary)
                    PropertyRow("ISO 9660 Level", inspected.iso9660Level ?: "Not present")
                    PropertyRow("Joliet Extension", if (inspected.hasJoliet) "Present (UCS-2BE)" else "No")
                    PropertyRow("Rock Ridge Extension", if (inspected.hasRockRidge) "Present (SUSP/RRIP)" else "No")
                    PropertyRow("UDF Revision", inspected.udfRevision ?: "Not present")
                    PropertyRow("Volume Label", inspected.volumeLabel)
                    PropertyRow("Total Image Size", "${CapacityCalculator.formatBytes(inspected.totalImageBytes)} (${inspected.totalImageBytes} B)")
                    PropertyRow("Sector Count", "${inspected.sectorCount}")
                    PropertyRow("Sector Size", "${inspected.sectorSize} bytes")
                    PropertyRow("File Count", "${inspected.fileCount}")
                    PropertyRow("Directory Count", "${inspected.directoryCount}")
                    PropertyRow("Creation Timestamp", inspected.creationTimestamp)
                    PropertyRow("Disc Capacity Profile", inspected.discCapacityProfile)
                    PropertyRow("Bootable Status", if (inspected.isBootable) inspected.bootDetails ?: "El Torito Bootable" else "Non-bootable")
                    if (inspected.systemId.isNotBlank()) PropertyRow("System Identifier", inspected.systemId)
                    if (inspected.publisherId.isNotBlank()) PropertyRow("Publisher Identifier", inspected.publisherId)
                    if (inspected.applicationId.isNotBlank()) PropertyRow("Application Identifier", inspected.applicationId)
                }
            }
        }
    }
}

@Composable
private fun ChecksumRow(label: String, value: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy $label checksum", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.42f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.58f))
    }
}
