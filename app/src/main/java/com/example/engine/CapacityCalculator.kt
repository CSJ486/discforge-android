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
