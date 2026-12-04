package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.*
import com.example.model.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("DiscForge", appName)
    }

    @Test
    fun `vcd template archive preserves exact directory hierarchy and builds valid iso`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vcdRoot = VcdAuthoringEngine.loadVcdTemplateTree(
            context = context,
            volumeLabel = "TEST_VCD",
            preserveLegacyAutorunFiles = true
        )

        val topNames = vcdRoot.children.map { it.name }.toSet()
        assertTrue(topNames.containsAll(setOf("VCD", "EXT", "MPEGAV", "SEGMENT", "CDI", "AUTORUN.INF", "VCD_PLAY.EXE", "desktop.ini")))

        val vcdFolder = vcdRoot.children.filterIsInstance<DiscFolder>().first { it.name == "VCD" }
        val vcdFiles = vcdFolder.children.map { it.name }.toSet()
        assertTrue(vcdFiles.containsAll(setOf("ENTRIES.VCD", "INFO.VCD", "LOT.VCD", "PSD.VCD")))

        val extFolder = vcdRoot.children.filterIsInstance<DiscFolder>().first { it.name == "EXT" }
        val extFiles = extFolder.children.map { it.name }.toSet()
        assertTrue(extFiles.containsAll(setOf("LOT_X.VCD", "PSD_X.VCD", "SCANDATA.DAT")))

        // Verify toggling legacy autorun files excludes them
        val cleanVcdRoot = VcdAuthoringEngine.loadVcdTemplateTree(
            context = context,
            volumeLabel = "TEST_VCD",
            preserveLegacyAutorunFiles = false
        )
        val cleanTopNames = cleanVcdRoot.children.map { it.name }.toSet()
        assertFalse(cleanTopNames.contains("VCD_PLAY.EXE"))
        assertFalse(cleanTopNames.contains("AUTORUN.INF"))

        // Build actual VCD ISO image from the template tree
        val outFile = File(tempFolder.root, "vcd_template.iso")
        val writer = DiscImageWriterEngine(ContentStreamResolver(context))
        FileOutputStream(outFile).use { os ->
            val progress = writer.writeImage(
                root = vcdRoot,
                fsConfig = FileSystemConfig(
                    preset = FileSystemPreset.ISO_9660,
                    isoLevel = Iso9660Level.LEVEL_1,
                    includeJoliet = false
                ),
                capacityConfig = DiscCapacityConfig(),
                metadata = DiscMetadata(volumeLabel = "TEST_VCD"),
                bootConfig = BootConfig(),
                outputStream = os
            ).toList()
            assertTrue(progress.last().isCompleted)
        }

        val reader = IsoImageReader()
        reader.openLocalFile(outFile).use { src ->
            val inspected = reader.inspectImage(src, outFile.name, "")
            assertTrue(inspected.integrity.isValid)
            assertTrue(inspected.entries.any { it.path == "/VCD/INFO.VCD" })
            assertTrue(inspected.entries.any { it.path == "/EXT/SCANDATA.DAT" })
        }
    }
}
