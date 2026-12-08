package com.example.engine

import com.example.engine.BinaryPrimitives.SECTOR_SIZE
import com.example.engine.BinaryPrimitives.computeEdc
import com.example.engine.BinaryPrimitives.intToBcd
import com.example.engine.BinaryPrimitives.putU16LE
import com.example.engine.BinaryPrimitives.putU32LE
import com.example.model.ChdImageHeaderInfo
import com.example.model.ConverterSectorOverride
import com.example.model.DiscConversionOptions
import com.example.model.DiscConversionReport
import com.example.model.DiscConvertFormat
import com.example.model.DiscTrackDescriptor
import com.example.model.ParsedCueOrCcdSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.BufferedOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32

data class DetectedOpticalImageLayout(
    val detectedFormatLabel: String,
    val physicalSectorSize: Int,
    val userDataOffset: Int,
    val isMode2: Boolean,
    val sectorCount: Long,
    val isChd: Boolean = false,
    val isDescriptorOnly: Boolean = false,
    val chdInfo: ChdImageHeaderInfo? = null,
    val tracks: List<DiscTrackDescriptor> = emptyList(),
    val subchannelBytes: Int = 0
)

data class DiscConversionOutcome(
    val detectedLayout: DetectedOpticalImageLayout,
    val report: DiscConversionReport
)

private class DigestCountingOutputStream(
    out: OutputStream,
    private val computeHashes: Boolean
) : FilterOutputStream(out) {
    var bytesWritten: Long = 0L
        private set
    private val sha1 = if (computeHashes) MessageDigest.getInstance("SHA-1") else null
    private val crc32 = if (computeHashes) CRC32() else null

    override fun write(b: Int) {
        out.write(b)
        bytesWritten++
        if (computeHashes) {
            val byteVal = byteArrayOf(b.toByte())
            sha1?.update(byteVal, 0, 1)
            crc32?.update(b)
        }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        bytesWritten += len.toLong()
        if (computeHashes && len > 0) {
            sha1?.update(b, off, len)
            crc32?.update(b, off, len)
        }
    }

    fun sha1HexOrNull(): String? = sha1?.digest()?.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
    fun crc32HexOrNull(): String? = crc32?.let { "%08X".format(Locale.US, it.value) }
}

object DiscConverterEngine {

    fun detectInputLayout(
        source: RandomAccessSectorSource,
        filename: String,
        attachedSheet: ParsedCueOrCcdSheet? = null
    ): DetectedOpticalImageLayout {
        val totalBytes = source.totalRawBytes
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)

        if (ext in listOf("ccd", "cue", "mds") && totalBytes in 1L..(1024L * 1024L)) {
            return DetectedOpticalImageLayout(
                detectedFormatLabel = when (ext) {
                    "ccd" -> "CloneCD Descriptor (.ccd)"
                    "cue" -> "CUE Sheet Descriptor (.cue)"
                    else -> "Media Descriptor (.mds)"
                },
                physicalSectorSize = 2352,
                userDataOffset = 16,
                isMode2 = false,
                sectorCount = 0L,
                isDescriptorOnly = true,
                tracks = attachedSheet?.tracks ?: emptyList()
            )
        }

        if (totalBytes >= 108L) {
            val magicProbe = ByteArray(16)
            source.readRawBytesAt(0L, magicProbe, 0, 16)
            if (ChdCodecEngine.isChdHeader(magicProbe)) {
                val chdInfo = ChdCodecEngine.inspectChd(source)
                if (chdInfo != null) {
                    val isRaw = chdInfo.unitBytes >= 2352
                    val firstTrackMode2 = chdInfo.tracks.any { it.isMode2 }
                    var probedOffset = if (isRaw) (if (firstTrackMode2) 24 else 16) else 0
                    var probedMode2 = firstTrackMode2
                    if (chdInfo.isReadableCodec && isRaw && chdInfo.totalFrames > 0L) {
                        runCatching {
                            ChdCodecEngine.openChdAsSectorSource(source).use { chdSrc ->
                                val frameProbe = ByteArray(24)
                                chdSrc.readRawBytesAt(0L, frameProbe, 0, 24)
                                val hasSync = frameProbe[0] == 0x00.toByte() &&
                                    (1..10).all { frameProbe[it] == 0xFF.toByte() } &&
                                    frameProbe[11] == 0x00.toByte()
                                if (hasSync) {
                                    probedMode2 = frameProbe[15] == 0x02.toByte()
                                    probedOffset = if (probedMode2) 24 else 16
                                } else if (chdInfo.tracks.firstOrNull()?.isAudio == true) {
                                    probedOffset = 0
                                }
                            }
                        }
                    }
                    return DetectedOpticalImageLayout(
                        detectedFormatLabel = "MAME CHD v${chdInfo.version} (${chdInfo.compressionLabel})",
                        physicalSectorSize = if (isRaw) 2352 else SECTOR_SIZE,
                        userDataOffset = probedOffset,
                        isMode2 = probedMode2,
                        sectorCount = chdInfo.totalFrames,
                        isChd = true,
                        chdInfo = chdInfo,
                        tracks = chdInfo.tracks,
                        subchannelBytes = if (chdInfo.unitBytes == 2448) 96 else 0
                    )
                }
            }
        }

        if (totalBytes < 2048L) {
            return DetectedOpticalImageLayout("Raw Small File (<2KB)", 2048, 0, false, 0L)
        }

        val probe = ByteArray(24)
        source.readRawBytesAt(0L, probe, 0, 24)
        val hasSyncHeader = probe[0] == 0x00.toByte() &&
            (1..10).all { probe[it] == 0xFF.toByte() } &&
            probe[11] == 0x00.toByte()

        val sheetTracks = attachedSheet?.tracks.orEmpty()
        val sheetMode2 = sheetTracks.firstOrNull()?.isMode2 ?: false

        if (hasSyncHeader) {
            val isMode2 = probe[15] == 0x02.toByte() || sheetMode2
            val userOff = if (probe[15] == 0x02.toByte()) 24 else 16
            if (totalBytes % 2448L == 0L && (totalBytes % 2352L != 0L || ext == "ccd" || ext == "img")) {
                return DetectedOpticalImageLayout(
                    detectedFormatLabel = if (isMode2) "CloneCD RAW 2448 Mode 2 + Subchannel" else "CloneCD RAW 2448 Mode 1 + Subchannel",
                    physicalSectorSize = 2448,
                    userDataOffset = userOff,
                    isMode2 = isMode2,
                    sectorCount = totalBytes / 2448L,
                    tracks = sheetTracks,
                    subchannelBytes = 96
                )
            }
            if (totalBytes % 2352L == 0L || ext in listOf("bin", "mdf", "img")) {
                val label = when (ext) {
                    "mdf" -> if (isMode2) "MDF Mode 2 (2352 B/sector)" else "MDF Mode 1 (2352 B/sector)"
                    "img" -> if (isMode2) "CloneCD .IMG Mode 2 (2352 B/sector)" else "CloneCD .IMG Mode 1 (2352 B/sector)"
                    else -> if (isMode2) "BIN Mode 2/XA (2352 B/sector)" else "BIN Mode 1 (2352 B/sector)"
                }
                return DetectedOpticalImageLayout(
                    detectedFormatLabel = label,
                    physicalSectorSize = 2352,
                    userDataOffset = userOff,
                    isMode2 = isMode2,
                    sectorCount = totalBytes / 2352L,
                    tracks = sheetTracks
                )
            }
        }

        if ((ext == "bin" || ext == "img") && totalBytes % 2352L == 0L && (attachedSheet != null || ext == "bin")) {
            val tracks = sheetTracks.ifEmpty {
                listOf(
                    DiscTrackDescriptor(
                        trackNumber = 1,
                        modeLabel = "AUDIO",
                        sectorSize = 2352,
                        startLba = 0L,
                        frameCount = totalBytes / 2352L,
                        isAudio = true
                    )
                )
            }
            return DetectedOpticalImageLayout(
                detectedFormatLabel = if (ext == "img") "CloneCD Raw 2352 .IMG (Audio/Data)" else "CD-DA Audio / Raw 2352 BIN",
                physicalSectorSize = 2352,
                userDataOffset = 0,
                isMode2 = sheetMode2,
                sectorCount = totalBytes / 2352L,
                tracks = tracks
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
            isMode2 = sheetMode2,
            sectorCount = sectors,
            tracks = sheetTracks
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
    ): DetectedOpticalImageLayout {
        return convertImageWithReport(
            source = source,
            sourceFilename = sourceFilename,
            targetFormat = targetFormat,
            primaryOut = primaryOut,
            sidecarOut = sidecarOut,
            primaryOutputFilename = primaryOutputFilename,
            onProgress = onProgress
        ).detectedLayout
    }

    suspend fun convertImageWithReport(
        source: RandomAccessSectorSource,
        sourceFilename: String,
        targetFormat: DiscConvertFormat,
        primaryOut: OutputStream,
        sidecarOut: OutputStream?,
        primaryOutputFilename: String,
        sidecarOutputFilename: String? = null,
        attachedSheet: ParsedCueOrCcdSheet? = null,
        options: DiscConversionOptions = DiscConversionOptions(),
        cacheDir: File? = null,
        onProgress: ((Long, Long) -> Unit)? = null
    ): DiscConversionOutcome = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val layout = detectInputLayout(source, sourceFilename, attachedSheet)
        if (layout.isDescriptorOnly) {
            throw IllegalStateException("'$sourceFilename' is a descriptor sheet. Select its paired .img / .bin optical data file first.")
        }

        val effectiveSource: RandomAccessSectorSource = if (layout.isChd) {
            ChdCodecEngine.openChdAsSectorSource(source)
        } else {
            source
        }

        try {
            val effectiveSectorSize = if (layout.isChd) {
                (effectiveSource as ChdCodecEngine.ChdSectorSource).exportedSectorSize
            } else {
                layout.physicalSectorSize
            }
            val effectiveIsMode2 = when (options.sectorOverride) {
                ConverterSectorOverride.AUTO -> layout.isMode2
                ConverterSectorOverride.MODE_1 -> false
                ConverterSectorOverride.MODE_2_XA -> true
            }
            val totalSectors = layout.sectorCount.coerceAtLeast(1L)
            val resolvedTracks = layout.tracks.ifEmpty {
                listOf(
                    DiscTrackDescriptor(
                        trackNumber = 1,
                        modeLabel = if (effectiveIsMode2) "MODE2_RAW" else "MODE1_RAW",
                        sectorSize = 2352,
                        startLba = 0L,
                        frameCount = totalSectors,
                        isAudio = false,
                        isMode2 = effectiveIsMode2
                    )
                )
            }

            if (targetFormat == DiscConvertFormat.CHD) {
                val chdResult = ChdCodecEngine.writeChd(
                    source = effectiveSource,
                    inputLogicalSectorSize = effectiveSectorSize,
                    inputUserDataOffset = layout.userDataOffset,
                    inputIsMode2 = effectiveIsMode2,
                    totalSectors = totalSectors,
                    tracks = resolvedTracks,
                    options = options,
                    primaryOut = primaryOut,
                    cacheDir = cacheDir,
                    onProgress = onProgress
                )
                val savedPct = if (source.totalRawBytes > 0L) {
                    ((1.0 - (chdResult.chdFileBytes.toDouble() / source.totalRawBytes.toDouble())) * 100.0)
                } else null
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                return@withContext DiscConversionOutcome(
                    detectedLayout = layout,
                    report = DiscConversionReport(
                        sourceFilename = sourceFilename,
                        targetFormat = targetFormat,
                        primaryOutputFilename = primaryOutputFilename,
                        sidecarOutputFilename = null,
                        inputBytes = source.totalRawBytes,
                        outputBytes = chdResult.chdFileBytes,
                        sidecarBytes = 0L,
                        sectorCount = totalSectors,
                        outputSectorSize = chdResult.headerInfo.unitBytes,
                        sha1Hex = if (options.verifyChecksums) chdResult.sha1Hex else null,
                        crc32Hex = if (options.verifyChecksums) chdResult.crc32Hex else null,
                        elapsedMs = elapsed,
                        compressionSavedPercent = savedPct
                    )
                )
            }

            val bufferedOut = if (primaryOut is BufferedOutputStream) primaryOut else BufferedOutputStream(primaryOut, 262_144)
            val countingOut = DigestCountingOutputStream(bufferedOut, options.verifyChecksums)
            val srcBuf = ByteArray(effectiveSectorSize)
            val user2048 = ByteArray(SECTOR_SIZE)
            val frame2352Buf = ByteArray(2352)
            val subcodeBuf = ByteArray(96)
            val forceRebuild = options.sectorOverride != ConverterSectorOverride.AUTO &&
                options.sectorOverride != (if (layout.isMode2) ConverterSectorOverride.MODE_2_XA else ConverterSectorOverride.MODE_1)
            var lastProgressEmitMs = 0L

            for (lba in 0L until totalSectors) {
                if ((lba and 0x1FFL) == 0L) {
                    currentCoroutineContext().ensureActive()
                    yield()
                }
                srcBuf.fill(0)
                val filePos = lba * effectiveSectorSize.toLong()
                val n = effectiveSource.readRawBytesAt(filePos, srcBuf, 0, effectiveSectorSize)
                if (n <= 0) break

                when (targetFormat) {
                    DiscConvertFormat.ISO, DiscConvertFormat.IMG_RAW -> {
                        val copyLen = minOf(SECTOR_SIZE, maxOf(0, n - layout.userDataOffset))
                        user2048.fill(0)
                        if (copyLen > 0) {
                            System.arraycopy(srcBuf, layout.userDataOffset, user2048, 0, copyLen)
                        }
                        countingOut.write(user2048, 0, SECTOR_SIZE)
                    }
                    DiscConvertFormat.BIN_CUE, DiscConvertFormat.MDF_MDS, DiscConvertFormat.CCD_IMG -> {
                        val trackForLba = findTrackForLba(resolvedTracks, lba)
                        if (!forceRebuild && effectiveSectorSize >= 2352 && (layout.userDataOffset > 0 || trackForLba?.isAudio == true) && n >= 2352) {
                            countingOut.write(srcBuf, 0, 2352)
                        } else {
                            val copyLen = minOf(SECTOR_SIZE, maxOf(0, n - layout.userDataOffset))
                            user2048.fill(0)
                            if (copyLen > 0) {
                                System.arraycopy(srcBuf, layout.userDataOffset, user2048, 0, copyLen)
                            }
                            wrapDataSector2352Into(user2048, lba, effectiveIsMode2, frame2352Buf)
                            countingOut.write(frame2352Buf, 0, 2352)
                        }

                        if (targetFormat == DiscConvertFormat.CCD_IMG && options.ccdInclude2448Subchannel) {
                            if (effectiveSectorSize == 2448 && n >= 2448) {
                                countingOut.write(srcBuf, 2352, 96)
                            } else {
                                subcodeBuf.fill(0)
                                countingOut.write(subcodeBuf, 0, 96)
                            }
                        }
                    }
                    DiscConvertFormat.CHD -> Unit
                }

                if ((lba and 0x7FL) == 0L || lba == totalSectors - 1L) {
                    val nowMs = System.currentTimeMillis()
                    if (lba == totalSectors - 1L || nowMs - lastProgressEmitMs >= 120L) {
                        lastProgressEmitMs = nowMs
                        onProgress?.invoke(lba + 1L, totalSectors)
                    }
                }
            }
            countingOut.flush()

            var sidecarBytesLen = 0L
            var sidecarPreviewText: String? = null
            val sidecarText = when (targetFormat) {
                DiscConvertFormat.BIN_CUE -> CcdCueSheetParser.buildCueSheet(
                    primaryFilename = primaryOutputFilename,
                    tracks = resolvedTracks,
                    defaultIsMode2 = effectiveIsMode2
                )
                DiscConvertFormat.CCD_IMG -> CcdCueSheetParser.buildCcdDescriptor(
                    tracks = resolvedTracks,
                    totalSectors = totalSectors,
                    defaultIsMode2 = effectiveIsMode2
                )
                else -> null
            }

            if (sidecarText != null) {
                sidecarPreviewText = sidecarText
                val bytes = sidecarText.toByteArray(StandardCharsets.UTF_8)
                sidecarBytesLen = bytes.size.toLong()
                sidecarOut?.apply {
                    write(bytes)
                    flush()
                }
            } else if (targetFormat == DiscConvertFormat.MDF_MDS) {
                val mdsBytes = buildAlcoholMdsDescriptor(
                    totalSectors = totalSectors,
                    isMode2 = effectiveIsMode2
                )
                sidecarBytesLen = mdsBytes.size.toLong()
                sidecarOut?.apply {
                    write(mdsBytes)
                    flush()
                }
                sidecarPreviewText = "Alcohol 120% v1.4 MDS binary descriptor (${mdsBytes.size} bytes, ${if (effectiveIsMode2) "Mode 2" else "Mode 1"}, $totalSectors sectors)"
            }

            val outSectorBytes = when (targetFormat) {
                DiscConvertFormat.BIN_CUE, DiscConvertFormat.MDF_MDS -> 2352
                DiscConvertFormat.CCD_IMG -> if (options.ccdInclude2448Subchannel) 2448 else 2352
                DiscConvertFormat.ISO, DiscConvertFormat.IMG_RAW -> 2048
                DiscConvertFormat.CHD -> 2448
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            DiscConversionOutcome(
                detectedLayout = layout,
                report = DiscConversionReport(
                    sourceFilename = sourceFilename,
                    targetFormat = targetFormat,
                    primaryOutputFilename = primaryOutputFilename,
                    sidecarOutputFilename = sidecarOutputFilename,
                    inputBytes = source.totalRawBytes,
                    outputBytes = countingOut.bytesWritten,
                    sidecarBytes = sidecarBytesLen,
                    sectorCount = totalSectors,
                    outputSectorSize = outSectorBytes,
                    sha1Hex = countingOut.sha1HexOrNull(),
                    crc32Hex = countingOut.crc32HexOrNull(),
                    elapsedMs = elapsed,
                    generatedSidecarPreview = sidecarPreviewText
                )
            )
        } finally {
            if (layout.isChd && effectiveSource !== source) {
                runCatching { effectiveSource.close() }
            }
        }
    }

    private fun findTrackForLba(tracks: List<DiscTrackDescriptor>, lba: Long): DiscTrackDescriptor? {
        var matched: DiscTrackDescriptor? = tracks.firstOrNull()
        for (t in tracks) {
            if (lba >= t.startLba) matched = t else break
        }
        return matched
    }

    private fun wrapDataSector2352Into(data2048: ByteArray, lba: Long, isMode2: Boolean, raw: ByteArray) {
        raw.fill(0)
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
        System.arraycopy("MEDIA DESCRIPTOR".toByteArray(StandardCharsets.US_ASCII), 0, mds, 0, 16)
        mds[16] = 0x01
        mds[17] = 0x04
        putU16LE(mds, 18, 0x0000)
        putU16LE(mds, 20, 1)
        putU32LE(mds, 80, sessionOffset.toLong())

        val leadOutStart = totalSectors
        putU32LE(mds, sessionOffset + 0, -150L and 0xFFFFFFFFL)
        putU32LE(mds, sessionOffset + 4, leadOutStart)
        putU16LE(mds, sessionOffset + 8, 1)
        mds[sessionOffset + 10] = 1
        mds[sessionOffset + 11] = 0
        putU16LE(mds, sessionOffset + 12, 1)
        putU16LE(mds, sessionOffset + 14, 1)
        putU32LE(mds, sessionOffset + 16, trackOffset.toLong())

        mds[trackOffset + 0] = if (isMode2) 0xEC.toByte() else 0xA9.toByte()
        mds[trackOffset + 1] = 0x00
        mds[trackOffset + 2] = 0x14
        mds[trackOffset + 4] = 0x01
        mds[trackOffset + 9] = 0x00
        mds[trackOffset + 10] = 0x02
        mds[trackOffset + 11] = 0x00
        putU32LE(mds, trackOffset + 12, extraOffset.toLong())
        putU16LE(mds, trackOffset + 16, 2352)
        putU32LE(mds, trackOffset + 28, 0L)
        putU32LE(mds, trackOffset + 32, 0L)
        putU32LE(mds, trackOffset + 36, 1L)
        putU32LE(mds, trackOffset + 40, footerOffset.toLong())

        putU32LE(mds, extraOffset + 0, 150L)
        putU32LE(mds, extraOffset + 4, totalSectors)

        putU32LE(mds, footerOffset + 0, 0L)
        putU32LE(mds, footerOffset + 4, 0L)
        return mds
    }
}
