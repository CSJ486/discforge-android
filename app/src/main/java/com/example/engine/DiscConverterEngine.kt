package com.example.engine

import com.example.engine.BinaryPrimitives.SECTOR_SIZE
import com.example.engine.BinaryPrimitives.intToBcd
import com.example.engine.BinaryPrimitives.putU16LE
import com.example.engine.BinaryPrimitives.putU32LE
import com.example.model.DiscConvertFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.charset.StandardCharsets

data class DetectedOpticalImageLayout(
    val detectedFormatLabel: String,
    val physicalSectorSize: Int,
    val userDataOffset: Int,
    val isMode2: Boolean,
    val sectorCount: Long
)

object DiscConverterEngine {

    fun detectInputLayout(
        source: RandomAccessSectorSource,
        filename: String
    ): DetectedOpticalImageLayout {
        val totalBytes = source.totalRawBytes
        val ext = filename.substringAfterLast('.', "").lowercase()
        if (totalBytes < 2048L) {
            return DetectedOpticalImageLayout("Raw Small File (<2KB)", 2048, 0, false, 0L)
        }

        val probe = ByteArray(24)
        source.readRawBytesAt(0L, probe, 0, 24)
        val hasSyncHeader = probe[0] == 0x00.toByte() &&
            (1..10).all { probe[it] == 0xFF.toByte() } &&
            probe[11] == 0x00.toByte()

        if (hasSyncHeader) {
            val isMode2 = probe[15] == 0x02.toByte()
            val userOff = if (isMode2) 24 else 16
            if (totalBytes % 2448L == 0L && (totalBytes % 2352L != 0L || ext == "ccd" || ext == "img")) {
                return DetectedOpticalImageLayout(
                    detectedFormatLabel = if (isMode2) "RAW 2448 Mode 2 + Subchannel" else "RAW 2448 Mode 1 + Subchannel",
                    physicalSectorSize = 2448,
                    userDataOffset = userOff,
                    isMode2 = isMode2,
                    sectorCount = totalBytes / 2448L
                )
            }
            if (totalBytes % 2352L == 0L || ext in listOf("bin", "mdf")) {
                return DetectedOpticalImageLayout(
                    detectedFormatLabel = if (ext == "mdf") {
                        if (isMode2) "MDF Mode 2 (2352 B/sector)" else "MDF Mode 1 (2352 B/sector)"
                    } else {
                        if (isMode2) "BIN Mode 2/XA (2352 B/sector)" else "BIN Mode 1 (2352 B/sector)"
                    },
                    physicalSectorSize = 2352,
                    userDataOffset = userOff,
                    isMode2 = isMode2,
                    sectorCount = totalBytes / 2352L
                )
            }
        }

        if (ext == "bin" && totalBytes % 2352L == 0L) {
            return DetectedOpticalImageLayout(
                detectedFormatLabel = "CD-DA Audio / Raw 2352 BIN",
                physicalSectorSize = 2352,
                userDataOffset = 0,
                isMode2 = false,
                sectorCount = totalBytes / 2352L
            )
        }

        val sectors = (totalBytes + SECTOR_SIZE - 1L) / SECTOR_SIZE
        return DetectedOpticalImageLayout(
            detectedFormatLabel = when (ext) {
                "img" -> "Raw 2048 Optical IMG"
                "iso" -> "Standard ISO 9660 / UDF (.iso)"
                else -> "Standard 2048 B/sector Image"
            },
            physicalSectorSize = SECTOR_SIZE,
            userDataOffset = 0,
            isMode2 = false,
            sectorCount = sectors
        )
    }

    suspend fun convertImage(
        source: RandomAccessSectorSource,
        sourceFilename: String,
        targetFormat: DiscConvertFormat,
        primaryOut: OutputStream,
        sidecarOut: OutputStream?,
        primaryOutputFilename: String,
        onProgress: ((Long, Long) -> Unit)? = null
    ): DetectedOpticalImageLayout = withContext(Dispatchers.IO) {
        val layout = detectInputLayout(source, sourceFilename)
        val totalSectors = layout.sectorCount.coerceAtLeast(1L)
        val srcBuf = ByteArray(layout.physicalSectorSize)
        val user2048 = ByteArray(SECTOR_SIZE)

        for (lba in 0L until totalSectors) {
            currentCoroutineContext().ensureActive()
            srcBuf.fill(0)
            val filePos = lba * layout.physicalSectorSize.toLong()
            val n = source.readRawBytesAt(filePos, srcBuf, 0, layout.physicalSectorSize)
            if (n <= 0) break

            when (targetFormat) {
                DiscConvertFormat.ISO, DiscConvertFormat.IMG_RAW -> {
                    val copyLen = minOf(SECTOR_SIZE, maxOf(0, n - layout.userDataOffset))
                    user2048.fill(0)
                    if (copyLen > 0) {
                        System.arraycopy(srcBuf, layout.userDataOffset, user2048, 0, copyLen)
                    }
                    primaryOut.write(user2048)
                }
                DiscConvertFormat.BIN_CUE, DiscConvertFormat.MDF_MDS -> {
                    if (layout.physicalSectorSize == 2352 && layout.userDataOffset > 0 && n == 2352) {
                        // Already a complete Mode 1 / Mode 2 2352-byte sector frame
                        primaryOut.write(srcBuf, 0, 2352)
                    } else {
                        val copyLen = minOf(SECTOR_SIZE, maxOf(0, n - layout.userDataOffset))
                        user2048.fill(0)
                        if (copyLen > 0) {
                            System.arraycopy(srcBuf, layout.userDataOffset, user2048, 0, copyLen)
                        }
                        val raw2352 = wrapDataSector2352(user2048, lba, layout.isMode2)
                        primaryOut.write(raw2352)
                    }
                }
            }

            if (lba % 128L == 0L || lba == totalSectors - 1L) {
                onProgress?.invoke(lba + 1L, totalSectors)
            }
        }
        primaryOut.flush()

        if (sidecarOut != null) {
            when (targetFormat) {
                DiscConvertFormat.BIN_CUE -> {
                    val modeStr = if (layout.isMode2) "MODE2/2352" else "MODE1/2352"
                    val cue = buildString {
                        appendLine("FILE \"$primaryOutputFilename\" BINARY")
                        appendLine("  TRACK 01 $modeStr")
                        appendLine("    INDEX 01 00:00:00")
                    }
                    sidecarOut.write(cue.toByteArray(StandardCharsets.UTF_8))
                    sidecarOut.flush()
                }
                DiscConvertFormat.MDF_MDS -> {
                    val mdsBytes = buildAlcoholMdsDescriptor(
                        totalSectors = totalSectors,
                        isMode2 = layout.isMode2
                    )
                    sidecarOut.write(mdsBytes)
                    sidecarOut.flush()
                }
                else -> {}
            }
        }

        layout
    }

    private fun wrapDataSector2352(data2048: ByteArray, lba: Long, isMode2: Boolean): ByteArray {
        val raw = ByteArray(2352)
        raw[0] = 0x00
        for (i in 1..10) raw[i] = 0xFF.toByte()
        raw[11] = 0x00
        val totalFrames = (lba + 150L).toInt()
        raw[12] = intToBcd(totalFrames / (75 * 60))
        raw[13] = intToBcd((totalFrames / 75) % 60)
        raw[14] = intToBcd(totalFrames % 75)

        if (isMode2) {
            raw[15] = 0x02
            raw[16] = 0x00; raw[17] = 0x00; raw[18] = 0x08; raw[19] = 0x00
            raw[20] = 0x00; raw[21] = 0x00; raw[22] = 0x08; raw[23] = 0x00
            System.arraycopy(data2048, 0, raw, 24, SECTOR_SIZE)
            putU32LE(raw, 2072, computeEdc(raw, 16, 2056))
        } else {
            raw[15] = 0x01
            System.arraycopy(data2048, 0, raw, 16, SECTOR_SIZE)
            putU32LE(raw, 2064, computeEdc(raw, 0, 2064))
        }
        return raw
    }

    private fun computeEdc(buf: ByteArray, offset: Int, length: Int): Long {
        var edc = 0L
        for (i in 0 until length) {
            edc = edc xor (buf[offset + i].toLong() and 0xFFL)
            repeat(8) {
                edc = if ((edc and 1L) != 0L) (edc ushr 1) xor 0xD8018001L else (edc ushr 1)
            }
        }
        return edc and 0xFFFFFFFFL
    }

    /**
     * Generates a compliant Alcohol 120% v1.4 binary Media Descriptor (.MDS) file
     * matching the accompanying .MDF 2352-byte track image.
     */
    fun buildAlcoholMdsDescriptor(totalSectors: Long, isMode2: Boolean): ByteArray {
        val headerSize = 88
        val sessionSize = 24
        val trackSize = 80
        val extraSize = 8
        val footerSize = 16

        val sessionOffset = headerSize
        val trackOffset = sessionOffset + sessionSize
        val extraOffset = trackOffset + trackSize
        val footerOffset = extraOffset + extraSize
        val totalLen = footerOffset + footerSize

        val mds = ByteArray(totalLen)
        // Signature "MEDIA DESCRIPTOR" (16 bytes) + Version 1.4
        System.arraycopy("MEDIA DESCRIPTOR".toByteArray(StandardCharsets.US_ASCII), 0, mds, 0, 16)
        mds[16] = 0x01 // Major v1
        mds[17] = 0x04 // Minor v4
        putU16LE(mds, 18, 0x0000) // Medium type: CD-ROM / Optical
        putU16LE(mds, 20, 1) // Number of sessions
        putU32LE(mds, 80, sessionOffset.toLong()) // Offset to first session block

        // Session Block (24 bytes)
        val leadOutStart = totalSectors
        putU32LE(mds, sessionOffset + 0, -150L and 0xFFFFFFFFL) // Session start MSF sector
        putU32LE(mds, sessionOffset + 4, leadOutStart) // Session end sector
        putU16LE(mds, sessionOffset + 8, 1) // Session #1
        mds[sessionOffset + 10] = 1 // All blocks count
        mds[sessionOffset + 11] = 0 // Non-data blocks count
        putU16LE(mds, sessionOffset + 12, 1) // First track #
        putU16LE(mds, sessionOffset + 14, 1) // Last track #
        putU32LE(mds, sessionOffset + 16, trackOffset.toLong()) // Offset to track blocks

        // Track Block #1 (80 bytes)
        mds[trackOffset + 0] = if (isMode2) 0xEC.toByte() else 0xA9.toByte() // Mode 2 or Mode 1
        mds[trackOffset + 1] = 0x00 // Subchannel: none
        mds[trackOffset + 2] = 0x14 // Adr/Control (Data track)
        mds[trackOffset + 4] = 0x01 // Point (Track 1)
        mds[trackOffset + 9] = 0x00 // Min
        mds[trackOffset + 10] = 0x02 // Sec (00:02:00 start)
        mds[trackOffset + 11] = 0x00 // Frame
        putU32LE(mds, trackOffset + 12, extraOffset.toLong())
        putU16LE(mds, trackOffset + 16, 2352) // Sector size = 2352
        putU32LE(mds, trackOffset + 28, 0L) // Start sector
        putU32LE(mds, trackOffset + 32, 0L) // Start offset in .mdf
        putU32LE(mds, trackOffset + 36, 1L) // Number of files
        putU32LE(mds, trackOffset + 40, footerOffset.toLong()) // Offset to footer

        // Track Extra Block (8 bytes: pregap=150, length=totalSectors)
        putU32LE(mds, extraOffset + 0, 150L)
        putU32LE(mds, extraOffset + 4, totalSectors)

        // Footer Block (16 bytes: filename offset / MDF signature flag)
        putU32LE(mds, footerOffset + 0, 0L)
        putU32LE(mds, footerOffset + 4, 0L)
        return mds
    }
}
