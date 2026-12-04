package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.CapacityCalculator
import com.example.model.RecentProjectRecord
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.DiscProjectUiState
import java.text.DateFormat
import java.util.Date

private data class DashboardAction(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun DashboardScreen(
    projectState: DiscProjectUiState,
    recentProjects: List<RecentProjectRecord>,
    isWideScreen: Boolean,
    geminiEnabled: Boolean,
    onNewDiscImage: () -> Unit,
    onOpenExistingIso: () -> Unit,
    onExtractIso: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
    onOpenGemini: () -> Unit
) {
    val actions = listOf(
        DashboardAction("New Disc Image", "Create blank ISO / UDF", Icons.Filled.CreateNewFolder, "dash_new_disc") {
            onNewDiscImage()
        },
        DashboardAction("Open Existing ISO", "Load & inspect .iso/.bin", Icons.Filled.FolderOpen, "dash_open_iso") {
            onOpenExistingIso()
        },
        DashboardAction("Extract ISO Contents", "Unpack files to storage", Icons.Filled.Unarchive, "dash_extract_iso") {
            onExtractIso()
        },
        DashboardAction("Browse Disc Contents", "Manage active disc tree", Icons.Filled.AccountTree, "dash_browse_contents") {
            onNavigate(AppDestination.AUTHOR)
        },
        DashboardAction("Disc Templates", "CD, DVD, VCD 2.0, Boot", Icons.Filled.ViewCarousel, "dash_templates") {
            onNavigate(AppDestination.TEMPLATES)
        },
        DashboardAction("Custom Capacity", "CD/DVD size & sectors", Icons.Filled.Tune, "dash_custom_capacity") {
            onNavigate(AppDestination.CAPACITY)
        },
        DashboardAction("Image Properties", "Metadata & integrity", Icons.Filled.Verified, "dash_image_properties") {
            onNavigate(AppDestination.PROPERTIES)
        },
        DashboardAction("Settings", "Theme, defaults & VCD", Icons.Filled.Settings, "dash_settings") {
            onNavigate(AppDestination.SETTINGS)
        },
        DashboardAction("About", "Engine specs & matrix", Icons.Filled.Info, "dash_about") {
            onNavigate(AppDestination.ABOUT)
        }
    )

    val columns = if (isWideScreen) 3 else 2
    val chunkedActions = actions.chunked(columns)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Banner Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_disc_hero_banner),
                    contentDescription = "DiscForge Optical Authoring Banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xEE080D18),
                                    Color(0xAA080D18),
                                    Color(0x33080D18)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "OFFLINE OPTICAL AUTHORING",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF7BE3FF),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "DiscForge Studio",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = "${projectState.projectName} • ${projectState.fsConfig.summaryLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onNavigate(AppDestination.AUTHOR) },
                            modifier = Modifier.testTag("hero_open_workspace_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Workspace")
                        }
                        if (geminiEnabled) {
                            FilledTonalButton(
                                onClick = onOpenGemini,
                                modifier = Modifier.testTag("hero_gemini_button")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("AI Advisor")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Authoring & Image Tools",
                style = MaterialTheme.typography.titleMedium
            )
        }

        // 9-function Action Grid
        items(chunkedActions) { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (item in rowItems) {
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 104.dp)
                            .testTag(item.testTag)
                            .clickable(onClick = item.onClick),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.small
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(8.dp).size(22.dp)
                                )
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Recent Projects
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Projects", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${recentProjects.size} saved",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (recentProjects.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = "No recent projects",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text("No built disc images yet", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Start a new disc project or pick a CD/DVD/VCD template to author your first .iso or .bin/.cue image.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(recentProjects, key = { it.id }) { rec ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Album,
                            contentDescription = rec.projectName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.projectName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${rec.volumeLabel} • ${rec.filesystemSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${rec.fileCount} files • ${CapacityCalculator.formatBytes(rec.usedBytes)} • ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(rec.updatedAtMillis))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
