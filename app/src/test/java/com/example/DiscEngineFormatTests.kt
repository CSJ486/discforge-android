package com.example

import com.example.engine.*
import com.example.model.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class DiscEngineFormatTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildSampleTree(): Pair<DiscFolder, Map<String, ByteArray>> {
        val payloadA = "DiscForge ISO9660 Payload Alpha\n".repeat(120).toByteArray()
        val payloadB = ByteArray(16_384) { (it * 31 and 0xFF).toByte() }
        val payloadC = "Unicode Joliet & UDF Nested File Content!".toByteArray()

        val subFolder = DiscFolder(
            id = "sub1",
            name = "Documents & Media",
            parentId = "root",
            children = listOf(
                DiscFile(
                    id = "f3",
                    name = "Long Mixed-Case Report (2026) — Résumé.txt",
                    parentId = "sub1",
                    source = FileContentSource.InMemoryBytes(payloadC)
                )
            )
        )

        val root = DiscFolder(
            id = "root",
            name = "ROOT",
            parentId = null,
            children = listOf(
                subFolder,
                DiscFile(
                    id = "f1",
                    name = "README.TXT",
                    parentId = "root",
                    source = FileContentSource.InMemoryBytes(payloadA)
                ),
                DiscFile(
                    id = "f2",
                    name = "BINARY.BIN",
                    parentId = "root",
                    source = FileContentSource.InMemoryBytes(payloadB)
                )
            )
        )

        return root to mapOf(
            "README.TXT" to payloadA,
            "BINARY.BIN" to payloadB,
            "Long Mixed-Case Report (2026) — Résumé.txt" to payloadC
        )
    }

    @Test
    fun `iso9660 level 1 creation, inspection, and byte-exact extraction`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        val isoFile = File(tempFolder.root, "iso9660_l1.iso")
        val fsConfig = FileSystemConfig(
            preset = FileSystemPreset.ISO_9660,
            isoLevel = Iso9660Level.LEVEL_1,
            includeJoliet = false,
            includeUdf = false
        )
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            val progressList = writer.writeImage(
                root = root,
                fsConfig = fsConfig,
                capacityConfig = DiscCapacityConfig(mediaPreset = DiscMediaPreset.CD_R_700),
                metadata = DiscMetadata(volumeLabel = "ISO_L1_TEST"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
            assertTrue(progressList.last().isCompleted)
        }

        val reader = IsoImageReader()
        reader.openLocalFile(isoFile).use { src ->
            val info = reader.inspectImage(src, isoFile.name, isoFile.toURI().toString())
            assertTrue(info.integrity.isValid)
            assertEquals("ISO_L1_TEST", info.volumeLabel)
            assertEquals(3, info.fileCount)
            assertEquals(1, info.directoryCount)

            val readmeEntry = info.entries.first { it.name == "README.TXT" }
            val out = ByteArrayOutputStream()
            reader.extractEntryToStream(src, readmeEntry, out)
            assertArrayEquals(payloads["README.TXT"], out.toByteArray())

            val binEntry = info.entries.first { it.name == "BINARY.BIN" }
            val binOut = ByteArrayOutputStream()
            reader.extractEntryToStream(src, binEntry, binOut)
            assertArrayEquals(payloads["BINARY.BIN"], binOut.toByteArray())
        }
    }

    @Test
    fun `joliet unicode creation preserves long mixed-case unicode filenames`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        val isoFile = File(tempFolder.root, "joliet.iso")
        val fsConfig = FileSystemConfig(
            preset = FileSystemPreset.ISO_9660_JOLIET,
            isoLevel = Iso9660Level.LEVEL_2,
            includeJoliet = true
        )
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = fsConfig,
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "JOLIET_DISC"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        reader.openLocalFile(isoFile).use { src ->
            val info = reader.inspectImage(src, isoFile.name, "")
            assertTrue(info.integrity.isValid)
            assertTrue(info.hasJoliet)
            val longEntry = info.entries.firstOrNull { it.name == "Long Mixed-Case Report (2026) — Résumé.txt" }
            assertNotNull("Expected Joliet Unicode filename", longEntry)

            val out = ByteArrayOutputStream()
            reader.extractEntryToStream(src, longEntry!!, out)
            assertArrayEquals(payloads["Long Mixed-Case Report (2026) — Résumé.txt"], out.toByteArray())
        }
    }

    @Test
    fun `rock ridge extension embeds SUSP SP and NM entries`() = runBlocking {
        val (root, _) = buildSampleTree()
        val isoFile = File(tempFolder.root, "rockridge.iso")
        val fsConfig = FileSystemConfig(
            preset = FileSystemPreset.ISO_9660,
            isoLevel = Iso9660Level.LEVEL_2,
            includeJoliet = false,
            includeRockRidge = true
        )
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = fsConfig,
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "RR_DISC"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        reader.openLocalFile(isoFile).use { src ->
            val info = reader.inspectImage(src, isoFile.name, "")
            assertTrue(info.integrity.isValid)
            assertTrue(info.hasRockRidge)
            assertTrue(info.entries.any { it.name == "Documents & Media" })
        }
    }

    @Test
    fun `udf 201 and udf 250 creation and reader verification`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        for (rev in listOf(UdfRevision.REV_1_02, UdfRevision.REV_2_01, UdfRevision.REV_2_50)) {
            val isoFile = File(tempFolder.root, "udf_${rev.name}.iso")
            val fsConfig = FileSystemConfig(
                preset = FileSystemPreset.UDF_ONLY,
                includeUdf = true,
                udfRevision = rev
            )
            val writer = DiscImageWriterEngine(ContentStreamResolver(null))
            FileOutputStream(isoFile).use { os ->
                writer.writeImage(
                    root = root,
                    fsConfig = fsConfig,
                    capacityConfig = DiscCapacityConfig(mediaPreset = DiscMediaPreset.DVD_5),
                    metadata = DiscMetadata(volumeLabel = "UDF_${rev.name}"),
                    bootConfig = BootConfig(),
                    outputStream = os
                ).toList()
            }

            val reader = IsoImageReader()
            reader.openLocalFile(isoFile).use { src ->
                val info = reader.inspectImage(src, isoFile.name, "")
                assertTrue("Integrity failed for $rev: ${info.integrity.warnings}", info.integrity.isValid)
                assertEquals(rev.label, info.udfRevision)
                assertEquals(3, info.fileCount)

                val nested = info.entries.first { it.name == "Long Mixed-Case Report (2026) — Résumé.txt" }
                val out = ByteArrayOutputStream()
                reader.extractEntryToStream(src, nested, out)
                assertArrayEquals(payloads["Long Mixed-Case Report (2026) — Résumé.txt"], out.toByteArray())
            }
        }
    }

    @Test
    fun `hybrid iso9660 plus joliet plus udf bridge image shares data sectors validly`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        val isoFile = File(tempFolder.root, "hybrid_bridge.iso")
        val fsConfig = FileSystemConfig(
            preset = FileSystemPreset.ISO_9660_JOLIET_UDF,
            isoLevel = Iso9660Level.LEVEL_3,
            includeJoliet = true,
            includeUdf = true,
            udfRevision = UdfRevision.REV_1_02
        )
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = fsConfig,
                capacityConfig = DiscCapacityConfig(mediaPreset = DiscMediaPreset.DVD_5),
                metadata = DiscMetadata(volumeLabel = "HYBRID_BRIDGE"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        reader.openLocalFile(isoFile).use { src ->
            val info = reader.inspectImage(src, isoFile.name, "")
            assertTrue("Bridge integrity failed: ${info.integrity.warnings}", info.integrity.isValid)
            assertTrue(info.hasJoliet)
            assertEquals("UDF 1.02", info.udfRevision)
            assertEquals(3, info.fileCount)

            val binEntry = info.entries.first { it.name == "BINARY.BIN" }
            val out = ByteArrayOutputStream()
            reader.extractEntryToStream(src, binEntry, out)
            assertArrayEquals(payloads["BINARY.BIN"], out.toByteArray())
        }
    }

    @Test
    fun `el torito bootable iso writes valid boot catalog`() = runBlocking {
        val (root, _) = buildSampleTree()
        val bootPayload = ByteArray(4096) { 0x90.toByte() }
        val isoFile = File(tempFolder.root, "bootable.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660_JOLIET),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "BOOT_TEST"),
                bootConfig = BootConfig(
                    enabled = true,
                    bootImageName = "isolinux.bin",
                    bootImageSource = FileContentSource.InMemoryBytes(bootPayload),
                    bootImageSize = bootPayload.size.toLong(),
                    emulationType = BootEmulationType.NO_EMULATION,
                    sectorsToLoad = 4
                ),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        reader.openLocalFile(isoFile).use { src ->
            val info = reader.inspectImage(src, isoFile.name, "")
            assertTrue(info.integrity.isValid)
            assertTrue(info.isBootable)
            assertNotNull(info.bootDetails)
        }
    }

    @Test
    fun `bin cue raw 2352 sector output is readable and generates cue sheet`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        val binFile = File(tempFolder.root, "vcd_mode2.bin")
        val cueOut = ByteArrayOutputStream()
        val fsConfig = FileSystemConfig(
            preset = FileSystemPreset.ISO_9660,
            isoLevel = Iso9660Level.LEVEL_1,
            includeJoliet = false,
            outputFormat = OutputImageFormat.BIN_CUE,
            sectorMode = SectorMode.MODE_2_FORM_1_2048
        )
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(binFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = fsConfig,
                capacityConfig = DiscCapacityConfig(sectorMode = SectorMode.MODE_2_FORM_1_2048),
                metadata = DiscMetadata(volumeLabel = "RAW_BIN"),
                bootConfig = BootConfig(),
                outputStream = os,
                cueOutputStream = cueOut,
                binFilenameForCue = "vcd_mode2.bin"
            ).toList()
        }

        val cueStr = cueOut.toString()
        assertTrue(cueStr.contains("FILE \"vcd_mode2.bin\" BINARY"))
        assertTrue(cueStr.contains("MODE2/2352"))
        assertEquals(0L, binFile.length() % 2352L)

        val reader = IsoImageReader()
        reader.openLocalFile(binFile).use { src ->
            assertTrue(src.isRaw2352)
            val info = reader.inspectImage(src, binFile.name, "")
            assertTrue(info.integrity.isValid)
            val readme = info.entries.first { it.name == "README.TXT" }
            val extracted = ByteArrayOutputStream()
            reader.extractEntryToStream(src, readme, extracted)
            assertArrayEquals(payloads["README.TXT"], extracted.toByteArray())
        }
    }

    @Test
    fun `capacity calculator distinguishes nominal disc size from unpadded output size`() {
        val emptyRoot = DiscFolder(id = "root", name = "ROOT", parentId = null)
        val dvdUnpadded = CapacityCalculator.calculate(
            root = emptyRoot,
            fsConfig = FileSystemConfig(preset = FileSystemPreset.UDF_ONLY, includeUdf = true),
            capacityConfig = DiscCapacityConfig(mediaPreset = DiscMediaPreset.DVD_5, fullCapacityPadding = false),
            bootConfig = BootConfig()
        )
        assertTrue("Unpadded empty DVD should be < 2 MB", dvdUnpadded.estimatedImageBytes < 2L * 1024L * 1024L)
        assertEquals(DiscMediaPreset.DVD_5.defaultSectors * 2048L, dvdUnpadded.totalCapacityBytes)

        val dvdPadded = CapacityCalculator.calculate(
            root = emptyRoot,
            fsConfig = FileSystemConfig(preset = FileSystemPreset.UDF_ONLY, includeUdf = true),
            capacityConfig = DiscCapacityConfig(mediaPreset = DiscMediaPreset.DVD_5, fullCapacityPadding = true),
            bootConfig = BootConfig()
        )
        assertEquals(DiscMediaPreset.DVD_5.defaultSectors * 2048L, dvdPadded.estimatedImageBytes)
    }

    @Test
    fun `filename validator detects collisions and level 1 conversions`() {
        val root = DiscFolder(
            id = "root",
            name = "ROOT",
            parentId = null,
            children = listOf(
                DiscFile("1", "my document.txt", "root", source = FileContentSource.InMemoryBytes(ByteArray(10))),
                DiscFile("2", "my_docum.txt", "root", source = FileContentSource.InMemoryBytes(ByteArray(10)))
            )
        )
        val issues = FilenameValidator.validateTree(
            root,
            FileSystemConfig(preset = FileSystemPreset.ISO_9660, isoLevel = Iso9660Level.LEVEL_1, includeJoliet = false)
        )
        assertTrue(issues.any { it.severity == ValidationSeverity.WARNING })
    }

    @Test
    fun `vcd template archive preserves exact directory hierarchy and builds valid iso`() = runBlocking {
        val zipFile = listOf(
            File("src/main/assets/templates/vcd_template.zip"),
            File("app/src/main/assets/templates/vcd_template.zip")
        ).first { it.exists() }

        val vcdRoot = zipFile.inputStream().use { ins ->
            VcdAuthoringEngine.loadVcdTemplateFromStream(ins, "TEST_VCD", preserveLegacyAutorunFiles = true)
        }
        assertTrue("VCD template archive should not be empty", vcdRoot.children.isNotEmpty())
        val topNamesUpper = vcdRoot.children.map { it.name.uppercase() }.toSet()
        assertTrue("Expected VCD directory in template archive, found: $topNamesUpper", "VCD" in topNamesUpper)

        val cleanVcdRoot = zipFile.inputStream().use { ins ->
            VcdAuthoringEngine.loadVcdTemplateFromStream(ins, "TEST_VCD", preserveLegacyAutorunFiles = false)
        }
        assertFalse(
            cleanVcdRoot.children.any {
                it.name.equals("VCD_PLAY.EXE", ignoreCase = true) ||
                    it.name.equals("AUTORUN.INF", ignoreCase = true)
            }
        )

        val outFile = File(tempFolder.root, "vcd_template.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(outFile).use { os ->
            val progress = writer.writeImage(
                root = vcdRoot,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660, isoLevel = Iso9660Level.LEVEL_1, includeJoliet = false),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "TEST_VCD"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
            assertTrue(progress.last().isCompleted)
        }

        val reader = IsoImageReader()
        reader.openLocalFile(outFile).use { src ->
            val info = reader.inspectImage(src, outFile.name, "")
            assertTrue(info.integrity.isValid)
            assertTrue(info.entries.any { it.path.equals("/VCD/INFO.VCD", ignoreCase = true) })
        }
    }

    @Test
    fun `vcd authoring engine unwraps root folder and handles canonical 8-entry vcd structure`() = runBlocking {
        val baos = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            fun addDir(path: String) {
                zos.putNextEntry(java.util.zip.ZipEntry(path))
                zos.closeEntry()
            }
            fun addFile(path: String, data: ByteArray) {
                zos.putNextEntry(java.util.zip.ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
            addDir("VCD_Wrapper/VCD/")
            addDir("VCD_Wrapper/EXT/")
            addDir("VCD_Wrapper/MPEGAV/")
            addDir("VCD_Wrapper/SEGMENT/")
            addDir("VCD_Wrapper/CDI/")
            addFile("VCD_Wrapper/VCD/INFO.VCD", ByteArray(2048))
            addFile("VCD_Wrapper/VCD/ENTRIES.VCD", ByteArray(2048))
            addFile("VCD_Wrapper/EXT/SCANDATA.DAT", ByteArray(2048))
            addFile("VCD_Wrapper/AUTORUN.INF", "[autorun]\n".toByteArray())
            addFile("VCD_Wrapper/VCD_PLAY.EXE", "PLACEHOLDER".toByteArray())
            addFile("VCD_Wrapper/desktop.ini", "[.ShellClassInfo]\n".toByteArray())
        }
        val zipBytes = baos.toByteArray()

        val withLegacy = VcdAuthoringEngine.loadVcdTemplateFromStream(
            zipBytes.inputStream(),
            "CANON_VCD",
            preserveLegacyAutorunFiles = true
        )
        val topNames = withLegacy.children.map { it.name }.toSet()
        assertTrue(topNames.containsAll(setOf("VCD", "EXT", "MPEGAV", "SEGMENT", "CDI", "AUTORUN.INF", "VCD_PLAY.EXE", "desktop.ini")))

        val withoutLegacy = VcdAuthoringEngine.loadVcdTemplateFromStream(
            zipBytes.inputStream(),
            "CANON_VCD",
            preserveLegacyAutorunFiles = false
        )
        assertFalse(withoutLegacy.children.any { it.name == "AUTORUN.INF" || it.name == "VCD_PLAY.EXE" || it.name == "desktop.ini" })

        val outFile = File(tempFolder.root, "canon_vcd.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(outFile).use { os ->
            val progress = writer.writeImage(
                root = withLegacy,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660, isoLevel = Iso9660Level.LEVEL_1, includeJoliet = false),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "CANON_VCD"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
            assertTrue(progress.last().isCompleted)
        }

        val reader = IsoImageReader()
        reader.openLocalFile(outFile).use { src ->
            val info = reader.inspectImage(src, outFile.name, "")
            assertTrue(info.integrity.isValid)
            assertTrue(info.entries.any { it.path == "/VCD/INFO.VCD" })
            assertTrue(info.entries.any { it.path == "/EXT/SCANDATA.DAT" })
        }
    }

    @Test
    fun `custom capacity presets support cd dvd and blu-ray configurations`() {
        val emptyRoot = DiscFolder(id = "root", name = "ROOT", parentId = null)
        val presets = listOf(
            DiscMediaPreset.CUSTOM_CD to 409_600L,      // 800 MiB CD
            DiscMediaPreset.CUSTOM_DVD to 2_500_000L,   // ~4.76 GiB DVD
            DiscMediaPreset.CUSTOM_BLURAY to 24_438_784L // ~46.6 GiB BD-DL
        )
        presets.forEach { (preset, sectors) ->
            val cfg = DiscCapacityConfig(
                mediaPreset = preset,
                totalSectors = sectors,
                sectorMode = SectorMode.MODE_1_2048,
                fullCapacityPadding = false
            )
            val stats = CapacityCalculator.calculate(
                root = emptyRoot,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660_JOLIET),
                capacityConfig = cfg,
                bootConfig = BootConfig()
            )
            assertEquals(sectors * 2048L, stats.totalCapacityBytes)
            assertTrue(stats.availableCapacityBytes > 0L)
            assertTrue(stats.estimatedImageBytes < 2L * 1024L * 1024L)
        }
    }

    @Test
    fun `iso image reader computes accurate md5 sha1 and sha256 checksums`() = runBlocking {
        val (root, _) = buildSampleTree()
        val isoFile = File(tempFolder.root, "checksum_test.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(isoFile).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660_JOLIET),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "HASH_TEST"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        val result = reader.computeChecksums(isoFile)
        val rawBytes = isoFile.readBytes()

        fun expectedHash(alg: String): String =
            java.security.MessageDigest.getInstance(alg)
                .digest(rawBytes)
                .joinToString("") { "%02x".format(it) }

        assertEquals(isoFile.length(), result.byteCount)
        assertEquals(32, result.md5.length)
        assertEquals(40, result.sha1.length)
        assertEquals(64, result.sha256.length)
        assertEquals(expectedHash("MD5"), result.md5)
        assertEquals(expectedHash("SHA-1"), result.sha1)
        assertEquals(expectedHash("SHA-256"), result.sha256)
    }

    @Test
    fun `local iso extent slice remasters existing iso cleanly with bit-exact payloads`() = runBlocking {
        val (root, payloads) = buildSampleTree()
        val originalIso = File(tempFolder.root, "original.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(null))
        FileOutputStream(originalIso).use { os ->
            writer.writeImage(
                root = root,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660_JOLIET),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "ORIG_DISC"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
        }

        val reader = IsoImageReader()
        val info = reader.openLocalFile(originalIso).use { src ->
            reader.inspectImage(src, originalIso.name, "")
        }

        val readmeEntry = info.entries.first { it.name == "README.TXT" }
        val nestedEntry = info.entries.first { it.name == "Long Mixed-Case Report (2026) — Résumé.txt" }
        val extraPayload = "Added during re-mastering workflow".toByteArray()

        val remasteredRoot = DiscFolder(
            id = "root",
            name = "ROOT",
            parentId = null,
            children = listOf(
                DiscFile(
                    id = "s1",
                    name = readmeEntry.name,
                    parentId = "root",
                    source = FileContentSource.LocalIsoExtentSlice(
                        filePath = originalIso.absolutePath,
                        extentLba = readmeEntry.extentLba,
                        sizeBytes = readmeEntry.sizeBytes
                    )
                ),
                DiscFile(
                    id = "s2",
                    name = nestedEntry.name,
                    parentId = "root",
                    source = FileContentSource.LocalIsoExtentSlice(
                        filePath = originalIso.absolutePath,
                        extentLba = nestedEntry.extentLba,
                        sizeBytes = nestedEntry.sizeBytes
                    )
                ),
                DiscFile(
                    id = "added",
                    name = "ADDED.TXT",
                    parentId = "root",
                    source = FileContentSource.InMemoryBytes(extraPayload)
                )
            )
        )

        val remasteredIso = File(tempFolder.root, "remastered.iso")
        FileOutputStream(remasteredIso).use { os ->
            val progress = writer.writeImage(
                root = remasteredRoot,
                fsConfig = FileSystemConfig(preset = FileSystemPreset.ISO_9660_JOLIET),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "REMASTERED"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
            assertTrue(progress.last().isCompleted)
        }

        reader.openLocalFile(remasteredIso).use { src ->
            val info2 = reader.inspectImage(src, remasteredIso.name, "")
            assertTrue(info2.integrity.isValid)
            assertEquals("REMASTERED", info2.volumeLabel)
            assertEquals(3, info2.fileCount)

            val outReadme = ByteArrayOutputStream()
            reader.extractEntryToStream(src, info2.entries.first { it.name == "README.TXT" }, outReadme)
            assertArrayEquals(payloads["README.TXT"], outReadme.toByteArray())

            val outNested = ByteArrayOutputStream()
            reader.extractEntryToStream(src, info2.entries.first { it.name == "Long Mixed-Case Report (2026) — Résumé.txt" }, outNested)
            assertArrayEquals(payloads["Long Mixed-Case Report (2026) — Résumé.txt"], outNested.toByteArray())

            val outAdded = ByteArrayOutputStream()
            reader.extractEntryToStream(src, info2.entries.first { it.name == "ADDED.TXT" }, outAdded)
            assertArrayEquals(extraPayload, outAdded.toByteArray())
        }
    }
}

