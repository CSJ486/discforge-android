package com.example

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.InspectedDiscEntry
import com.example.model.OutputImageFormat
import com.example.ui.components.ImageBuildProgressDialog
import com.example.ui.screens.*
import com.example.ui.theme.DiscForgeTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.DiscForgeViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContent {
            val viewModel: DiscForgeViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            DiscForgeTheme(themeMode = settings.themeMode) {
                DiscForgeApp(viewModel = viewModel, incomingUri = intent?.data)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscForgeApp(
    viewModel: DiscForgeViewModel,
    incomingUri: Uri?
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.DASHBOARD.route

    val projectState by viewModel.projectState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recentProjects by viewModel.recentProjects.collectAsStateWithLifecycle()
    val buildProgress by viewModel.buildProgress.collectAsStateWithLifecycle()
    val inspectedImage by viewModel.inspectedImage.collectAsStateWithLifecycle()
    val isInspecting by viewModel.isInspecting.collectAsStateWithLifecycle()
    val explorerStatus by viewModel.explorerStatus.collectAsStateWithLifecycle()
    val extractionProgress by viewModel.extractionProgress.collectAsStateWithLifecycle()
    val checksumResult by viewModel.checksumResult.collectAsStateWithLifecycle()
    val isComputingChecksums by viewModel.isComputingChecksums.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var pendingBinUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExtractEntry by remember { mutableStateOf<InspectedDiscEntry?>(null) }
    var pendingExtractFolderPrefix by remember { mutableStateOf<String?>(null) }
    var pendingWavSourceFile by remember { mutableStateOf<com.example.model.DiscFile?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            viewModel.openAndInspectIso(incomingUri)
            navController.navigate(AppDestination.EXPLORER.route)
        }
    }

    LaunchedEffect(projectState.statusBanner) {
        projectState.statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    fun switchPrimaryTab(dest: AppDestination) {
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openScreen(dest: AppDestination) {
        navController.navigate(dest.route) {
            launchSingleTop = true
        }
    }

    // SAF Launchers
    val addFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addFilesFromUris(uris)
    }

    val addFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) viewModel.importFolderFromTreeUri(treeUri)
    }

    val pickBootImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.setBootImageUri(uri)
    }

    val pickSecondaryEfiBootLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.setSecondaryEfiBootImageUri(uri)
    }

    val openIsoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openAndInspectIso(uri)
            switchPrimaryTab(AppDestination.EXPLORER)
        }
    }

    val createIsoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-iso9660-image")
    ) { uri ->
        if (uri != null) {
            viewModel.startImageCreation(outputUri = uri)
        }
    }

    val createCueLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { cueUri ->
        val binUri = pendingBinUri
        pendingBinUri = null
        if (binUri != null) {
            val baseName = (projectState.metadata.volumeLabel.ifBlank { "disc_image" }) + ".bin"
            viewModel.startImageCreation(outputUri = binUri, cueUri = cueUri, binDisplayName = baseName)
        }
    }

    val createBinLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { binUri ->
        if (binUri != null) {
            pendingBinUri = binUri
            val cueName = (projectState.metadata.volumeLabel.ifBlank { "disc_image" }) + ".cue"
            createCueLauncher.launch(cueName)
        }
    }

    val extractFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destUri ->
        val entry = pendingExtractEntry
        pendingExtractEntry = null
        if (destUri != null && entry != null) {
            viewModel.extractSingleFile(entry, destUri)
        }
    }

    val extractTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        val prefix = pendingExtractFolderPrefix
        pendingExtractFolderPrefix = null
        if (treeUri != null) {
            viewModel.extractAllToTree(treeUri, prefix)
        }
    }

    val exportWavLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { destUri ->
        val srcFile = pendingWavSourceFile
        pendingWavSourceFile = null
        if (destUri != null && srcFile != null) {
            viewModel.convertAudioFileToWav(srcFile, destUri)
        }
    }

    val loadCueLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadCueFileFromUri(uri)
        }
    }

    val saveCueLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.saveCueFileToUri(uri)
        }
    }

    val primaryNavItems = listOf(
        Triple(AppDestination.DASHBOARD, Icons.Filled.Dashboard, "Home"),
        Triple(AppDestination.AUTHOR, Icons.Filled.CreateNewFolder, "Author"),
        Triple(AppDestination.EXPLORER, Icons.Filled.FolderOpen, "Explorer"),
        Triple(AppDestination.TEMPLATES, Icons.Filled.ViewCarousel, "Templates"),
        Triple(AppDestination.SETTINGS, Icons.Filled.Settings, "Settings")
    )
    val primaryRoutes = remember { primaryNavItems.map { it.first.route }.toSet() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        val titleText = AppDestination.entries.firstOrNull { it.route == currentRoute }?.label ?: "DiscForge"
                        Text(titleText)
                    },
                    navigationIcon = {
                        if (currentRoute !in primaryRoutes) {
                            IconButton(
                                onClick = { navController.popBackStack() },
                                modifier = Modifier.testTag("top_back_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar {
                        primaryNavItems.forEach { (dest, icon, shortLabel) ->
                            NavigationBarItem(
                                selected = currentRoute == dest.route,
                                onClick = { switchPrimaryTab(dest) },
                                icon = { Icon(icon, contentDescription = shortLabel) },
                                label = {
                                    Text(
                                        text = shortLabel,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 11.sp
                                    )
                                },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            primaryNavItems.forEach { (dest, icon, shortLabel) ->
                                NavigationRailItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { switchPrimaryTab(dest) },
                                    icon = { Icon(icon, contentDescription = shortLabel) },
                                    label = { Text(shortLabel) },
                                    modifier = Modifier.testTag("rail_${dest.route}")
                                )
                            }
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppDestination.DASHBOARD.route,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    composable(AppDestination.DASHBOARD.route) {
                        DashboardScreen(
                            projectState = projectState,
                            recentProjects = recentProjects,
                            isWideScreen = isWideScreen,
                            onNewDiscImage = {
                                viewModel.createNewBlankProject()
                                switchPrimaryTab(AppDestination.AUTHOR)
                            },
                            onOpenExistingIso = {
                                openIsoLauncher.launch(arrayOf("*/*"))
                            },
                            onExtractIso = {
                                if (inspectedImage == null) {
                                    openIsoLauncher.launch(arrayOf("*/*"))
                                } else {
                                    switchPrimaryTab(AppDestination.EXPLORER)
                                }
                            },
                            onNavigate = { dest ->
                                if (dest.route in primaryRoutes) switchPrimaryTab(dest) else openScreen(dest)
                            }
                        )
                    }

                    composable(AppDestination.AUTHOR.route) {
                        AuthoringScreen(
                            state = projectState,
                            isWideScreen = isWideScreen,
                            onProjectNameChange = viewModel::updateProjectName,
                            onVolumeLabelChange = { lbl -> viewModel.updateMetadata { it.copy(volumeLabel = lbl) } },
                            onSystemIdChange = { id -> viewModel.updateMetadata { it.copy(systemId = id) } },
                            onPublisherIdChange = { id -> viewModel.updateMetadata { it.copy(publisherId = id) } },
                            onApplicationIdChange = { id -> viewModel.updateMetadata { it.copy(applicationId = id) } },
                            onSelectFsPreset = { preset ->
                                viewModel.updateFileSystemConfig {
                                    it.copy(
                                        preset = preset,
                                        includeJoliet = preset.hasJoliet,
                                        includeUdf = preset.hasUdf,
                                        udfRevision = if (preset.hasUdf) preset.defaultUdfRevision else it.udfRevision
                                    )
                                }
                            },
                            onSelectIsoLevel = { lvl -> viewModel.updateFileSystemConfig { it.copy(isoLevel = lvl) } },
                            onToggleJoliet = { on -> viewModel.updateFileSystemConfig { it.copy(includeJoliet = on) } },
                            onToggleRockRidge = { on -> viewModel.updateFileSystemConfig { it.copy(includeRockRidge = on) } },
                            onToggleUdf = { on -> viewModel.updateFileSystemConfig { it.copy(includeUdf = on) } },
                            onSelectUdfRevision = { rev -> viewModel.updateFileSystemConfig { it.copy(udfRevision = rev) } },
                            onSelectOutputFormat = { fmt -> viewModel.updateFileSystemConfig { it.copy(outputFormat = fmt) } },
                            onSelectSectorMode = { mode -> viewModel.updateFileSystemConfig { it.copy(sectorMode = mode) } },
                            onToggleLegacyVcdFiles = viewModel::togglePreserveLegacyVcdFiles,
                            onToggleBootable = { on -> viewModel.updateBootConfig { it.copy(enabled = on) } },
                            onSelectBootEmulation = { emu -> viewModel.updateBootConfig { it.copy(emulationType = emu) } },
                            onSelectBootPlatform = { plat -> viewModel.updateBootConfig { it.copy(platform = plat) } },
                            onToggleBootInfoTable = { on -> viewModel.updateBootConfig { it.copy(patchBootInfoTable = on) } },
                            onSectorsToLoadChange = { secs -> viewModel.updateBootConfig { it.copy(sectorsToLoad = secs) } },
                            onLoadSegmentChange = { seg -> viewModel.updateBootConfig { it.copy(loadSegment = seg) } },
                            onPickBootImage = { pickBootImageLauncher.launch(arrayOf("*/*")) },
                            onPickSecondaryEfiImage = { pickSecondaryEfiBootLauncher.launch(arrayOf("*/*")) },
                            onClearSecondaryEfiImage = viewModel::clearSecondaryEfiBootImage,
                            onNavigateFolder = viewModel::navigateToFolder,
                            onAddFilesClick = { addFilesLauncher.launch(arrayOf("*/*")) },
                            onAddFolderClick = { addFolderLauncher.launch(null) },
                            onCreateNewFolder = viewModel::createNewFolder,
                            onRemoveEntry = viewModel::removeEntry,
                            onRenameEntry = viewModel::renameEntry,
                            onMoveEntry = viewModel::moveEntry,
                            onMoveEntryOrder = viewModel::moveEntryOrder,
                            onExportAudioAsWav = { discFile ->
                                pendingWavSourceFile = discFile
                                val wavName = discFile.name.substringBeforeLast('.').ifBlank { "audio_track" } + ".wav"
                                exportWavLauncher.launch(wavName)
                            },
                            onCueSheetChange = viewModel::updateCueSheetText,
                            onRegenerateCue = viewModel::regenerateCueSheetFromTracks,
                            onLoadCueFile = { loadCueLauncher.launch(arrayOf("*/*")) },
                            onSaveCueFile = {
                                val cueName = (projectState.metadata.volumeLabel
                                    .lowercase()
                                    .replace(Regex("[^a-z0-9_-]"), "_")
                                    .ifBlank { "disc_image" }) + ".cue"
                                saveCueLauncher.launch(cueName)
                            },
                            onDropUris = viewModel::addFilesFromUris,
                            onSortChange = viewModel::setSort,
                            onSearchChange = viewModel::setSearchQuery,
                            onAutoFixIssue = viewModel::autoFixFilenameIssue,
                            onClearWorkspace = viewModel::clearWorkspace,
                            onNavigate = { dest ->
                                if (dest.route in primaryRoutes) switchPrimaryTab(dest) else openScreen(dest)
                            },
                            onCreateImageClick = {
                                val baseName = projectState.metadata.volumeLabel
                                    .lowercase()
                                    .replace(Regex("[^a-z0-9_-]"), "_")
                                    .ifBlank { "disc_image" }
                                if (projectState.fsConfig.outputFormat == OutputImageFormat.BIN_CUE) {
                                    createBinLauncher.launch("$baseName.bin")
                                } else {
                                    createIsoLauncher.launch("$baseName.iso")
                                }
                            }
                        )
                    }

                    composable(AppDestination.EXPLORER.route) {
                        IsoExplorerScreen(
                            inspected = inspectedImage,
                            isInspecting = isInspecting,
                            statusMessage = explorerStatus,
                            extractionMessage = extractionProgress,
                            onOpenIsoClick = { openIsoLauncher.launch(arrayOf("*/*")) },
                            onExtractAllClick = {
                                pendingExtractFolderPrefix = null
                                extractTreeLauncher.launch(null)
                            },
                            onExtractFolderClick = { folderPath ->
                                pendingExtractFolderPrefix = folderPath
                                extractTreeLauncher.launch(null)
                            },
                            onExtractFileClick = { entry ->
                                pendingExtractEntry = entry
                                extractFileLauncher.launch(entry.name)
                            },
                            onEditInWorkspaceClick = {
                                viewModel.importOpenedIsoToWorkspace {
                                    switchPrimaryTab(AppDestination.AUTHOR)
                                }
                            },
                            onInspectPropertiesClick = { openScreen(AppDestination.PROPERTIES) },
                            onDismissExtraction = viewModel::clearExtractionMessage
                        )
                    }

                    composable(AppDestination.TEMPLATES.route) {
                        TemplatesScreen(
                            activeTemplateId = projectState.activeTemplate?.id,
                            preserveLegacyVcdFiles = projectState.preserveLegacyVcdFiles,
                            onToggleLegacyVcd = viewModel::togglePreserveLegacyVcdFiles,
                            onSelectTemplate = { tpl ->
                                viewModel.applyTemplate(tpl)
                                switchPrimaryTab(AppDestination.AUTHOR)
                            }
                        )
                    }

                    composable(AppDestination.CAPACITY.route) {
                        CapacityConfigScreen(
                            capacityConfig = projectState.capacityConfig,
                            capacityStats = projectState.capacityStats,
                            volumeLabel = projectState.metadata.volumeLabel,
                            onVolumeLabelChange = { lbl -> viewModel.updateMetadata { it.copy(volumeLabel = lbl) } },
                            onUpdateCapacity = viewModel::updateCapacityConfig,
                            onApplyCapacity = viewModel::applyCapacityWithFeedback
                        )
                    }

                    composable(AppDestination.PROPERTIES.route) {
                        ImagePropertiesScreen(
                            inspected = inspectedImage,
                            checksumResult = checksumResult,
                            isComputingChecksums = isComputingChecksums,
                            onComputeChecksums = viewModel::computeOpenedImageChecksums,
                            onOpenIsoClick = { openIsoLauncher.launch(arrayOf("*/*")) }
                        )
                    }

                    composable(AppDestination.SETTINGS.route) {
                        SettingsScreen(
                            settings = settings,
                            onUpdateSettings = viewModel::updateSettings,
                            onClearRecentProjects = viewModel::clearRecentProjects,
                            onOpenAbout = { openScreen(AppDestination.ABOUT) }
                        )
                    }

                    composable(AppDestination.ABOUT.route) {
                        AboutScreen()
                    }
                }
            }
        }
    }

    buildProgress?.let { progress ->
        ImageBuildProgressDialog(
            progress = progress,
            onCancel = viewModel::cancelImageBuild,
            onDismiss = viewModel::dismissBuildProgress
        )
    }

    processingMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Processing.....") },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Text(msg, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {}
        )
    }
}
