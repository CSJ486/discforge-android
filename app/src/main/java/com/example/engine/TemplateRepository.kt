package com.example.engine

import android.content.Context
import com.example.model.*
import java.util.UUID

object TemplateRepository {

    val allTemplates: List<DiscTemplateSpec> = listOf(
        // CD Templates
        DiscTemplateSpec(
            id = DiscTemplateId.BLANK_DATA_CD,
            title = "Blank Data CD",
            subtitle = "ISO 9660 + Joliet • 700 MB",
            description = "Empty ISO 9660 Level 2 project with optional Joliet long filenames and custom volume label.",
            category = DiscTemplateCategory.CD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors
            ),
            defaultVolumeLabel = "DATA_CD"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.BLANK_CD_ROM,
            title = "Blank CD-ROM",
            subtitle = "ISO 9660 L1/L2/L3 • 650 MB",
            description = "Classic CD-ROM layout supporting strict Level 1 (8.3), Level 2 (31 chars), or Level 3.",
            category = DiscTemplateCategory.CD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660,
                isoLevel = Iso9660Level.LEVEL_1,
                includeJoliet = false
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_ROM_650,
                totalSectors = DiscMediaPreset.CD_ROM_650.defaultSectors
            ),
            defaultVolumeLabel = "CDROM_DISC"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.VCD_2_0,
            title = "Video CD (VCD 2.0)",
            subtitle = "Bundled VCD Archive • Mode 2 XA",
            description = "Loads the bundled VCD starter archive (VCD/, EXT/, MPEGAV/, SEGMENT/, CDI/) with INFO.VCD & ENTRIES.VCD generation.",
            category = DiscTemplateCategory.CD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660,
                isoLevel = Iso9660Level.LEVEL_1,
                includeJoliet = false,
                outputFormat = OutputImageFormat.BIN_CUE,
                sectorMode = SectorMode.MODE_2_FORM_2_2324
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors,
                sectorMode = SectorMode.MODE_2_FORM_2_2324
            ),
            defaultVolumeLabel = "VIDEOCD_20",
            complianceNote = "Requires MPEG-1 streams in MPEGAV/ and Mode 2/XA BIN+CUE output for hardware VCD players. Empty MPEGAV/ produces a VCD folder-layout template.",
            supportsLegacyAutorunToggle = true
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.SVCD,
            title = "Super Video CD (SVCD)",
            subtitle = "SVCD/ + MPEG2/ • Mode 2 XA",
            description = "Super Video CD directory structure (SVCD/, MPEG2/, EXT/, SEGMENT/) prepared for MPEG-2 video imports.",
            category = DiscTemplateCategory.CD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660,
                isoLevel = Iso9660Level.LEVEL_1,
                includeJoliet = false,
                outputFormat = OutputImageFormat.BIN_CUE,
                sectorMode = SectorMode.MODE_2_FORM_2_2324
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors,
                sectorMode = SectorMode.MODE_2_FORM_2_2324
            ),
            defaultVolumeLabel = "SUPER_VCD",
            complianceNote = "Produces an SVCD folder-layout template and BIN/CUE sectors; hardware SVCD playback requires compliant MPEG-2 multiplexed streams in MPEG2/."
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.AUDIO_DATA_CD,
            title = "Audio / Data CD Project",
            subtitle = "Mixed Track • BIN/CUE Guide",
            description = "Organizes AUDIO_TRACKS/ and DATA/ folders with BIN/CUE raw 2352-byte sector output for track-based optical media.",
            category = DiscTemplateCategory.CD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true,
                outputFormat = OutputImageFormat.BIN_CUE,
                sectorMode = SectorMode.MODE_1_2048
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors
            ),
            defaultVolumeLabel = "MIXED_CD",
            complianceNote = "Standard .iso files represent a single data track; Audio CDs require BIN/CUE track indexing for PCM audio tracks."
        ),

        // DVD Templates
        DiscTemplateSpec(
            id = DiscTemplateId.BLANK_DVD,
            title = "Blank DVD",
            subtitle = "UDF 2.01 / Bridge • 4.7 GB",
            description = "Empty UDF or ISO 9660/UDF Bridge DVD-5 layout with configurable disc capacity.",
            category = DiscTemplateCategory.DVD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.UDF_ONLY,
                includeUdf = true,
                udfRevision = UdfRevision.REV_2_01
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "BLANK_DVD"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.DVD_DATA_DISC,
            title = "DVD Data Disc",
            subtitle = "UDF 2.01 + ISO Bridge • 4.7 GB",
            description = "Universal DVD data disc with UDF 2.01 + ISO 9660 + Joliet compatibility.",
            category = DiscTemplateCategory.DVD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_3,
                includeJoliet = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_2_01
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "DVD_DATA"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.DVD_VIDEO,
            title = "DVD Video",
            subtitle = "VIDEO_TS + AUDIO_TS • UDF 1.02 Bridge",
            description = "DVD-Video folder template with VIDEO_TS/ and AUDIO_TS/ on a UDF 1.02 + ISO 9660 Bridge filesystem.",
            category = DiscTemplateCategory.DVD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.UDF_BRIDGE,
                isoLevel = Iso9660Level.LEVEL_1,
                includeJoliet = false,
                includeUdf = true,
                udfRevision = UdfRevision.REV_1_02
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "DVD_VIDEO",
            complianceNote = "Empty VIDEO_TS/ is a folder template only. Import genuine VIDEO_TS.IFO, .BUP, and .VOB files for DVD-Video playback."
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.BOOTABLE_DVD,
            title = "Bootable DVD",
            subtitle = "El Torito + UDF Bridge • 4.7 GB",
            description = "Bootable DVD image with El Torito boot catalog configuration and ISO/UDF Bridge.",
            category = DiscTemplateCategory.DVD,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_1_02
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "BOOT_DVD"
        ),

        // Special & High-Capacity Templates
        DiscTemplateSpec(
            id = DiscTemplateId.BOOTABLE_DATA_CD,
            title = "Bootable Data CD",
            subtitle = "El Torito + ISO 9660 • 700 MB",
            description = "Bootable 700 MB CD-R preset with El Torito boot catalog support.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors
            ),
            defaultVolumeLabel = "BOOT_CD"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.BOOTABLE_DATA_DVD,
            title = "Bootable Data DVD",
            subtitle = "El Torito + ISO/UDF • 8.5 GB",
            description = "Dual-layer DVD-9 bootable data image supporting large payloads and UEFI/BIOS boot images.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_3,
                includeJoliet = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_1_02
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_9,
                totalSectors = DiscMediaPreset.DVD_9.defaultSectors
            ),
            defaultVolumeLabel = "BOOT_DVD9"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.MIXED_DATA_DISC,
            title = "Mixed Data Disc",
            subtitle = "ISO + Joliet + Rock Ridge + UDF",
            description = "Maximum cross-OS compatibility with Windows, macOS, and Linux POSIX metadata.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_3,
                includeJoliet = true,
                includeRockRidge = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_2_01
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "MIXED_DATA"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.SOFTWARE_INSTALL_DISC,
            title = "Software Installation Disc",
            subtitle = "SETUP/ + DOCS/ + REDIST/",
            description = "Structured installer layout with SETUP/, DOCS/, and REDIST/ folders ready for binaries.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_1_50
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.CD_R_700,
                totalSectors = DiscMediaPreset.CD_R_700.defaultSectors
            ),
            defaultVolumeLabel = "SOFTWARE_SETUP"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.RECOVERY_DISC,
            title = "Recovery Disc",
            subtitle = "BOOT/ + RECOVERY/ + TOOLS/",
            description = "System recovery disc layout with EFI/BIOS boot structure and rescue utilities folders.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
                isoLevel = Iso9660Level.LEVEL_2,
                includeJoliet = true,
                includeUdf = true,
                udfRevision = UdfRevision.REV_1_02
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.DVD_5,
                totalSectors = DiscMediaPreset.DVD_5.defaultSectors
            ),
            defaultVolumeLabel = "RECOVERY_DISC"
        ),
        DiscTemplateSpec(
            id = DiscTemplateId.BLURAY_DATA_DISC,
            title = "Blu-ray Data Disc",
            subtitle = "UDF 2.50 • 25 GB BD-R",
            description = "High-capacity 25 GB Blu-ray data disc using UDF 2.50 Extended File Entries.",
            category = DiscTemplateCategory.SPECIAL,
            defaultFileSystem = FileSystemConfig(
                preset = FileSystemPreset.UDF_ONLY,
                includeUdf = true,
                udfRevision = UdfRevision.REV_2_50
            ),
            defaultCapacity = DiscCapacityConfig(
                mediaPreset = DiscMediaPreset.BLURAY_25,
                totalSectors = DiscMediaPreset.BLURAY_25.defaultSectors
            ),
            defaultVolumeLabel = "BLURAY_25GB"
        )
    )

    fun instantiateTemplateRoot(
        context: Context,
        templateId: DiscTemplateId,
        volumeLabel: String,
        preserveLegacyAutorun: Boolean
    ): DiscFolder {
        return when (templateId) {
            DiscTemplateId.VCD_2_0 -> VcdAuthoringEngine.loadVcdTemplateTree(
                context = context,
                volumeLabel = volumeLabel,
                preserveLegacyAutorunFiles = preserveLegacyAutorun
            )
            DiscTemplateId.SVCD -> folderTree("SVCD", "MPEG2", "EXT", "SEGMENT")
            DiscTemplateId.AUDIO_DATA_CD -> folderTree("AUDIO_TRACKS", "DATA")
            DiscTemplateId.DVD_VIDEO -> folderTree("VIDEO_TS", "AUDIO_TS")
            DiscTemplateId.BOOTABLE_DVD,
            DiscTemplateId.BOOTABLE_DATA_CD,
            DiscTemplateId.BOOTABLE_DATA_DVD -> folderTree("BOOT")
            DiscTemplateId.SOFTWARE_INSTALL_DISC -> folderTree("SETUP", "DOCS", "REDIST")
            DiscTemplateId.RECOVERY_DISC -> folderTree("BOOT", "RECOVERY", "TOOLS")
            else -> DiscFolder(id = "root", name = "ROOT", parentId = null)
        }
    }

    private fun folderTree(vararg names: String): DiscFolder {
        return DiscFolder(
            id = "root",
            name = "ROOT",
            parentId = null,
            children = names.map { name ->
                DiscFolder(
                    id = "dir_${UUID.randomUUID()}",
                    name = name,
                    parentId = "root"
                )
            }
        )
    }
}
