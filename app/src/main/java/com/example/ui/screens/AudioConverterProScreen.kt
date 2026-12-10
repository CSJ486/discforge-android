package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.CapacityCalculator
import com.example.i18n.LocalAppStrings
import com.example.model.AudioProConversionOptions
import com.example.model.AudioProConversionReport
import com.example.model.AudioProOutputFormat
import com.example.model.AudioProSourceMetadata
import com.example.ui.theme.LaserSuccess
import com.example.ui.theme.LocalContentBarPadding
import kotlin.math.roundToInt

@Composable
fun AudioConverterProScreen(
    sourceMeta: AudioProSourceMetadata?,
    options: AudioProConversionOptions,
    isProbing: Boolean,
    isConverting: Boolean,
    conversionProgress: Float,
    conversionStage: String,
    isPlayingPreview: Boolean,
    previewProgress: Float,
    lastReport: AudioProConversionReport?,
    statusMessage: String?,
    onPickSourceAudio: () -> Unit,
    onClearSource: () -> Unit,
    onTogglePreviewPlay: () -> Unit,
    onUpdateOptions: ((AudioProConversionOptions) -> AudioProConversionOptions) -> Unit,
    onConvertAndSave: (AudioProOutputFormat) -> Unit,
    onAddSourceOrOutputToAudioCd: () -> Unit
) {
    val strings = LocalAppStrings.current
    val barPadding = LocalContentBarPadding.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = barPadding.calculateTopPadding() + 16.dp,
            bottom = barPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = strings.titleAudioConverterPro,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = strings.titleAudioConverterPro,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Studio transcoding for WAV 16/24-bit, FLAC Lossless, AAC/M4A, AIFF & Red Book PCM with normalization, fade & trim.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        // 1. Source Audio & Waveform Inspector
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "1. Source Audio Track",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (sourceMeta != null) {
                            TextButton(
                                onClick = onClearSource,
                                modifier = Modifier.testTag("audio_pro_clear_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.clearButton)
                            }
                        }
                    }

                    Button(
                        onClick = onPickSourceAudio,
                        enabled = !isConverting && !isProbing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("audio_pro_pick_button")
                    ) {
                        Icon(Icons.Filled.AudioFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (sourceMeta == null) "Select Audio File (.mp3, .wav, .flac, .m4a, .ogg, .aiff)" else "Change Source Audio")
                    }

                    if (isProbing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    if (sourceMeta != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FilledIconButton(
                                        onClick = onTogglePreviewPlay,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("audio_pro_play_preview_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingPreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = if (isPlayingPreview) "Pause preview" else "Play preview"
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sourceMeta.filename,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${sourceMeta.codecLabel} • ${sourceMeta.sampleRate} Hz • ${if (sourceMeta.channels == 1) "Mono" else "${sourceMeta.channels}ch"} • ${CapacityCalculator.formatBytes(sourceMeta.fileSizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Duration: ${formatMillisClock(sourceMeta.durationMs)} • ${sourceMeta.bitsPerSample}-bit",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                // Waveform bar visualizer
                                val activeColor = MaterialTheme.colorScheme.primary
                                val inactiveColor = MaterialTheme.colorScheme.outlineVariant
                                val peaks = sourceMeta.waveformPeaks.ifEmpty { List(40) { 0.35f } }
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("audio_pro_waveform")
                                ) {
                                    val count = peaks.size.coerceAtLeast(1)
                                    val barGap = 3.dp.toPx()
                                    val barWidth = ((size.width - barGap * (count - 1)) / count).coerceAtLeast(2f)
                                    val centerY = size.height / 2f
                                    peaks.forEachIndexed { idx, amp ->
                                        val frac = idx.toFloat() / count.toFloat()
                                        val barColor = if (isPlayingPreview && frac <= previewProgress) activeColor else activeColor.copy(alpha = 0.55f)
                                        val barH = (amp.coerceIn(0.08f, 1f) * size.height * 0.88f).coerceAtLeast(4f)
                                        drawRoundRect(
                                            color = if (peaks.isEmpty()) inactiveColor else barColor,
                                            topLeft = Offset(idx * (barWidth + barGap), centerY - barH / 2f),
                                            size = Size(barWidth, barH),
                                            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = onAddSourceOrOutputToAudioCd,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("audio_pro_send_to_cd_button")
                                ) {
                                    Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Send Track to Audio CD Workspace")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Output Format Selector
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "2. Output Format",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    AudioProOutputFormat.entries.forEach { fmt ->
                        val selected = options.outputFormat == fmt
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateOptions {
                                        if (fmt == AudioProOutputFormat.RAW_PCM) {
                                            it.copy(outputFormat = fmt, targetSampleRate = 44_100, stereoChannels = true)
                                        } else {
                                            it.copy(outputFormat = fmt)
                                        }
                                    }
                                }
                                .testTag("audio_pro_format_${fmt.name.lowercase()}"),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        onUpdateOptions {
                                            if (fmt == AudioProOutputFormat.RAW_PCM) {
                                                it.copy(outputFormat = fmt, targetSampleRate = 44_100, stereoChannels = true)
                                            } else {
                                                it.copy(outputFormat = fmt)
                                            }
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fmt.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        fmt.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AssistChip(
                                    onClick = {},
                                    label = { Text(".${fmt.extension.uppercase()}") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Mastering & DSP Options
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "3. Mastering & DSP Controls",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    val isRawCd = options.outputFormat == AudioProOutputFormat.RAW_PCM
                    Text("Sample Rate", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val rates = if (isRawCd) listOf(44_100) else listOf(44_100, 48_000, 96_000)
                        rates.forEach { rate ->
                            FilterChip(
                                selected = options.targetSampleRate == rate,
                                onClick = { onUpdateOptions { it.copy(targetSampleRate = rate) } },
                                label = {
                                    val label = when (rate) {
                                        44_100 -> "44.1 kHz (CD)"
                                        48_000 -> "48 kHz (DVD)"
                                        else -> "96 kHz (Hi-Res)"
                                    }
                                    Text(label)
                                },
                                modifier = Modifier.testTag("audio_pro_rate_$rate")
                            )
                        }
                    }

                    if (!isRawCd) {
                        Text("Channels", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = options.stereoChannels,
                                onClick = { onUpdateOptions { it.copy(stereoChannels = true) } },
                                label = { Text("Stereo (2 ch)") },
                                modifier = Modifier.testTag("audio_pro_ch_stereo")
                            )
                            FilterChip(
                                selected = !options.stereoChannels,
                                onClick = { onUpdateOptions { it.copy(stereoChannels = false) } },
                                label = { Text("Mono (1 ch)") },
                                modifier = Modifier.testTag("audio_pro_ch_mono")
                            )
                        }
                    }

                    if (options.outputFormat.supportsBitrate) {
                        Text("AAC Bitrate", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(128, 192, 256, 320).forEach { kbps ->
                                FilterChip(
                                    selected = options.aacBitrateKbps == kbps,
                                    onClick = { onUpdateOptions { it.copy(aacBitrateKbps = kbps) } },
                                    label = { Text("$kbps kbps") }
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Peak Normalize (-0.3 dBFS)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Maximizes track loudness cleanly without clipping distortion.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = options.normalizePeak,
                            onCheckedChange = { on -> onUpdateOptions { it.copy(normalizePeak = on) } },
                            modifier = Modifier.testTag("audio_pro_normalize_switch")
                        )
                    }

                    // Fade In / Out sliders
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Fade In: ${"%.1f".format(options.fadeInMs / 1000f)} s • Fade Out: ${"%.1f".format(options.fadeOutMs / 1000f)} s",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Slider(
                                value = options.fadeInMs.toFloat(),
                                onValueChange = { v ->
                                    val ms = ((v / 250f).roundToInt() * 250).coerceIn(0, 5000)
                                    onUpdateOptions { it.copy(fadeInMs = ms) }
                                },
                                valueRange = 0f..5000f,
                                modifier = Modifier.weight(1f)
                            )
                            Slider(
                                value = options.fadeOutMs.toFloat(),
                                onValueChange = { v ->
                                    val ms = ((v / 250f).roundToInt() * 250).coerceIn(0, 5000)
                                    onUpdateOptions { it.copy(fadeOutMs = ms) }
                                },
                                valueRange = 0f..5000f,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Optional Trim Start / End in seconds
                    var trimStartSec by remember(options.trimStartMs) {
                        mutableStateOf(if (options.trimStartMs > 0L) (options.trimStartMs / 1000L).toString() else "")
                    }
                    var trimEndSec by remember(options.trimEndMs) {
                        mutableStateOf(if (options.trimEndMs > 0L) (options.trimEndMs / 1000L).toString() else "")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = trimStartSec,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(5)
                                trimStartSec = digits
                                val ms = (digits.toLongOrNull() ?: 0L) * 1000L
                                onUpdateOptions { it.copy(trimStartMs = ms) }
                            },
                            label = { Text("Trim Start (sec)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = trimEndSec,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(5)
                                trimEndSec = digits
                                val ms = (digits.toLongOrNull() ?: 0L) * 1000L
                                onUpdateOptions { it.copy(trimEndMs = ms) }
                            },
                            label = { Text("Trim End (sec)") },
                            placeholder = { Text("Full") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Progress & Status
        item {
            AnimatedVisibility(visible = isConverting) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = conversionStage.ifBlank { "Converting audio..." },
                            style = MaterialTheme.typography.titleSmall
                        )
                        LinearProgressIndicator(
                            progress = { conversionProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${(conversionProgress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        statusMessage?.let { msg ->
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (msg.contains("fail", true) || msg.contains("error", true)) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    )
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        lastReport?.let { rep ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = LaserSuccess.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_pro_report_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Conversion Complete • ${rep.outputFilename}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = LaserSuccess
                        )
                        Text(
                            text = "${rep.outputFormat.label} • ${rep.targetSampleRate} Hz • ${if (rep.channels == 1) "Mono" else "Stereo"} • ${CapacityCalculator.formatBytes(rep.outputBytes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val gainNote = if (rep.peakNormalizedGainDb > 0.05f) " • Normalized +${"%.1f".format(rep.peakNormalizedGainDb)} dB" else ""
                        Text(
                            text = "Duration: ${formatMillisClock(rep.durationMs)} • Elapsed: ${rep.elapsedMs} ms$gainNote",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Convert & Save CTA
        item {
            Button(
                onClick = { onConvertAndSave(options.outputFormat) },
                enabled = sourceMeta != null && !isConverting && !isProbing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("audio_pro_convert_button")
            ) {
                Icon(Icons.Filled.Transform, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Convert & Save as ${options.outputFormat.label}")
            }
        }
    }
}

private fun formatMillisClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
