package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.*
import com.example.model.*
import com.example.storage.AppSettings
import com.example.storage.ProjectStorageRepository
import com.example.storage.SafDocumentHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "DiscForgeViewModel"

enum class AppDestination(val route: String, val label: String) {
    DASHBOARD("dashboard", "Dashboard"),
    AUTHOR("author", "Author ISO"),
    EXPLORER("explorer", "Explorer"),
    TEMPLATES("templates", "Templates"),
    CAPACITY("capacity", "Capacity"),
    PROPERTIES("properties", "Properties"),
    SETTINGS("settings", "Settings"),
    ABOUT("about", "About")
}

data class DiscProjectUiState(
    val projectId: String = UUID.randomUUID().toString(),
    val projectName: String = "Untitled Optical Disc",
    val activeTemplate: DiscTemplateSpec? = null,
    val rootFolder: DiscFolder = DiscFolder(id = "root", name = "ROOT", parentId = null),
    val currentFolderId: String = "root",
    val fsConfig: FileSystemConfig = FileSystemConfig(),
    val capacityConfig: DiscCapacityConfig = DiscCapacityConfig(),
    val metadata: DiscMetadata = DiscMetadata(),
    val bootConfig: BootConfig = BootConfig(),
    val sortField: DiscSortField = DiscSortField.NAME,
    val sortAscending: Boolean = true,
    val searchQuery: String = "",
    val preserveLegacyVcdFiles: Boolean = true,
    val cueSheetText: String = "",
    val cueManuallyEdited: Boolean = false,
    val statusBanner: String? = null
) {
    val currentFolder: DiscFolder by lazy {
        DiscTreeManager.findFolder(rootFolder, currentFolderId) ?: rootFolder
    }

    val breadcrumbs: List<DiscFolder> by lazy {
        DiscTreeManager.getBreadcrumbs(rootFolder, currentFolderId)
    }

    val displayedEntries: List<DiscEntry> by lazy {
        if (capacityConfig.sectorMode == SectorMode.AUDIO_2352) {
            currentFolder.children
        } else {
            DiscTreeManager.sortEntries(currentFolder.children, sortField, sortAscending)
        }
    }

    val searchResults: List<Pair<DiscEntry, String>> by lazy {
        if (searchQuery.isBlank()) emptyList() else DiscTreeManager.searchEntries(rootFolder, searchQuery)
    }

    val capacityStats: DiscCapacityStats by lazy {
        CapacityCalculator.calculate(rootFolder, fsConfig, capacityConfig, bootConfig)
    }

    val validationIssues: List<FilenameValidationIssue> by lazy {
        if (capacityConfig.sectorMode == SectorMode.AUDIO_2352) emptyList()
        else FilenameValidator.validateTree(rootFolder, fsConfig)
    }

    val vcdComplianceNote: String? by lazy {
        if (activeTemplate?.id == DiscTemplateId.VCD_2_0) {
            VcdAuthoringEngine.evaluateVcdCompliance(rootFolder, fsConfig)
        } else activeTemplate?.complianceNote
    }

    val supportedFormatSpec: DiscSupportedFormatSpec? by lazy {
        DiscFormatRules.formatSpecForTemplate(activeTemplate?.id)
    }
}

class DiscForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val storageRepo = ProjectStorageRepository(appContext)
    private val streamResolver = ContentStreamResolver(appContext)
    private val writerEngine = DiscImageWriterEngine(streamResolver)
    private val imageReader = IsoImageReader()

    private val _projectState = MutableStateFlow(DiscProjectUiState())
    val projectState: StateFlow<DiscProjectUiState> = _projectState.asStateFlow()

    val settings: StateFlow<AppSettings> = storageRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val recentProjects: StateFlow<List<RecentProjectRecord>> = storageRepo.recentProjectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _buildProgress = MutableStateFlow<ImageCreationProgress?>(null)
    val buildProgress: StateFlow<ImageCreationProgress?> = _buildProgress.asStateFlow()
    private var activeBuildJob: Job? = null

    private val _inspectedImage = MutableStateFlow<ImageInspectionResult?>(null)
    val inspectedImage: StateFlow<ImageInspectionResult?> = _inspectedImage.asStateFlow()

    private val _explorerStatus = MutableStateFlow<String?>(null)
    val explorerStatus: StateFlow<String?> = _explorerStatus.asStateFlow()

    private val _isInspecting = MutableStateFlow(false)
    val isInspecting: StateFlow<Boolean> = _isInspecting.asStateFlow()

    private val _extractionProgress = MutableStateFlow<String?>(null)
    val extractionProgress: StateFlow<String?> = _extractionProgress.asStateFlow()

    private val _checksumResult = MutableStateFlow<ImageChecksumResult?>(null)
    val checksumResult: StateFlow<ImageChecksumResult?> = _checksumResult.asStateFlow()

    private val _isComputingChecksums = MutableStateFlow(false)
    val isComputingChecksums: StateFlow<Boolean> = _isComputingChecksums.asStateFlow()

    private val _processingMessage = MutableStateFlow<String?>(null)
    val processingMessage: StateFlow<String?> = _processingMessage.asStateFlow()

    private var activeSectorSource: RandomAccessSectorSource? = null

    fun createNewBlankProject() {
        val currentSettings = settings.value
        val preset = currentSettings.defaultFileSystemPreset
        val media = currentSettings.defaultMediaPreset
        _projectState.value = DiscProjectUiState(
            projectName = "New Disc Project",
            fsConfig = FileSystemConfig(
                preset = preset,
                includeJoliet = preset.hasJoliet,
                includeUdf = preset.hasUdf,
                udfRevision = preset.defaultUdfRevision
            ),
            capacityConfig = DiscCapacityConfig(
                mediaPreset = media,
                totalSectors = media.defaultSectors,
                sectorMode = media.defaultSectorMode
            ),
            preserveLegacyVcdFiles = currentSettings.preserveLegacyVcdFiles,
            statusBanner = "Created blank disc project"
        )
    }

    fun applyTemplate(template: DiscTemplateSpec) {
        val preserveLegacy = _projectState.value.preserveLegacyVcdFiles
        val root = TemplateRepository.instantiateTemplateRoot(
            context = appContext,
            templateId = template.id,
            volumeLabel = template.defaultVolumeLabel,
            preserveLegacyAutorun = preserveLegacy
        )
        val initialCue = buildDefaultCueForState(
            root = root,
            fsConfig = template.defaultFileSystem,
            capacityConfig = template.defaultCapacity,
            volumeLabel = template.defaultVolumeLabel,
            publisherId = _projectState.value.metadata.publisherId
        )
        _projectState.update {
            it.copy(
                projectId = UUID.randomUUID().toString(),
                projectName = template.title,
                activeTemplate = template,
                rootFolder = root,
                currentFolderId = "root",
                fsConfig = template.defaultFileSystem,
                capacityConfig = template.defaultCapacity,
                metadata = it.metadata.copy(volumeLabel = template.defaultVolumeLabel),
                bootConfig = if (template.id in setOf(
                        DiscTemplateId.BOOTABLE_DVD,
                        DiscTemplateId.BOOTABLE_DATA_CD,
                        DiscTemplateId.BOOTABLE_DATA_DVD
                    )
                ) it.bootConfig.copy(enabled = true) else BootConfig(),
                cueSheetText = initialCue,
                cueManuallyEdited = false,
                statusBanner = "Loaded template: ${template.title}"
            )
        }
    }

    fun togglePreserveLegacyVcdFiles(preserve: Boolean) {
        _projectState.update { state ->
            val updatedRoot = if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                VcdAuthoringEngine.loadVcdTemplateTree(appContext, state.metadata.volumeLabel, preserve)
            } else state.rootFolder
            state.copy(preserveLegacyVcdFiles = preserve, rootFolder = updatedRoot)
        }
    }

    fun updateProjectName(name: String) {
        _projectState.update { it.copy(projectName = name) }
    }

    fun updateMetadata(transform: (DiscMetadata) -> DiscMetadata) {
        _projectState.update { state ->
            val updatedMeta = transform(state.metadata)
            val updatedRoot = if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                VcdAuthoringEngine.regenerateVcdControlFiles(state.rootFolder, updatedMeta.volumeLabel)
            } else state.rootFolder
            state.copy(metadata = updatedMeta).withSyncedCue(updatedRoot)
        }
    }

    fun updateFileSystemConfig(transform: (FileSystemConfig) -> FileSystemConfig) {
        _projectState.update { state ->
            val updatedFs = transform(state.fsConfig)
            val updatedCap = state.capacityConfig.copy(sectorMode = updatedFs.sectorMode)
            val next = state.copy(fsConfig = updatedFs, capacityConfig = updatedCap)
            if (updatedFs.outputFormat == OutputImageFormat.BIN_CUE && (!state.cueManuallyEdited || state.cueSheetText.isBlank())) {
                next.copy(
                    cueSheetText = buildDefaultCueForState(
                        next.rootFolder,
                        updatedFs,
                        updatedCap,
                        next.metadata.volumeLabel,
                        next.metadata.publisherId
                    )
                )
            } else next
        }
    }

    fun updateCapacityConfig(transform: (DiscCapacityConfig) -> DiscCapacityConfig) {
        _projectState.update { state ->
            val updatedCap = transform(state.capacityConfig)
            val updatedFs = state.fsConfig.copy(sectorMode = updatedCap.sectorMode)
            val next = state.copy(capacityConfig = updatedCap, fsConfig = updatedFs)
            if (updatedFs.outputFormat == OutputImageFormat.BIN_CUE && (!state.cueManuallyEdited || state.cueSheetText.isBlank())) {
                next.copy(
                    cueSheetText = buildDefaultCueForState(
                        next.rootFolder,
                        updatedFs,
                        updatedCap,
                        next.metadata.volumeLabel,
                        next.metadata.publisherId
                    )
                )
            } else next
        }
    }

    fun applyCapacityWithFeedback(newConfig: DiscCapacityConfig, volumeLabel: String) {
        _projectState.update { state ->
            val updatedMeta = state.metadata.copy(volumeLabel = volumeLabel)
            val updatedRoot = if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                VcdAuthoringEngine.regenerateVcdControlFiles(state.rootFolder, updatedMeta.volumeLabel)
            } else state.rootFolder
            state.copy(
                metadata = updatedMeta,
                rootFolder = updatedRoot,
                capacityConfig = newConfig,
                fsConfig = state.fsConfig.copy(sectorMode = newConfig.sectorMode),
                statusBanner = "Applied ${newConfig.mediaPreset.displayName}: ${CapacityCalculator.formatBytes(newConfig.totalUserCapacityBytes)} (${newConfig.totalSectors} sectors)"
            )
        }
    }

    fun updateBootConfig(transform: (BootConfig) -> BootConfig) {
        _projectState.update { it.copy(bootConfig = transform(it.bootConfig)) }
    }

    fun setBootImageUri(uri: Uri) {
        viewModelScope.launch {
            _processingMessage.value = "Processing..... Inspecting boot image..."
            try {
                val (docFile, inferred) = withContext(Dispatchers.IO) {
                    runCatching {
                        appContext.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    val doc = SafDocumentHelper.resolveDocumentFile(appContext, uri, "boot")
                    val header = ByteArray(512)
                    var readBytes = 0
                    runCatching {
                        appContext.contentResolver.openInputStream(uri)?.use { ins ->
                            while (readBytes < 512) {
                                val n = ins.read(header, readBytes, 512 - readBytes)
                                if (n <= 0) break
                                readBytes += n
                            }
                        }
                    }
                    doc to inferBootDefaults(doc.name, doc.source.sizeBytes, header, readBytes)
                }

                _projectState.update {
                    it.copy(
                        bootConfig = it.bootConfig.copy(
                            enabled = true,
                            bootImageName = docFile.name,
                            bootImageSource = docFile.source,
                            bootImageSize = docFile.source.sizeBytes,
                            emulationType = inferred.emulationType,
                            platform = inferred.platform,
                            loadSegment = inferred.loadSegment,
                            sectorsToLoad = inferred.sectorsToLoad,
                            patchBootInfoTable = inferred.patchBootInfoTable
                        ),
                        statusBanner = "Attached boot image: ${docFile.name} (${inferred.emulationType.label})"
                    )
                }
            } finally {
                _processingMessage.value = null
            }
        }
    }

    fun setSecondaryEfiBootImageUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val docFile = withContext(Dispatchers.IO) {
                SafDocumentHelper.resolveDocumentFile(appContext, uri, "efi_boot")
            }
            _projectState.update {
                it.copy(
                    bootConfig = it.bootConfig.copy(
                        enabled = true,
                        secondaryEfiSource = docFile.source,
                        secondaryEfiName = docFile.name,
                        secondaryEfiSize = docFile.source.sizeBytes
                    ),
                    statusBanner = "Attached secondary UEFI boot image: ${docFile.name}"
                )
            }
        }
    }

    fun clearSecondaryEfiBootImage() {
        _projectState.update {
            it.copy(
                bootConfig = it.bootConfig.copy(
                    secondaryEfiSource = null,
                    secondaryEfiName = "",
                    secondaryEfiSize = 0L
                )
            )
        }
    }

    private data class InferredBootSettings(
        val platform: BootPlatform,
        val emulationType: BootEmulationType,
        val loadSegment: Int,
        val sectorsToLoad: Int,
        val patchBootInfoTable: Boolean
    )

    private fun inferBootDefaults(
        filename: String,
        sizeBytes: Long,
        header: ByteArray,
        headerLen: Int
    ): InferredBootSettings {
        val lower = filename.lowercase()
        val hasBootSig = headerLen >= 512 && (header[510].toInt() and 0xFF) == 0x55 && (header[511].toInt() and 0xFF) == 0xAA
        val bytesPerSec = if (hasBootSig) BinaryPrimitives.getU16LE(header, 11) else 0
        val tot16 = if (hasBootSig) BinaryPrimitives.getU16LE(header, 19) else 0
        val tot32 = if (hasBootSig) BinaryPrimitives.getU32LE(header, 32) else 0L
        val fatSectors = if (tot16 > 0) tot16.toLong() else tot32

        val isEfiHint = lower.contains("efisys") || lower.contains("efiboot") || lower.endsWith(".efi")
        if (isEfiHint) {
            val efiSecs = ((sizeBytes + 511L) / 512L).let { if (it in 1L..65535L) it.toInt() else 0 }
            return InferredBootSettings(
                platform = BootPlatform.EFI,
                emulationType = BootEmulationType.NO_EMULATION,
                loadSegment = 0,
                sectorsToLoad = efiSecs,
                patchBootInfoTable = false
            )
        }

        if (hasBootSig && bytesPerSec == 512) {
            when {
                fatSectors == 2400L || sizeBytes == 1_228_800L -> return InferredBootSettings(
                    BootPlatform.X86_BIOS, BootEmulationType.FLOPPY_1_20, 0x07C0, 1, false
                )
                fatSectors == 2880L || sizeBytes == 1_474_560L -> return InferredBootSettings(
                    BootPlatform.X86_BIOS, BootEmulationType.FLOPPY_1_44, 0x07C0, 1, false
                )
                fatSectors == 5760L || sizeBytes == 2_949_120L -> return InferredBootSettings(
                    BootPlatform.X86_BIOS, BootEmulationType.FLOPPY_2_88, 0x07C0, 1, false
                )
            }
        }

        val isIsolinuxOrGrub = lower.contains("isolinux") ||
            lower.contains("syslinux") ||
            lower.contains("eltorito") ||
            lower.contains("cdboot")
        if (isIsolinuxOrGrub) {
            return InferredBootSettings(
                platform = BootPlatform.X86_BIOS,
                emulationType = BootEmulationType.NO_EMULATION,
                loadSegment = 0x07C0,
                sectorsToLoad = 4,
                patchBootInfoTable = true
            )
        }

        val allSectors = ((sizeBytes + 511L) / 512L).coerceIn(1L, 65535L).toInt()
        return InferredBootSettings(
            platform = BootPlatform.X86_BIOS,
            emulationType = BootEmulationType.NO_EMULATION,
            loadSegment = 0x07C0,
            sectorsToLoad = allSectors,
            patchBootInfoTable = false
        )
    }

    fun navigateToFolder(folderId: String) {
        _projectState.update { it.copy(currentFolderId = folderId) }
    }

    fun setSort(field: DiscSortField) {
        _projectState.update { state ->
            val asc = if (state.sortField == field) !state.sortAscending else true
            state.copy(sortField = field, sortAscending = asc)
        }
    }

    fun setSearchQuery(query: String) {
        _projectState.update { it.copy(searchQuery = query) }
    }

    fun addFilesFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _processingMessage.value = "Processing..... Adding ${uris.size} file(s)..."
            try {
                val targetId = _projectState.value.currentFolderId
                val files = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        runCatching {
                            appContext.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        SafDocumentHelper.resolveDocumentFile(appContext, uri, targetId)
                    }
                }
                _projectState.update { state ->
                    var newRoot = DiscTreeManager.addEntriesToFolder(state.rootFolder, targetId, files)
                    if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                        newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
                    }
                    state.withSyncedCue(newRoot, "Added ${files.size} file(s)")
                }
            } finally {
                _processingMessage.value = null
            }
        }
    }

    fun importFolderFromTreeUri(treeUri: Uri) {
        viewModelScope.launch {
            val targetId = _projectState.value.currentFolderId
            try {
                val imported = SafDocumentHelper.importDocumentTree(appContext, treeUri, targetId)
                _projectState.update { state ->
                    var newRoot = DiscTreeManager.addEntriesToFolder(state.rootFolder, targetId, listOf(imported))
                    if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                        newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
                    }
                    state.copy(rootFolder = newRoot, statusBanner = "Imported folder '${imported.name}'")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Folder import failed", e)
                _projectState.update { it.copy(statusBanner = "Folder import failed: ${e.localizedMessage}") }
            }
        }
    }

    fun createNewFolder(name: String) {
        _projectState.update { state ->
            val newRoot = DiscTreeManager.createSubfolder(state.rootFolder, state.currentFolderId, name)
            state.copy(rootFolder = newRoot)
        }
    }

    fun removeEntry(entryId: String) {
        _projectState.update { state ->
            var newRoot = DiscTreeManager.removeEntry(state.rootFolder, entryId)
            if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
            }
            state.withSyncedCue(newRoot)
        }
    }

    fun renameEntry(entryId: String, newName: String) {
        _projectState.update { state ->
            var newRoot = DiscTreeManager.renameEntry(state.rootFolder, entryId, newName)
            if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
            }
            state.withSyncedCue(newRoot)
        }
    }

    fun moveEntry(entryId: String, destinationFolderId: String) {
        _projectState.update { state ->
            var newRoot = DiscTreeManager.moveEntry(state.rootFolder, entryId, destinationFolderId)
            if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
            }
            state.withSyncedCue(newRoot)
        }
    }

    fun moveEntryOrder(entryId: String, delta: Int) {
        _projectState.update { state ->
            val newRoot = DiscTreeManager.moveEntryOrder(state.rootFolder, state.currentFolderId, entryId, delta)
            state.withSyncedCue(newRoot)
        }
    }

    fun updateCueSheetText(text: String) {
        _projectState.update { it.copy(cueSheetText = text, cueManuallyEdited = true) }
    }

    fun regenerateCueSheetFromTracks() {
        _projectState.update { state ->
            val generated = buildDefaultCueForState(
                root = state.rootFolder,
                fsConfig = state.fsConfig,
                capacityConfig = state.capacityConfig,
                volumeLabel = state.metadata.volumeLabel,
                publisherId = state.metadata.publisherId
            )
            state.copy(
                cueSheetText = generated,
                cueManuallyEdited = false,
                statusBanner = "CUE sheet synced from current project tracks"
            )
        }
    }

    fun loadCueFileFromUri(uri: Uri) {
        viewModelScope.launch {
            _processingMessage.value = "Processing..... Reading .CUE file..."
            try {
                val cueContent = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { ins ->
                        ins.bufferedReader().readText()
                    } ?: throw IllegalStateException("Cannot open .CUE file")
                }
                _projectState.update {
                    it.copy(
                        cueSheetText = cueContent,
                        cueManuallyEdited = true,
                        fsConfig = it.fsConfig.copy(outputFormat = OutputImageFormat.BIN_CUE),
                        statusBanner = "Loaded .CUE sheet (${cueContent.lines().size} lines)"
                    )
                }
            } catch (e: Exception) {
                _projectState.update { it.copy(statusBanner = "Failed to load .CUE: ${e.localizedMessage}") }
            } finally {
                _processingMessage.value = null
            }
        }
    }

    fun saveCueFileToUri(uri: Uri) {
        val text = _projectState.value.cueSheetText.ifBlank {
            val s = _projectState.value
            buildDefaultCueForState(s.rootFolder, s.fsConfig, s.capacityConfig, s.metadata.volumeLabel, s.metadata.publisherId)
        }
        viewModelScope.launch {
            _processingMessage.value = "Processing..... Saving .CUE file..."
            try {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(text.toByteArray(java.nio.charset.StandardCharsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Cannot write .CUE file")
                }
                _projectState.update { it.copy(statusBanner = "Saved .CUE sheet successfully") }
            } catch (e: Exception) {
                _projectState.update { it.copy(statusBanner = "Failed to save .CUE: ${e.localizedMessage}") }
            } finally {
                _processingMessage.value = null
            }
        }
    }

    fun convertAudioFileToWav(entry: DiscFile, outputUri: Uri) {
        viewModelScope.launch {
            _processingMessage.value = "Processing..... Converting '${entry.name}' to 16-bit 44.1 kHz WAV..."
            try {
                val wavBytes = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(outputUri, "wt")?.use { out ->
                        AudioCdEngine.convertSourceToWav16Bit(
                            streamResolver = streamResolver,
                            source = entry.source,
                            filename = entry.name,
                            outputStream = out
                        )
                    } ?: throw IllegalStateException("Cannot open output WAV destination")
                }
                _projectState.update {
                    it.copy(
                        statusBanner = "Converted '${entry.name}' to 16-bit WAV (${CapacityCalculator.formatBytes(wavBytes)})"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Audio conversion to WAV failed", e)
                SafDocumentHelper.deleteDocumentSilently(appContext, outputUri)
                _projectState.update {
                    it.copy(statusBanner = "WAV conversion failed: ${e.localizedMessage}")
                }
            } finally {
                _processingMessage.value = null
            }
        }
    }

    fun autoFixFilenameIssue(issue: FilenameValidationIssue) {
        renameEntry(issue.entryId, issue.suggestedName)
    }

    fun startImageCreation(outputUri: Uri, cueUri: Uri? = null, binDisplayName: String = "disc_image.bin") {
        val state = _projectState.value
        activeBuildJob?.cancel()
        activeBuildJob = viewModelScope.launch {
            var succeeded = false
            try {
                val outStream = appContext.contentResolver.openOutputStream(outputUri, "wt")
                    ?: throw IllegalStateException("Cannot open destination URI for writing")
                val cueStream = cueUri?.let { appContext.contentResolver.openOutputStream(it, "wt") }

                outStream.use { os ->
                    cueStream.use { cs ->
                        writerEngine.writeImage(
                            root = state.rootFolder,
                            fsConfig = state.fsConfig,
                            capacityConfig = state.capacityConfig,
                            metadata = state.metadata,
                            bootConfig = state.bootConfig,
                            outputStream = os,
                            cueOutputStream = cs,
                            binFilenameForCue = binDisplayName,
                            customCueSheetText = state.cueSheetText.takeIf { it.isNotBlank() && state.cueManuallyEdited }
                        ).collect { progress ->
                            _buildProgress.value = progress
                            if (progress.isCompleted) {
                                succeeded = true
                            }
                        }
                    }
                }

                if (succeeded) {
                    if (settings.value.verifyAfterWrite && cueUri == null) {
                        _buildProgress.value = _buildProgress.value?.copy(
                            currentOperation = "Verifying written ISO structure..."
                        )
                        try {
                            val verified = imageReader.openSafUri(appContext, outputUri).use { src ->
                                imageReader.inspectImage(src, binDisplayName, outputUri.toString())
                            }
                            _buildProgress.value = _buildProgress.value?.copy(
                                currentOperation = if (verified.integrity.isValid) {
                                    "Completed & Verified: ${verified.fileCount} file(s), ${verified.sectorCount} sectors (${verified.filesystemSummary})"
                                } else {
                                    "Image written with verification notice: ${verified.integrity.summary}"
                                }
                            )
                        } catch (verifyEx: Exception) {
                            Log.w(TAG, "Post-write verification skipped", verifyEx)
                        }
                    }

                    val stats = state.capacityStats
                    storageRepo.saveRecentProject(
                        RecentProjectRecord(
                            id = state.projectId,
                            projectName = state.projectName,
                            volumeLabel = state.metadata.volumeLabel,
                            filesystemSummary = state.fsConfig.summaryLabel(),
                            mediaPresetName = state.capacityConfig.mediaPreset.displayName,
                            templateName = state.activeTemplate?.title,
                            fileCount = stats.fileCount,
                            usedBytes = stats.usedDataBytes,
                            updatedAtMillis = System.currentTimeMillis(),
                            lastOutputUri = outputUri.toString()
                        )
                    )
                }
            } catch (e: CancellationException) {
                SafDocumentHelper.deleteDocumentSilently(appContext, outputUri)
                if (cueUri != null) SafDocumentHelper.deleteDocumentSilently(appContext, cueUri)
                _buildProgress.value = ImageCreationProgress(
                    currentOperation = "Build cancelled. Incomplete output removed.",
                    bytesWritten = 0L,
                    totalBytes = 0L,
                    currentFilename = "",
                    sectorsWritten = 0L,
                    totalSectors = 0L,
                    isCancelled = true
                )
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                SafDocumentHelper.deleteDocumentSilently(appContext, outputUri)
                if (cueUri != null) SafDocumentHelper.deleteDocumentSilently(appContext, cueUri)
                _buildProgress.value = ImageCreationProgress(
                    currentOperation = "Image generation failed",
                    bytesWritten = 0L,
                    totalBytes = 0L,
                    currentFilename = "",
                    sectorsWritten = 0L,
                    totalSectors = 0L,
                    errorMessage = e.localizedMessage ?: "Write error or insufficient storage."
                )
            }
        }
    }

    fun cancelImageBuild() {
        activeBuildJob?.cancel()
    }

    fun dismissBuildProgress() {
        if (activeBuildJob?.isActive != true) {
            _buildProgress.value = null
        }
    }

    fun openAndInspectIso(uri: Uri) {
        viewModelScope.launch {
            _isInspecting.value = true
            _processingMessage.value = "Processing..... Reading disc descriptors..."
            _explorerStatus.value = null
            _checksumResult.value = null
            try {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                activeSectorSource?.close()
                val name = withContext(Dispatchers.IO) {
                    SafDocumentHelper.resolveDocumentFile(appContext, uri, "root").name
                }
                val source = withContext(Dispatchers.IO) {
                    imageReader.openSafUri(appContext, uri)
                }
                activeSectorSource = source
                val result = imageReader.inspectImage(source, name, uri.toString())
                _inspectedImage.value = result
                _explorerStatus.value = result.integrity.summary
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open ISO", e)
                _explorerStatus.value = "Failed to open image: ${e.localizedMessage}"
            } finally {
                _isInspecting.value = false
                _processingMessage.value = null
            }
        }
    }

    fun computeOpenedImageChecksums() {
        val inspected = _inspectedImage.value ?: return
        if (_isComputingChecksums.value || inspected.uriString.isBlank()) return
        viewModelScope.launch {
            _isComputingChecksums.value = true
            try {
                val res = imageReader.computeChecksums(appContext, Uri.parse(inspected.uriString))
                _checksumResult.value = res
            } catch (e: Exception) {
                Log.e(TAG, "Checksum computation failed", e)
                _projectState.update { it.copy(statusBanner = "Checksum failed: ${e.localizedMessage}") }
            } finally {
                _isComputingChecksums.value = false
            }
        }
    }

    fun importOpenedIsoToWorkspace(onComplete: () -> Unit = {}) {
        val inspected = _inspectedImage.value ?: return
        if (inspected.uriString.isBlank()) {
            _explorerStatus.value = "Cannot open image in Author: missing source URI."
            return
        }

        viewModelScope.launch {
            _processingMessage.value = "Processing..... Loading ${inspected.fileCount} files (zero-copy)..."
            try {
                val newState = withContext(Dispatchers.Default) {
                    val folderMap = linkedMapOf<String, DiscFolder>()
                    val subDirPathsByParent = linkedMapOf<String, MutableList<String>>()
                    val filesByParent = linkedMapOf<String, MutableList<DiscEntry>>()
                    subDirPathsByParent[""] = mutableListOf()
                    filesByParent[""] = mutableListOf()

                    fun ensureDir(path: String): String {
                        val clean = path.trim('/')
                        if (clean.isEmpty()) return ""
                        if (folderMap.containsKey(clean)) return clean
                        val parent = clean.substringBeforeLast('/', "")
                        if (parent.isNotEmpty()) ensureDir(parent)
                        val name = clean.substringAfterLast('/')
                        val id = "iso_dir_$clean"
                        folderMap[clean] = DiscFolder(
                            id = id,
                            name = name,
                            parentId = if (parent.isEmpty()) "root" else "iso_dir_$parent"
                        )
                        subDirPathsByParent.getOrPut(parent) { mutableListOf() }.add(clean)
                        subDirPathsByParent.getOrPut(clean) { mutableListOf() }
                        filesByParent.getOrPut(clean) { mutableListOf() }
                        return clean
                    }

                    for ((idx, entry) in inspected.entries.withIndex()) {
                        val cleanPath = entry.path.trim('/')
                        if (cleanPath.isEmpty()) continue
                        if (entry.isDirectory) {
                            ensureDir(cleanPath)
                        } else {
                            val parentPath = cleanPath.substringBeforeLast('/', "")
                            if (parentPath.isNotEmpty()) ensureDir(parentPath)
                            val parentId = if (parentPath.isEmpty()) "root" else "iso_dir_$parentPath"
                            val contentSource: FileContentSource = if (entry.inlineData != null) {
                                FileContentSource.InMemoryBytes(entry.inlineData)
                            } else {
                                FileContentSource.IsoExtentSlice(
                                    uriString = inspected.uriString,
                                    extentLba = entry.extentLba,
                                    sizeBytes = entry.sizeBytes,
                                    displayName = entry.name
                                )
                            }
                            val file = DiscFile(
                                id = "iso_file_$idx",
                                name = entry.name,
                                parentId = parentId,
                                source = contentSource
                            )
                            filesByParent.getOrPut(parentPath) { mutableListOf() }.add(file)
                        }
                    }

                    fun assemble(path: String): DiscFolder {
                        val folder = if (path.isEmpty()) {
                            DiscFolder(id = "root", name = "ROOT", parentId = null)
                        } else {
                            folderMap.getValue(path)
                        }
                        val subPaths = subDirPathsByParent[path].orEmpty()
                        val subFolders = subPaths.map { assemble(it) }
                        val files = filesByParent[path].orEmpty()
                        return folder.copy(children = subFolders + files)
                    }

                    val hasIso = inspected.iso9660Level != null
                    val hasUdf = inspected.udfRevision != null
                    val preset = when {
                        hasIso && inspected.hasJoliet && hasUdf -> FileSystemPreset.ISO_9660_JOLIET_UDF
                        hasIso && hasUdf -> FileSystemPreset.ISO_9660_UDF
                        hasUdf -> FileSystemPreset.UDF_ONLY
                        hasIso && inspected.hasJoliet -> FileSystemPreset.ISO_9660_JOLIET
                        else -> FileSystemPreset.ISO_9660
                    }
                    val udfRev = UdfRevision.entries.firstOrNull { it.label == inspected.udfRevision } ?: UdfRevision.REV_1_02
                    val isoLevel = if (inspected.iso9660Level?.contains("Level 1") == true) Iso9660Level.LEVEL_1 else Iso9660Level.LEVEL_2

                    val assembledRoot = assemble("")
                    val totalPayload = DiscTreeManager.computeFolderSize(assembledRoot)
                    val mediaPreset = when {
                        totalPayload > DiscMediaPreset.DVD_9.defaultSectors * 2048L -> DiscMediaPreset.BLURAY_25
                        totalPayload > DiscMediaPreset.DVD_5.defaultSectors * 2048L -> DiscMediaPreset.DVD_9
                        totalPayload > DiscMediaPreset.CD_R_700.defaultSectors * 2048L -> DiscMediaPreset.DVD_5
                        else -> DiscMediaPreset.CD_R_700
                    }

                    val outputFormat = if (inspected.sectorSize == 2352) OutputImageFormat.BIN_CUE else OutputImageFormat.ISO
                    val sectorMode = if (inspected.sectorSize == 2352) SectorMode.MODE_2_FORM_1_2048 else SectorMode.MODE_1_2048

                    val primaryBoot = inspected.bootEntries.firstOrNull()
                    val secondaryEfi = inspected.bootEntries.drop(1).firstOrNull { it.platform == BootPlatform.EFI }
                    val importedBootConfig = if (inspected.isBootable && primaryBoot != null) {
                        val matchingEntry = inspected.entries.firstOrNull { !it.isDirectory && it.extentLba == primaryBoot.bootImageLba }
                        val bootName = matchingEntry?.name ?: "el_torito_boot.img"
                        val bootSize = matchingEntry?.sizeBytes ?: primaryBoot.estimatedSizeBytes
                        val bootSrc = FileContentSource.IsoExtentSlice(
                            uriString = inspected.uriString,
                            extentLba = primaryBoot.bootImageLba,
                            sizeBytes = bootSize,
                            displayName = bootName
                        )
                        val efiMatching = secondaryEfi?.let { e ->
                            inspected.entries.firstOrNull { !it.isDirectory && it.extentLba == e.bootImageLba }
                        }
                        val efiName = efiMatching?.name ?: "uefi_boot.img"
                        val efiSize = efiMatching?.sizeBytes ?: (secondaryEfi?.estimatedSizeBytes ?: 0L)
                        val efiSrc = secondaryEfi?.let { e ->
                            FileContentSource.IsoExtentSlice(
                                uriString = inspected.uriString,
                                extentLba = e.bootImageLba,
                                sizeBytes = efiSize,
                                displayName = efiName
                            )
                        }
                        BootConfig(
                            enabled = true,
                            bootImageName = bootName,
                            bootImageSource = bootSrc,
                            bootImageSize = bootSize,
                            emulationType = primaryBoot.emulationType,
                            platform = primaryBoot.platform,
                            loadSegment = primaryBoot.loadSegment,
                            sectorsToLoad = primaryBoot.sectorCount.coerceAtLeast(1),
                            patchBootInfoTable = primaryBoot.hasBootInfoTable,
                            secondaryEfiSource = efiSrc,
                            secondaryEfiName = if (efiSrc != null) efiName else "",
                            secondaryEfiSize = if (efiSrc != null) efiSize else 0L
                        )
                    } else {
                        BootConfig()
                    }

                    val bootStatusNote = if (importedBootConfig.enabled) ", El Torito boot preserved" else ""
                    DiscProjectUiState(
                        projectName = inspected.filename.substringBeforeLast('.').ifBlank { "Imported Disc" },
                        rootFolder = assembledRoot,
                        currentFolderId = "root",
                        fsConfig = FileSystemConfig(
                            preset = preset,
                            isoLevel = isoLevel,
                            includeJoliet = inspected.hasJoliet,
                            includeRockRidge = inspected.hasRockRidge,
                            includeUdf = hasUdf,
                            udfRevision = udfRev,
                            outputFormat = outputFormat,
                            sectorMode = sectorMode
                        ),
                        capacityConfig = DiscCapacityConfig(
                            mediaPreset = mediaPreset,
                            totalSectors = mediaPreset.defaultSectors,
                            sectorMode = sectorMode
                        ),
                        metadata = DiscMetadata(
                            volumeLabel = inspected.volumeLabel.ifBlank { "IMPORTED_DISC" },
                            systemId = inspected.systemId.ifBlank { "ANDROID_DISCFORGE" },
                            publisherId = inspected.publisherId,
                            applicationId = inspected.applicationId.ifBlank { "DISCFORGE_AUTHORING_ENGINE" }
                        ),
                        bootConfig = importedBootConfig,
                        statusBanner = "Loaded '${inspected.filename}' (${inspected.fileCount} files, zero-copy$bootStatusNote)"
                    )
                }

                _projectState.value = newState
                _processingMessage.value = null
                onComplete()
            } catch (e: Exception) {
                Log.e(TAG, "Import to workspace failed", e)
                _processingMessage.value = null
                _explorerStatus.value = "Failed to load image into Author: ${e.localizedMessage}"
            }
        }
    }

    private fun DiscProjectUiState.withSyncedCue(newRoot: DiscFolder, banner: String? = null): DiscProjectUiState {
        val updatedCue = if (!cueManuallyEdited && fsConfig.outputFormat == OutputImageFormat.BIN_CUE) {
            buildDefaultCueForState(newRoot, fsConfig, capacityConfig, metadata.volumeLabel, metadata.publisherId)
        } else cueSheetText
        return copy(
            rootFolder = newRoot,
            cueSheetText = updatedCue,
            statusBanner = banner ?: statusBanner
        )
    }

    private fun buildDefaultCueForState(
        root: DiscFolder,
        fsConfig: FileSystemConfig,
        capacityConfig: DiscCapacityConfig,
        volumeLabel: String,
        publisherId: String
    ): String {
        if (fsConfig.outputFormat != OutputImageFormat.BIN_CUE) return ""
        val binName = volumeLabel.lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifBlank { "disc_image" } + ".bin"
        if (capacityConfig.sectorMode == SectorMode.AUDIO_2352) {
            val tracks = AudioCdEngine.collectOrderedAudioTracks(root)
            return AudioCdEngine.buildAudioCdCueSheet(
                binFilename = binName,
                title = volumeLabel.ifBlank { "Audio CD" },
                performer = publisherId.ifBlank { "DiscForge" },
                trackTitles = tracks.map { it.name },
                trackSectorCounts = tracks.map { AudioCdEngine.estimateAudioCdTrackSectors(it) }
            )
        }
        val mode = when (capacityConfig.sectorMode) {
            SectorMode.MODE_2_FORM_1_2048, SectorMode.MODE_2_FORM_2_2324 -> "MODE2/2352"
            SectorMode.AUDIO_2352 -> "AUDIO"
            SectorMode.MODE_1_2048 -> "MODE1/2352"
        }
        return buildString {
            appendLine("FILE \"$binName\" BINARY")
            appendLine("  TRACK 01 $mode")
            appendLine("    INDEX 01 00:00:00")
        }
    }

    fun clearWorkspace() {
        _projectState.update { state ->
            state.copy(
                rootFolder = DiscFolder(id = "root", name = "ROOT", parentId = null),
                currentFolderId = "root",
                searchQuery = "",
                statusBanner = "Workspace cleared"
            )
        }
    }

    fun extractSingleFile(entry: InspectedDiscEntry, destUri: Uri) {
        val source = activeSectorSource ?: return
        viewModelScope.launch {
            try {
                _extractionProgress.value = "Extracting ${entry.name}..."
                appContext.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                    imageReader.extractEntryToStream(source, entry, out) { done, total ->
                        _extractionProgress.value = "Extracting ${entry.name}: ${CapacityCalculator.formatBytes(done)} / ${CapacityCalculator.formatBytes(total)}"
                    }
                } ?: throw IllegalStateException("Cannot open destination URI")
                _extractionProgress.value = "Extracted '${entry.name}' successfully"
            } catch (e: Exception) {
                Log.e(TAG, "Extraction failed", e)
                SafDocumentHelper.deleteDocumentSilently(appContext, destUri)
                _extractionProgress.value = "Extraction failed: ${e.localizedMessage}"
            }
        }
    }

    fun extractAllToTree(treeUri: Uri, folderPrefix: String? = null) {
        val source = activeSectorSource ?: return
        val inspected = _inspectedImage.value ?: return
        viewModelScope.launch {
            try {
                val targetEntries = inspected.entries.filter { entry ->
                    if (folderPrefix == null) true
                    else entry.path == folderPrefix || entry.path.startsWith("$folderPrefix/")
                }
                val dirs = targetEntries.filter { it.isDirectory }
                val files = targetEntries.filter { !it.isDirectory }

                for (dir in dirs) {
                    val rel = if (folderPrefix != null) dir.path.removePrefix(folderPrefix).trim('/') else dir.path.trim('/')
                    if (rel.isNotEmpty()) {
                        SafDocumentHelper.ensureSubfolderInTree(appContext, treeUri, rel)
                    }
                }

                for ((index, file) in files.withIndex()) {
                    val relPath = if (folderPrefix != null) {
                        file.path.removePrefix(folderPrefix.substringBeforeLast('/')).trim('/')
                    } else {
                        file.path.trim('/')
                    }
                    val parentRel = relPath.substringBeforeLast('/', "")
                    val parentDirUri = SafDocumentHelper.ensureSubfolderInTree(appContext, treeUri, parentRel)
                    val outUri = SafDocumentHelper.createFileInDirectory(appContext, parentDirUri, file.name)
                    _extractionProgress.value = "Extracting (${index + 1}/${files.size}): ${file.name}"
                    appContext.contentResolver.openOutputStream(outUri, "wt")?.use { out ->
                        imageReader.extractEntryToStream(source, file, out)
                    }
                }
                _extractionProgress.value = "Extracted ${files.size} file(s) successfully"
            } catch (e: Exception) {
                Log.e(TAG, "Batch extraction failed", e)
                _extractionProgress.value = "Extraction error: ${e.localizedMessage}"
            }
        }
    }

    fun clearExtractionMessage() {
        _extractionProgress.value = null
    }

    fun clearStatusBanner() {
        _projectState.update { it.copy(statusBanner = null) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            storageRepo.updateSettings(transform)
        }
    }

    fun clearRecentProjects() {
        viewModelScope.launch {
            storageRepo.clearRecentProjects()
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeSectorSource?.close()
    }
}
