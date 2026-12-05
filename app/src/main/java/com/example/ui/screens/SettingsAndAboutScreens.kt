package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.FileSystemPreset
import com.example.storage.AppSettings
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LaserWarning
import com.example.ui.theme.ThemeMode

private data class SocialLinkItem(
    val platform: String,
    val subtitle: String,
    val url: String,
    val icon: ImageVector,
    val testTag: String
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClearRecentProjects: () -> Unit,
    onOpenAbout: () -> Unit = {},
    onOpenLicense: () -> Unit = {},
    onOpenOpenSourceLicenses: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {}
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
                Text("Verify ISO Integrity After Creation", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Automatically inspect volume descriptors and directory records after writing each ISO image.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.verifyAfterWrite,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(verifyAfterWrite = checked) } },
                modifier = Modifier.testTag("verify_after_write_switch")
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

        FilledTonalButton(
            onClick = onOpenAbout,
            modifier = Modifier.fillMaxWidth().testTag("settings_open_about_button")
        ) {
            Icon(Icons.Filled.Info, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("About DiscForge, Creator & Links")
        }

        HorizontalDivider()
        Text("Legal & Privacy (DiscForge App)", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = onOpenLicense,
            modifier = Modifier.fillMaxWidth().testTag("settings_license_button")
        ) {
            Icon(Icons.Filled.Gavel, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("App License")
        }
        OutlinedButton(
            onClick = onOpenOpenSourceLicenses,
            modifier = Modifier.fillMaxWidth().testTag("settings_oss_licenses_button")
        ) {
            Icon(Icons.Filled.Code, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Open Source Licenses (incl. DiscUtils)")
        }
        OutlinedButton(
            onClick = onOpenPrivacyPolicy,
            modifier = Modifier.fillMaxWidth().testTag("settings_privacy_policy_button")
        ) {
            Icon(Icons.Filled.PrivacyTip, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Privacy Policy")
        }
    }
}

@Composable
fun AboutScreen(
    onOpenLicense: () -> Unit = {},
    onOpenOpenSourceLicenses: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current

    val socialLinks = listOf(
        SocialLinkItem(
            platform = "YouTube",
            subtitle = "m.youtube.com/@csjarchive",
            url = "https://m.youtube.com/@csjarchive",
            icon = Icons.Filled.PlayCircle,
            testTag = "social_youtube"
        ),
        SocialLinkItem(
            platform = "Discord Server",
            subtitle = "discord.gg/mB2n8tQGCq",
            url = "https://discord.gg/mB2n8tQGCq",
            icon = Icons.Filled.Forum,
            testTag = "social_discord"
        ),
        SocialLinkItem(
            platform = "DeviantArt",
            subtitle = "deviantart.com/riziqmaulana",
            url = "https://deviantart.com/riziqmaulana",
            icon = Icons.Filled.Palette,
            testTag = "social_deviantart"
        ),
        SocialLinkItem(
            platform = "Internet Archive",
            subtitle = "archive.org/details/@riziq_maulana",
            url = "https://archive.org/details/@riziq_maulana",
            icon = Icons.Filled.Archive,
            testTag = "social_archive"
        ),
        SocialLinkItem(
            platform = "GitHub",
            subtitle = "github.com/CSJ486/",
            url = "https://github.com/CSJ486/",
            icon = Icons.Filled.Code,
            testTag = "social_github"
        )
    )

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
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Application ID: ${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.labelMedium)
                Text("Version: ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Text("Creator", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = "Creator",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(10.dp).size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "RiziqMaulana",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "AKA CSJArchive, CSJA, and CSJ486",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Text("Follow Me on Social Media", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                socialLinks.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(item.testTag)
                            .clickable {
                                runCatching { uriHandler.openUri(item.url) }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.platform,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.platform,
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
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open ${item.platform}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (index < socialLinks.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp))
                    }
                }
            }
        }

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

        Text("App Legal & Privacy", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenLicense,
                modifier = Modifier.weight(1f).testTag("about_license_button")
            ) {
                Text("License", maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenOpenSourceLicenses,
                modifier = Modifier.weight(1f).testTag("about_oss_button")
            ) {
                Text("OSS Notices", maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenPrivacyPolicy,
                modifier = Modifier.weight(1f).testTag("about_privacy_button")
            ) {
                Text("Privacy", maxLines = 1)
            }
        }
    }
}
