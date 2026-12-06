package com.example.engine

import com.example.model.*
import kotlin.math.ceil

object CapacityCalculator {

    fun calculate(
        root: DiscFolder,
        fsConfig: FileSystemConfig,
        capacityConfig: DiscCapacityConfig,
        bootConfig: BootConfig
    ): DiscCapacityStats {
        var fileCount = 0
        var folderCount = 0
        var usedDataBytes = 0L
        var dataSectors = 0L

        val userSectorSize = capacityConfig.sectorMode.userDataBytes.toLong()
        val physicalSectorSize = capacityConfig.sectorMode.physicalSectorBytes.toLong()

        fun traverse(folder: DiscFolder) {
            for (child in folder.children) {
                when (child) {
                    is DiscFolder -> {
                        folderCount++
                        traverse(child)
                    }
                    is DiscFile -> {
                        fileCount++
                        val fileSize = child.source.sizeBytes
                        if (capacityConfig.sectorMode == SectorMode.AUDIO_2352) {
                            val sectors = AudioCdEngine.estimateAudioCdTrackSectors(child)
                            val pcmBytes = sectors * AudioCdEngine.CD_SECTOR_SIZE
                            usedDataBytes += pcmBytes
                            dataSectors += sectors
                        } else {
                            usedDataBytes += fileSize
                            if (fileSize > 0L) {
                                dataSectors += ceil(fileSize.toDouble() / userSectorSize.toDouble()).toLong()
                            }
                        }
                    }
                }
            }
        }
        traverse(root)

        val totalDirCount = 1 + folderCount
        // System area (16 sectors) + Volume Descriptors (2..4 sectors)
        var metadataSectors = 18L

        if (fsConfig.usesIso9660) {
            // Path tables (L + M) + Directory records (~1 sector per folder + extra per 30 entries)
            val estimatedDirSectors = totalDirCount + ((fileCount + totalDirCount) / 28L)
            metadataSectors += 2L + estimatedDirSectors
        }
        if (fsConfig.usesJoliet) {
            val estimatedJolietDirSectors = totalDirCount + ((fileCount + totalDirCount) / 18L)
            metadataSectors += 3L + estimatedJolietDirSectors
        }
        if (fsConfig.usesUdf) {
            // VRS(3) + Main VDS(16) + Reserve VDS(16) + LVID(2) + AVDP(2) + FSD(2) + FE per file/dir
            // UDF minimum anchor at LBA 256 ensures minimum 257 sectors when UDF is active
            metadataSectors += 45L + totalDirCount + fileCount
        }
        if (bootConfig.enabled && bootConfig.bootImageSource != null) {
            val bootSectors = ceil(bootConfig.bootImageSize.toDouble() / userSectorSize.toDouble()).toLong().coerceAtLeast(1L)
            val efiSectors = if (bootConfig.secondaryEfiSource != null) {
                ceil(bootConfig.secondaryEfiSize.toDouble() / userSectorSize.toDouble()).toLong().coerceAtLeast(1L)
            } else 0L
            metadataSectors += 2L + bootSectors + efiSectors
        }

        val rawImageSectors = if (fsConfig.usesUdf) {
            maxOf(258L, metadataSectors + dataSectors + 2L)
        } else {
            maxOf(20L, metadataSectors + dataSectors)
        }

        val finalImageSectors = if (capacityConfig.fullCapacityPadding) {
            maxOf(rawImageSectors, capacityConfig.totalSectors)
        } else {
            rawImageSectors
        }

        val metadataOverheadBytes = metadataSectors * physicalSectorSize
        val estimatedImageBytes = finalImageSectors * physicalSectorSize
        val totalCapacityBytes = capacityConfig.totalUserCapacityBytes
        val unpaddedPayloadPlusMeta = rawImageSectors * userSectorSize
        val availableBytes = (totalCapacityBytes - unpaddedPayloadPlusMeta).coerceAtLeast(0L)
        val percentConsumed = if (totalCapacityBytes > 0L) {
            ((unpaddedPayloadPlusMeta.toDouble() / totalCapacityBytes.toDouble()) * 100.0).toFloat()
                .coerceIn(0f, 100f)
        } else 0f

        return DiscCapacityStats(
            totalCapacityBytes = totalCapacityBytes,
            usedDataBytes = usedDataBytes,
            metadataOverheadBytes = metadataOverheadBytes,
            estimatedImageBytes = estimatedImageBytes,
            availableCapacityBytes = availableBytes,
            fileCount = fileCount,
            folderCount = folderCount,
            totalSectorsRequired = rawImageSectors,
            discTotalSectors = capacityConfig.totalSectors,
            percentConsumed = percentConsumed,
            exceedsCapacity = rawImageSectors > capacityConfig.totalSectors
        )
    }

    private val HIGHLY_COMPRESSIBLE_EXTS = setOf(
        "TXT", "LOG", "CSV", "TSV", "JSON", "XML", "YAML", "YML", "HTML", "HTM",
        "CSS", "JS", "TS", "KT", "KTS", "JAVA", "C", "CPP", "CC", "H", "HPP",
        "PY", "SH", "BAT", "CMD", "PS1", "INI", "CFG", "CONF", "INF", "CUE",
        "MDS", "MD", "SQL", "SVG", "ASM", "REG", "PROPERTIES", "PRO", "M3U"
    )
    private val MODERATELY_COMPRESSIBLE_EXTS = setOf(
        "EXE", "DLL", "SYS", "COM", "BIN", "IMG", "IMA", "VHD", "ISO", "MDF",
        "BMP", "WAV", "AIFF", "AIF", "TGA", "TIFF", "TIF", "DOC", "XLS", "PPT",
        "TAR", "SO", "O", "A", "ELF", "ROM", "BIF", "EFI"
    )
    private val LIGHTLY_COMPRESSIBLE_EXTS = setOf("PDF", "RTF", "ICS", "EML")
    private val ALREADY_COMPRESSED_EXTS = setOf(
        "ZIP", "7Z", "RAR", "GZ", "TGZ", "BZ2", "XZ", "ZST", "CAB", "IMZ",
        "MP3", "AAC", "M4A", "OGG", "OPUS", "WMA", "FLAC", "MP4", "MKV",
        "AVI", "MOV", "WEBM", "M4V", "MPG", "MPEG", "VOB", "DAT", "M2V",
        "JPG", "JPEG", "PNG", "WEBP", "GIF", "HEIC", "DMG", "PAK", "PK3",
        "PK4", "APK", "JAR", "AAR", "DOCX", "XLSX", "PPTX", "ODT", "ODS"
    )

    fun estimateCompression(
        root: DiscFolder,
        sectorMode: SectorMode,
        manualRatioPercent: Int? = null
    ): DiscCompressionEstimate {
        var originalBytes = 0L
        var estCompressedFloat = 0.0
        var compressibleBytes = 0L
        var incompressibleBytes = 0L

        fun walk(folder: DiscFolder) {
            for (child in folder.children) {
                when (child) {
                    is DiscFolder -> walk(child)
                    is DiscFile -> {
                        if (sectorMode == SectorMode.AUDIO_2352) {
                            val sectors = AudioCdEngine.estimateAudioCdTrackSectors(child)
                            val pcmBytes = sectors * AudioCdEngine.CD_SECTOR_SIZE
                            originalBytes += pcmBytes
                            // Uncompressed 16-bit PCM typically compresses to ~55% (FLAC / lossless)
                            estCompressedFloat += pcmBytes * 0.55
                            compressibleBytes += pcmBytes
                        } else {
                            val size = child.source.sizeBytes
                            if (size > 0L) {
                                originalBytes += size
                                val ext = child.extension.uppercase()
                                val factor = when (ext) {
                                    in HIGHLY_COMPRESSIBLE_EXTS -> 0.25
                                    in MODERATELY_COMPRESSIBLE_EXTS -> 0.52
                                    in LIGHTLY_COMPRESSIBLE_EXTS -> 0.80
                                    in ALREADY_COMPRESSED_EXTS -> 0.98
                                    else -> 0.72
                                }
                                estCompressedFloat += size * factor
                                if (factor <= 0.75) {
                                    compressibleBytes += size
                                } else {
                                    incompressibleBytes += size
                                }
                            }
                        }
                    }
                }
            }
        }
        walk(root)

        val clampedManual = manualRatioPercent?.coerceIn(1, 100)
        if (clampedManual != null) {
            val estCompressed = if (originalBytes > 0L) {
                (originalBytes.toDouble() * clampedManual / 100.0).toLong().coerceIn(1L, originalBytes)
            } else 0L
            val savings = (100 - clampedManual).toFloat()
            val note = if (originalBytes > 0L) {
                "Manual compression ratio set to $clampedManual% ($savings% target size reduction applied to payload)."
            } else {
                "Manual compression ratio set to $clampedManual% ($savings% reduction) — add files to apply to disc payload."
            }
            return DiscCompressionEstimate(
                originalBytes = originalBytes,
                estimatedCompressedBytes = estCompressed,
                compressionRatioPercent = clampedManual.toFloat(),
                spaceSavingsPercent = savings,
                compressibleBytes = compressibleBytes,
                incompressibleBytes = incompressibleBytes,
                dominantContentNote = note,
                isManualOverride = true,
                manualRatioPercent = clampedManual
            )
        }

        if (originalBytes <= 0L) {
            return DiscCompressionEstimate(
                originalBytes = 0L,
                estimatedCompressedBytes = 0L,
                compressionRatioPercent = 0f,
                spaceSavingsPercent = 0f,
                compressibleBytes = 0L,
                incompressibleBytes = 0L,
                dominantContentNote = "Depends heavily on what is inside the disc image rather than the .ISO format itself — add files to estimate."
            )
        }

        val estCompressed = estCompressedFloat.toLong().coerceIn(1L, originalBytes)
        val ratioPercent = ((estCompressed.toDouble() / originalBytes.toDouble()) * 100.0).toFloat().coerceIn(1f, 100f)
        val savingsPercent = (100f - ratioPercent).coerceIn(0f, 99f)

        val note = when {
            savingsPercent >= 45f ->
                "High compressibility — payload is mostly text, scripts, executables, disk images, or uncompressed PCM."
            savingsPercent >= 15f ->
                "Mixed payload — contains both compressible data and pre-compressed media/archives."
            else ->
                "Low compressibility — payload is mostly pre-compressed video, audio, images, or ZIP/7z archives (near 1:1 inside .ISO)."
        }

        return DiscCompressionEstimate(
            originalBytes = originalBytes,
            estimatedCompressedBytes = estCompressed,
            compressionRatioPercent = ratioPercent,
            spaceSavingsPercent = savingsPercent,
            compressibleBytes = compressibleBytes,
            incompressibleBytes = incompressibleBytes,
            dominantContentNote = note
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return "%.2f MB".format(mb)
        val gb = mb / 1024.0
        return "%.2f GB".format(gb)
    }
}
