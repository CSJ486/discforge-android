package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiAssistantState
import com.example.ai.DiscRecommendation
import com.example.ai.GeminiDiscAssistant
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
    val statusBanner: String? = null
) {
    val currentFolder: DiscFolder
        get() = DiscTreeManager.findFolder(rootFolder, currentFolderId) ?: rootFolder

    val breadcrumbs: List<DiscFolder>
        get() = DiscTreeManager.getBreadcrumbs(rootFolder, currentFolderId)

    val displayedEntries: List<DiscEntry>
        get() = DiscTreeManager.sortEntries(currentFolder.children, sortField, sortAscending)

    val searchResults: List<Pair<DiscEntry, String>>
        get() = if (searchQuery.isBlank()) emptyList() else DiscTreeManager.searchEntries(rootFolder, searchQuery)

    val capacityStats: DiscCapacityStats
        get() = CapacityCalculator.calculate(rootFolder, fsConfig, capacityConfig, bootConfig)

    val validationIssues: List<FilenameValidationIssue>
        get() = FilenameValidator.validateTree(rootFolder, fsConfig)

    val vcdComplianceNote: String?
        get() = if (activeTemplate?.id == DiscTemplateId.VCD_2_0) {
            VcdAuthoringEngine.evaluateVcdCompliance(rootFolder, fsConfig)
        } else activeTemplate?.complianceNote
}

class DiscForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val storageRepo = ProjectStorageRepository(appContext)
    private val streamResolver = ContentStreamResolver(appContext)
    private val writerEngine = DiscImageWriterEngine(streamResolver)
    private val imageReader = IsoImageReader()
    private val geminiAssistant = GeminiDiscAssistant()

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

    private val _aiState = MutableStateFlow<AiAssistantState>(AiAssistantState.Idle)
    val aiState: StateFlow<AiAssistantState> = _aiState.asStateFlow()

    private val _aiRecommendation = MutableStateFlow<DiscRecommendation?>(null)
    val aiRecommendation: StateFlow<DiscRecommendation?> = _aiRecommendation.asStateFlow()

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
            state.copy(metadata = updatedMeta, rootFolder = updatedRoot)
        }
    }

    fun updateFileSystemConfig(transform: (FileSystemConfig) -> FileSystemConfig) {
        _projectState.update { state ->
            val updatedFs = transform(state.fsConfig)
            state.copy(
                fsConfig = updatedFs,
                capacityConfig = state.capacityConfig.copy(sectorMode = updatedFs.sectorMode)
            )
        }
    }

    fun updateCapacityConfig(transform: (DiscCapacityConfig) -> DiscCapacityConfig) {
        _projectState.update { state ->
            val updatedCap = transform(state.capacityConfig)
            state.copy(
                capacityConfig = updatedCap,
                fsConfig = state.fsConfig.copy(sectorMode = updatedCap.sectorMode)
            )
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
        val docFile = SafDocumentHelper.resolveDocumentFile(appContext, uri, "boot")
        _projectState.update {
            it.copy(
                bootConfig = it.bootConfig.copy(
                    enabled = true,
                    bootImageName = docFile.name,
                    bootImageSource = docFile.source,
                    bootImageSize = docFile.source.sizeBytes
                ),
                statusBanner = "Attached boot image: ${docFile.name}"
            )
        }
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
            val targetId = _projectState.value.currentFolderId
            val files = uris.map { SafDocumentHelper.resolveDocumentFile(appContext, it, targetId) }
            _projectState.update { state ->
                var newRoot = DiscTreeManager.addEntriesToFolder(state.rootFolder, targetId, files)
                if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                    newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
                }
                state.copy(rootFolder = newRoot, statusBanner = "Added ${files.size} file(s)")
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
            state.copy(rootFolder = newRoot)
        }
    }

    fun renameEntry(entryId: String, newName: String) {
        _projectState.update { state ->
            var newRoot = DiscTreeManager.renameEntry(state.rootFolder, entryId, newName)
            if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
            }
            state.copy(rootFolder = newRoot)
        }
    }

    fun moveEntry(entryId: String, destinationFolderId: String) {
        _projectState.update { state ->
            var newRoot = DiscTreeManager.moveEntry(state.rootFolder, entryId, destinationFolderId)
            if (state.activeTemplate?.id == DiscTemplateId.VCD_2_0) {
                newRoot = VcdAuthoringEngine.regenerateVcdControlFiles(newRoot, state.metadata.volumeLabel)
            }
            state.copy(rootFolder = newRoot)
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
                            binFilenameForCue = binDisplayName
                        ).collect { progress ->
                            _buildProgress.value = progress
                            if (progress.isCompleted) {
                                succeeded = true
                            }
                        }
                    }
                }

                if (succeeded) {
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
            _explorerStatus.value = null
            try {
                activeSectorSource?.close()
                val name = SafDocumentHelper.resolveDocumentFile(appContext, uri, "root").name
                val source = imageReader.openSafUri(appContext, uri)
                activeSectorSource = source
                val result = imageReader.inspectImage(source, name, uri.toString())
                _inspectedImage.value = result
                _explorerStatus.value = result.integrity.summary
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open ISO", e)
                _explorerStatus.value = "Failed to open image: ${e.localizedMessage}"
            } finally {
                _isInspecting.value = false
            }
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

    // Gemini Disc Assistant functions
    fun askGeminiAssistant(question: String, lowLatency: Boolean = false) {
        if (question.isBlank()) return
        val state = _projectState.value
        val stats = state.capacityStats
        val enrichedPrompt = buildString {
            appendLine("Active DiscForge project context:")
            appendLine("- Name: ${state.projectName}, Volume Label: ${state.metadata.volumeLabel}")
            appendLine("- Filesystem: ${state.fsConfig.summaryLabel()}, Output: ${state.fsConfig.outputFormat.extension}")
            appendLine("- Media: ${state.capacityConfig.mediaPreset.displayName}, Files: ${stats.fileCount}, Used: ${CapacityCalculator.formatBytes(stats.usedDataBytes)}")
            appendLine()
            appendLine("User question: $question")
        }

        viewModelScope.launch {
            _aiState.value = AiAssistantState.Loading
            try {
                val result = geminiAssistant.streamQuickAdvice(
                    prompt = enrichedPrompt,
                    lowLatencyOnly = lowLatency,
                    onChunk = { partial -> _aiState.value = AiAssistantState.Streaming(partial) }
                )
                _aiState.value = if (result.isNotBlank()) {
                    AiAssistantState.Success(result)
                } else {
                    AiAssistantState.Error("Assistant returned an empty response.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini assistant query failed", e)
                _aiState.value = AiAssistantState.Error(
                    e.localizedMessage ?: "AI request failed. Check internet connection."
                )
            }
        }
    }

    fun analyzeProjectWithGemini() {
        val state = _projectState.value
        val stats = state.capacityStats
        val sampleNames = state.currentFolder.children.map { it.name }
        viewModelScope.launch {
            _aiState.value = AiAssistantState.Loading
            try {
                val rec = geminiAssistant.analyzeProjectStructured(
                    projectName = state.projectName,
                    fileCount = stats.fileCount,
                    usedBytesFormatted = CapacityCalculator.formatBytes(stats.usedDataBytes),
                    sampleFilenames = sampleNames,
                    currentFs = state.fsConfig.summaryLabel()
                )
                _aiRecommendation.value = rec
                _aiState.value = AiAssistantState.Success(
                    "Suggested Label: ${rec.suggestedVolumeLabel}\n" +
                        "Filesystem: ${rec.recommendedPreset}\n" +
                        "Disc Profile: ${rec.recommendedCapacity}\n\n${rec.reasoning}"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini structured analysis failed", e)
                _aiState.value = AiAssistantState.Error(
                    e.localizedMessage ?: "Unable to analyze project online."
                )
            }
        }
    }

    fun suggestFastVolumeLabel() {
        val state = _projectState.value
        val sampleNames = state.currentFolder.children.map { it.name }
        viewModelScope.launch {
            try {
                val label = geminiAssistant.suggestQuickVolumeLabel(state.projectName, sampleNames)
                updateMetadata { it.copy(volumeLabel = label) }
                _projectState.update { it.copy(statusBanner = "Gemini suggested volume label: $label") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Quick label suggestion failed", e)
                _projectState.update { it.copy(statusBanner = "Quick AI label unavailable offline: ${e.localizedMessage}") }
            }
        }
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
