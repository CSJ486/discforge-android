package com.example.ui.screens

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.i18n.AppLanguage
import com.example.i18n.LocalAppStrings
import com.example.model.FileSystemPreset
import com.example.storage.AppSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.example.ui.theme.GlassIntensity
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LaserWarning
import com.example.ui.theme.LocalUiAnimationConfig
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.UiAnimationStyle
import com.example.ui.theme.clickableWithSpring
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.liquidGlassRim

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
    onOpenAbout: () -> Unit = {},
    onOpenLicense: () -> Unit = {},
    onOpenOpenSourceLicenses: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {}
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var showLanguageDialog by remember { mutableStateOf(false) }
    var languageSearchQuery by remember { mutableStateOf("") }

    val selectedLanguage = remember(settings.languageCode) {
        AppLanguage.fromCode(settings.languageCode)
    }
    val resolvedSystemLanguage = remember(settings.languageCode) {
        AppLanguage.resolveEffective(settings.languageCode)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(strings.titleSettings, style = MaterialTheme.typography.headlineSmall)

        // App Language Selector
        Text(strings.languageSection, style = MaterialTheme.typography.titleMedium)
        Text(
            strings.languageDescription,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassRim(MaterialTheme.shapes.medium)
                .testTag("settings_language_button")
                .clickableWithSpring {
                    languageSearchQuery = ""
                    showLanguageDialog = true
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = strings.languageSection,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedLanguage == AppLanguage.SYSTEM) {
                            "${strings.systemDefault} (${resolvedSystemLanguage.nativeName})"
                        } else {
                            selectedLanguage.nativeName
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (selectedLanguage == AppLanguage.SYSTEM) {
                            "${resolvedSystemLanguage.englishName} • 26+ languages"
                        } else {
                            selectedLanguage.englishName
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = strings.selectLanguageTitle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider()
        Text(strings.appearance, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                val label = when (mode) {
                    ThemeMode.SYSTEM -> strings.themeSystem
                    ThemeMode.LIGHT -> strings.themeLight
                    ThemeMode.DARK -> strings.themeDark
                }
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                )
            }
        }

        // Liquid Glass (GlassyUI) & Dynamic Color Matching Controls + Live Preview
        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassRim(MaterialTheme.shapes.medium)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            onUpdateSettings { it.copy(liquidGlassEnabled = !settings.liquidGlassEnabled) }
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BlurOn,
                            contentDescription = strings.liquidGlassTitle,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.liquidGlassTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                strings.liquidGlassDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = settings.liquidGlassEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(liquidGlassEnabled = checked) }
                        },
                        modifier = Modifier.testTag("settings_liquid_glass_switch")
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            onUpdateSettings { it.copy(dynamicColorEnabled = !settings.dynamicColorEnabled) }
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ColorLens,
                            contentDescription = strings.dynamicColorTitle,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.dynamicColorTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                strings.dynamicColorDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = settings.dynamicColorEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(dynamicColorEnabled = checked) }
                        },
                        modifier = Modifier.testTag("settings_dynamic_color_switch")
                    )
                }

                AnimatedVisibility(visible = settings.liquidGlassEnabled) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider()
                        Text(
                            text = strings.glassIntensityLabel,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassIntensity.entries.forEach { intensity ->
                                val intensityText = when (intensity) {
                                    GlassIntensity.SUBTLE -> strings.glassIntensitySubtle
                                    GlassIntensity.BALANCED -> strings.glassIntensityBalanced
                                    GlassIntensity.FROSTED -> strings.glassIntensityFrosted
                                }
                                FilterChip(
                                    selected = settings.glassIntensity == intensity,
                                    onClick = {
                                        onUpdateSettings { it.copy(glassIntensity = intensity) }
                                    },
                                    label = {
                                        Text(
                                            text = intensityText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    ),
                                    modifier = Modifier.testTag("glass_intensity_${intensity.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                Card(
                    colors = glassCardColors(
                        defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        elevated = true
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassRim(MaterialTheme.shapes.medium)
                        .testTag("settings_glass_preview_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.glassPreviewTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (settings.liquidGlassEnabled) strings.glassPreviewActive else strings.glassPreviewOff,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                        }
                    }
                }
            }
        }

        // UI Animation Style Card + Interactive Preview
        val animConfig = LocalUiAnimationConfig.current
        var previewPulseCount by remember { mutableIntStateOf(0) }
        val previewRotation by animateFloatAsState(
            targetValue = if (animConfig.enabled) previewPulseCount * 180f else 0f,
            animationSpec = if (animConfig.enabled) {
                spring(
                    dampingRatio = animConfig.springDamping,
                    stiffness = animConfig.springStiffness
                )
            } else {
                tween(durationMillis = 0)
            },
            label = "settings_anim_preview_rotation"
        )
        val styleLabel = fun(style: UiAnimationStyle): String = when (style) {
            UiAnimationStyle.OFF -> strings.animOff
            UiAnimationStyle.SUBTLE -> strings.animSubtle
            UiAnimationStyle.FLUID -> strings.animFluid
            UiAnimationStyle.EXPRESSIVE -> strings.animExpressive
        }

        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassRim(MaterialTheme.shapes.medium)
                .animateContentSize(
                    animationSpec = if (animConfig.enabled) {
                        tween(durationMillis = animConfig.navDurationMillis, easing = FastOutSlowInEasing)
                    } else {
                        tween(durationMillis = 0)
                    }
                )
                .testTag("settings_animation_style_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Animation,
                        contentDescription = strings.animationStyleTitle,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.animationStyleTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            strings.animationStyleDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UiAnimationStyle.entries.forEach { style ->
                        FilterChip(
                            selected = settings.animationStyle == style,
                            onClick = { onUpdateSettings { it.copy(animationStyle = style) } },
                            label = {
                                Text(
                                    text = styleLabel(style),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier.testTag("anim_style_${style.name.lowercase()}")
                        )
                    }
                }

                Card(
                    colors = glassCardColors(
                        defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        elevated = true
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassRim(MaterialTheme.shapes.medium)
                        .testTag("settings_animation_preview_card")
                        .clickableWithSpring { previewPulseCount++ }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.TouchApp,
                                contentDescription = strings.animPreviewHint,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.graphicsLayer {
                                    rotationZ = previewRotation
                                }
                            )
                            Text(
                                text = strings.animPreviewHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            AnimatedContent(
                                targetState = settings.animationStyle,
                                transitionSpec = {
                                    val dur = if (animConfig.enabled) animConfig.navDurationMillis else 0
                                    fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                                },
                                label = "anim_style_badge"
                            ) { activeStyle ->
                                Text(
                                    text = styleLabel(activeStyle),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        Text(strings.authoringDefaults, style = MaterialTheme.typography.titleMedium)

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
                Text(strings.preserveLegacyVcdTitle, style = MaterialTheme.typography.titleSmall)
                Text(
                    strings.preserveLegacyVcdDesc,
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
                Text(strings.verifyIntegrityTitle, style = MaterialTheme.typography.titleSmall)
                Text(
                    strings.verifyIntegrityDesc,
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
        FilledTonalButton(
            onClick = onOpenAbout,
            modifier = Modifier.fillMaxWidth().testTag("settings_open_about_button")
        ) {
            Icon(Icons.Filled.Info, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.aboutButton)
        }

        HorizontalDivider()
        Text(strings.legalSectionTitle, style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = onOpenLicense,
            modifier = Modifier.fillMaxWidth().testTag("settings_license_button")
        ) {
            Icon(Icons.Filled.Gavel, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.appLicense)
        }
        OutlinedButton(
            onClick = onOpenOpenSourceLicenses,
            modifier = Modifier.fillMaxWidth().testTag("settings_oss_licenses_button")
        ) {
            Icon(Icons.Filled.Code, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.ossLicenses)
        }
        OutlinedButton(
            onClick = onOpenPrivacyPolicy,
            modifier = Modifier.fillMaxWidth().testTag("settings_privacy_policy_button")
        ) {
            Icon(Icons.Filled.PrivacyTip, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(strings.privacyPolicy)
        }
    }

    if (showLanguageDialog) {
        val filteredLanguages = remember(languageSearchQuery) {
            val q = languageSearchQuery.trim()
            if (q.isEmpty()) AppLanguage.entries
            else AppLanguage.entries.filter { lang ->
                lang.englishName.contains(q, ignoreCase = true) ||
                    lang.nativeName.contains(q, ignoreCase = true) ||
                    lang.code.contains(q, ignoreCase = true)
            }
        }
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            modifier = Modifier.testTag("language_picker_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = strings.selectLanguageTitle,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(strings.selectLanguageTitle) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = languageSearchQuery,
                        onValueChange = { languageSearchQuery = it },
                        placeholder = { Text(strings.searchLanguagesHint) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (languageSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { languageSearchQuery = "" }) {
                                    Icon(Icons.Filled.Clear, contentDescription = strings.clearButton)
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("language_search_input")
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(filteredLanguages, key = { it.code }) { lang ->
                            val isSelected = selectedLanguage == lang
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("lang_option_${lang.code}")
                                    .clickable {
                                        onUpdateSettings { it.copy(languageCode = lang.code) }
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            runCatching {
                                                val lm = context.getSystemService(LocaleManager::class.java)
                                                lm?.applicationLocales = if (lang == AppLanguage.SYSTEM) {
                                                    LocaleList.getEmptyLocaleList()
                                                } else {
                                                    LocaleList.forLanguageTags(lang.bcp47Tag)
                                                }
                                            }
                                        }
                                        showLanguageDialog = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (lang == AppLanguage.SYSTEM) strings.systemDefault else lang.nativeName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (lang.isRtl) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "RTL",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (lang == AppLanguage.SYSTEM) {
                                            resolvedSystemLanguage.nativeName
                                        } else {
                                            lang.englishName
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = strings.activeChip,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showLanguageDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.close)
                }
            }
        )
    }
}

@Composable
fun AboutScreen(
    onOpenLicense: () -> Unit = {},
    onOpenOpenSourceLicenses: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    val strings = LocalAppStrings.current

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
        Text(strings.aboutTitle, style = MaterialTheme.typography.headlineSmall)
        Text(
            "DiscForge is a native offline Android optical disc authoring engine built with Kotlin, Jetpack Compose, Storage Access Framework, and deterministic streaming sector pipelines.",
            style = MaterialTheme.typography.bodyMedium
        )
        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth().liquidGlassRim(MaterialTheme.shapes.medium)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Application ID: ${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.labelMedium)
                Text(
                    "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(strings.creatorTitle, style = MaterialTheme.typography.titleMedium)
        Card(
            colors = glassCardColors(
                defaultContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                elevated = true
            ),
            modifier = Modifier.fillMaxWidth().liquidGlassRim(MaterialTheme.shapes.medium)
        ) {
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
                        contentDescription = strings.creatorTitle,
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

        Text(strings.followSocial, style = MaterialTheme.typography.titleMedium)
        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth().liquidGlassRim(MaterialTheme.shapes.medium)
        ) {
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
        Card(
            colors = glassCardColors(defaultContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth().liquidGlassRim(MaterialTheme.shapes.medium)
        ) {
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
