package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.engine.BinaryPrimitives.SECTOR_SIZE
import com.example.engine.BinaryPrimitives.decodeUdfCs0
import com.example.engine.BinaryPrimitives.getU16LE
import com.example.engine.BinaryPrimitives.getU32LE
import com.example.engine.BinaryPrimitives.getU64LE
import com.example.engine.BinaryPrimitives.udfCrc16
import com.example.model.ImageChecksumResult
import com.example.model.ImageInspectionResult
import com.example.model.InspectedDiscEntry
import com.example.model.IntegrityCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

interface RandomAccessSectorSource : Closeable {
    val totalRawBytes: Long
    val logicalSectorSize: Int
    val isRaw2352: Boolean
    fun readSector(lba: Long): ByteArray
    fun readBytesAtLba(lba: Long, offsetInExtent: Long, buffer: ByteArray, length: Int): Int
}

class ChannelSectorSource(
    private val channel: FileChannel,
    private val closer: Closeable
) : RandomAccessSectorSource {

    override val totalRawBytes: Long = channel.size()
    override val logicalSectorSize: Int = SECTOR_SIZE
    override val isRaw2352: Boolean
    private val rawMode2Offset: Int

    init {
        val probe = ByteArray(24)
        if (totalRawBytes >= 2352L) {
            val bb = ByteBuffer.wrap(probe)
            channel.position(0L)
            channel.read(bb)
            val syncMatch = probe[0] == 0x00.toByte() &&
                (1..10).all { probe[it] == 0xFF.toByte() } &&
                probe[11] == 0x00.toByte()
            isRaw2352 = syncMatch
            rawMode2Offset = if (syncMatch && probe[15] == 0x02.toByte()) 24 else 16
        } else {
            isRaw2352 = false
            rawMode2Offset = 0
        }
    }

    override fun readSector(lba: Long): ByteArray {
        val buf = ByteArray(SECTOR_SIZE)
        val filePos = if (isRaw2352) {
            lba * 2352L + rawMode2Offset
        } else {
            lba * SECTOR_SIZE.toLong()
        }
        if (filePos < 0 || filePos >= totalRawBytes) {
            throw IOException("Sector $lba out of image bounds")
        }
        val bb = ByteBuffer.wrap(buf)
        channel.position(filePos)
        var read = 0
        while (read < SECTOR_SIZE) {
            val n = channel.read(bb)
            if (n <= 0) break
            read += n
        }
        return buf
    }

    override fun readBytesAtLba(lba: Long, offsetInExtent: Long, buffer: ByteArray, length: Int): Int {
        val sectorOffset = offsetInExtent / SECTOR_SIZE
        val byteInSector = (offsetInExtent % SECTOR_SIZE).toInt()
        val currentLba = lba + sectorOffset
        if (!isRaw2352) {
            val filePos = currentLba * SECTOR_SIZE.toLong() + byteInSector
            if (filePos >= totalRawBytes) return -1
            val toRead = minOf(length.toLong(), totalRawBytes - filePos).toInt()
            val bb = ByteBuffer.wrap(buffer, 0, toRead)
            channel.position(filePos)
            return channel.read(bb)
        } else {
            val sector = readSector(currentLba)
            val copyLen = minOf(length, SECTOR_SIZE - byteInSector)
            System.arraycopy(sector, byteInSector, buffer, 0, copyLen)
            return copyLen
        }
    }

    override fun close() {
        closer.close()
    }
}

class IsoImageReader {

    fun openLocalFile(file: File): RandomAccessSectorSource {
        val fis = FileInputStream(file)
        return ChannelSectorSource(fis.channel, fis)
    }

    fun openSafUri(context: Context, uri: Uri): RandomAccessSectorSource {
        val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Cannot open file descriptor for URI: $uri")
        val fis = FileInputStream(pfd.fileDescriptor)
        return ChannelSectorSource(fis.channel, Closeable {
            fis.close()
            pfd.close()
        })
    }

    suspend fun inspectImage(
        source: RandomAccessSectorSource,
        filename: String,
        uriString: String
    ): ImageInspectionResult = withContext(Dispatchers.IO) {
        val totalBytes = source.totalRawBytes
        val physicalSectorSize = if (source.isRaw2352) 2352 else SECTOR_SIZE
        val totalSectors = totalBytes / physicalSectorSize
        val checks = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        var hasIso = false
        var hasJoliet = false
        var hasRockRidge = false
        var isBootable = false
        var bootDetails: String? = null
        var bootCatalogLba = 0L

        var isoVolumeLabel = ""
        var jolietVolumeLabel = ""
        var systemId = ""
        var publisherId = ""
        var applicationId = ""
        var creationTimestamp = ""
        var pvdSpaceSectors = 0L
        var isoRootLba = 0L
        var isoRootSize = 0L
        var jolietRootLba = 0L
        var jolietRootSize = 0L

        // Scan Volume Descriptors from LBA 16
        var lba = 16L
        var udfVrsFound = false
        var udfNsr = ""
        while (lba < minOf(totalSectors, 48L)) {
            currentCoroutineContext().ensureActive()
            val sec = source.readSector(lba)
            val sig = String(sec, 1, 5, StandardCharsets.US_ASCII)
            if (sig == "CD001") {
                val type = sec[0].toInt() and 0xFF
                when (type) {
                    1 -> {
                        hasIso = true
                        systemId = String(sec, 8, 32, StandardCharsets.US_ASCII).trim()
                        isoVolumeLabel = String(sec, 40, 32, StandardCharsets.US_ASCII).trim()
                        pvdSpaceSectors = getU32LE(sec, 80)
                        isoRootLba = getU32LE(sec, 158)
                        isoRootSize = getU32LE(sec, 166)
                        publisherId = String(sec, 318, 128, StandardCharsets.US_ASCII).trim()
                        applicationId = String(sec, 574, 128, StandardCharsets.US_ASCII).trim()
                        creationTimestamp = parseIso17Date(sec, 813)
                        checks.add("ISO 9660 Primary Volume Descriptor valid at LBA $lba")
                    }
                    0 -> {
                        val bootSysId = String(sec, 7, 32, StandardCharsets.US_ASCII).trim('\u0000', ' ')
                        if (bootSysId.startsWith("EL TORITO")) {
                            isBootable = true
                            bootCatalogLba = getU32LE(sec, 71)
                            checks.add("El Torito Boot Record detected at LBA $lba (Catalog LBA $bootCatalogLba)")
                        }
                    }
                    2 -> {
                        val esc1 = sec[88].toInt() and 0xFF
                        val esc2 = sec[89].toInt() and 0xFF
                        val esc3 = sec[90].toInt() and 0xFF
                        if (esc1 == 0x25 && esc2 == 0x2F && (esc3 == 0x40 || esc3 == 0x43 || esc3 == 0x45)) {
                            hasJoliet = true
                            jolietVolumeLabel = decodeJolietString(sec, 40, 32)
                            jolietRootLba = getU32LE(sec, 158)
                            jolietRootSize = getU32LE(sec, 166)
                            checks.add("Joliet Supplementary Volume Descriptor valid at LBA $lba")
                        }
                    }
                    255 -> {
                        // Terminator; continue briefly in case UDF VRS follows
                    }
                }
            } else if (sig == "BEA01") {
                udfVrsFound = true
            } else if (sig == "NSR02" || sig == "NSR03") {
                udfNsr = sig
            } else if (sig == "TEA01") {
                break
            } else if (hasIso && !udfVrsFound) {
                break
            }
            lba++
        }

        // Verify El Torito Boot Catalog
        if (isBootable && bootCatalogLba in 1 until totalSectors) {
            val cat = source.readSector(bootCatalogLba)
            var sum = 0
            for (i in 0 until 32 step 2) {
                sum = (sum + getU16LE(cat, i)) and 0xFFFF
            }
            val sigOk = (cat[30].toInt() and 0xFF) == 0x55 && (cat[31].toInt() and 0xFF) == 0xAA
            if (sum == 0 && sigOk) {
                val bootFlag = cat[32].toInt() and 0xFF
                val mediaType = cat[33].toInt() and 0xFF
                val loadRba = getU32LE(cat, 40)
                val mediaLabel = when (mediaType) {
                    0 -> "No Emulation"
                    1 -> "1.2 MB Floppy"
                    2 -> "1.44 MB Floppy"
                    3 -> "2.88 MB Floppy"
                    4 -> "Hard Disk"
                    else -> "Unknown ($mediaType)"
                }
                bootDetails = "El Torito ($mediaLabel), Boot Flag=0x%02X, Boot Image LBA=$loadRba".format(bootFlag)
                checks.add("El Torito Boot Catalog checksum & 0x55AA signature verified")
            } else {
                warnings.add("El Torito Boot Catalog checksum verification failed")
            }
        }

        // Inspect UDF if VRS or AVDP at LBA 256 exists
        var hasUdf = false
        var udfRevisionStr: String? = null
        var udfPartitionStart = 0L
        var udfFsdRelLba = 0L
        var udfVolumeLabel = ""

        if (totalSectors > 256L) {
            val avdp = source.readSector(256L)
            val tagId = getU16LE(avdp, 0)
            if (tagId == 2 && verifyUdfTag(avdp, 0, 256L)) {
                hasUdf = true
                checks.add("UDF Anchor Volume Descriptor Pointer (AVDP) verified at LBA 256")
                val mainVdsLen = getU32LE(avdp, 16)
                val mainVdsLba = getU32LE(avdp, 20)
                val vdsSectors = (mainVdsLen / SECTOR_SIZE).coerceIn(1L, 32L)
                for (i in 0 until vdsSectors) {
                    val vSec = source.readSector(mainVdsLba + i)
                    val vTag = getU16LE(vSec, 0)
                    if (vTag == 8) break
                    if (!verifyUdfTag(vSec, 0, mainVdsLba + i)) {
                        warnings.add("UDF VDS descriptor tag CRC mismatch at LBA ${mainVdsLba + i}")
                    }
                    when (vTag) {
                        1 -> {
                            val dLen = vSec[24 + 31].toInt() and 0xFF
                            if (dLen > 1) {
                                udfVolumeLabel = decodeUdfCs0(vSec, 24, dLen - 1)
                            }
                        }
                        5 -> {
                            udfPartitionStart = getU32LE(vSec, 188)
                        }
                        6 -> {
                            val revLo = vSec[240].toInt() and 0xFF
                            val revHi = vSec[241].toInt() and 0xFF
                            val rev = (revHi shl 8) or revLo
                            udfRevisionStr = "UDF %x.%02x".format(rev ushr 8, rev and 0xFF)
                            udfFsdRelLba = getU32LE(vSec, 252)
                        }
                    }
                }
                if (udfVrsFound) {
                    checks.add("UDF Volume Recognition Sequence ($udfNsr) verified")
                }
            }
        }

        // Traverse directory hierarchy (prefer Joliet -> UDF -> ISO 9660)
        val entries = mutableListOf<InspectedDiscEntry>()
        var fileCount = 0
        var dirCount = 0
        var isoLevelDetected: String? = null

        if (hasIso) {
            // Probe root "." record for Rock Ridge SP entry
            if (isoRootLba > 0L && isoRootLba < totalSectors) {
                val rootSec = source.readSector(isoRootLba)
                val recLen = rootSec[0].toInt() and 0xFF
                val idLen = rootSec[32].toInt() and 0xFF
                val suspStart = 33 + idLen + if (idLen % 2 == 0) 1 else 0
                if (suspStart + 4 <= recLen && rootSec[suspStart] == 'S'.code.toByte() && rootSec[suspStart + 1] == 'P'.code.toByte()) {
                    hasRockRidge = true
                    checks.add("Rock Ridge SUSP System Use Sharing Protocol detected")
                }
            }

            if (hasJoliet && jolietRootLba > 0L) {
                traverseIsoTree(source, jolietRootLba, jolietRootSize, "", isJoliet = true, hasRockRidge = false, entries)
                isoLevelDetected = "ISO 9660 + Joliet"
            } else if (hasUdf && udfPartitionStart > 0L) {
                traverseUdfTree(source, udfPartitionStart, udfFsdRelLba, entries)
                isoLevelDetected = "ISO 9660"
            } else if (isoRootLba > 0L) {
                traverseIsoTree(source, isoRootLba, isoRootSize, "", isJoliet = false, hasRockRidge = hasRockRidge, entries)
                isoLevelDetected = detectIsoLevel(entries)
            }
        } else if (hasUdf && udfPartitionStart > 0L) {
            traverseUdfTree(source, udfPartitionStart, udfFsdRelLba, entries)
        }

        for (e in entries) {
            if (e.isDirectory) dirCount++ else fileCount++
            if (!e.isDirectory && e.sizeBytes > 0L) {
                val endSector = e.extentLba + ((e.sizeBytes + SECTOR_SIZE - 1L) / SECTOR_SIZE)
                if (endSector > totalSectors) {
                    warnings.add("File '${e.path}' extent exceeds image boundary (ends at sector $endSector > $totalSectors)")
                }
            }
        }

        if (pvdSpaceSectors > 0L && pvdSpaceSectors > totalSectors) {
            warnings.add("PVD declares $pvdSpaceSectors sectors, but file only contains $totalSectors sectors (image may be truncated)")
        } else if (hasIso || hasUdf) {
            checks.add("All ${entries.size} filesystem entries reside within image sector bounds")
        }

        if (!hasIso && !hasUdf) {
            warnings.add("Unrecognized optical disc volume signature (no ISO 9660 CD001 or UDF AVDP found)")
        }

        val fsSummary = buildList {
            if (hasIso) add(isoLevelDetected ?: "ISO 9660")
            if (hasRockRidge) add("Rock Ridge")
            if (hasUdf) add(udfRevisionStr ?: "UDF")
        }.joinToString(" + ").ifEmpty { "Unknown / Raw Binary" }

        val finalLabel = when {
            jolietVolumeLabel.isNotBlank() -> jolietVolumeLabel
            udfVolumeLabel.isNotBlank() -> udfVolumeLabel
            isoVolumeLabel.isNotBlank() -> isoVolumeLabel
            else -> "UNTITLED"
        }

        val profileGuess = when {
            totalBytes <= 200_000_000L -> "Mini CD / Partial Image"
            totalBytes <= 750_000_000L -> "CD-ROM / CD-R (650–700 MB)"
            totalBytes <= 4_800_000_000L -> "DVD-5 Single Layer (4.7 GB)"
            totalBytes <= 8_600_000_000L -> "DVD-9 Dual Layer (8.5 GB)"
            else -> "Blu-ray / Custom High-Capacity"
        }

        val isValid = (hasIso || hasUdf) && warnings.isEmpty()
        val summary = if (isValid) {
            "Integrity Verified — ${checks.size} checks passed"
        } else if (hasIso || hasUdf) {
            "Valid with ${warnings.size} warning(s)"
        } else {
            "Invalid or corrupted optical disc image"
        }

        ImageInspectionResult(
            filename = filename,
            uriString = uriString,
            imageFormat = if (source.isRaw2352) "RAW BIN (2352 B/sector)" else "Standard ISO (2048 B/sector)",
            filesystemSummary = fsSummary,
            iso9660Level = isoLevelDetected,
            hasJoliet = hasJoliet,
            hasRockRidge = hasRockRidge,
            udfRevision = udfRevisionStr,
            volumeLabel = finalLabel,
            systemId = systemId,
            publisherId = publisherId,
            applicationId = applicationId,
            totalImageBytes = totalBytes,
            sectorCount = totalSectors,
            sectorSize = physicalSectorSize,
            fileCount = fileCount,
            directoryCount = dirCount,
            creationTimestamp = creationTimestamp.ifBlank { "Unspecified" },
            discCapacityProfile = profileGuess,
            isBootable = isBootable,
            bootDetails = bootDetails,
            entries = entries,
            integrity = IntegrityCheckResult(
                isValid = isValid,
                summary = summary,
                checks = checks,
                warnings = warnings
            )
        )
    }

    suspend fun extractEntryToStream(
        source: RandomAccessSectorSource,
        entry: InspectedDiscEntry,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        if (entry.isDirectory || entry.sizeBytes == 0L) return@withContext
        val buf = ByteArray(64 * 1024)
        var remaining = entry.sizeBytes
        var offset = 0L
        while (remaining > 0L) {
            currentCoroutineContext().ensureActive()
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = source.readBytesAtLba(entry.extentLba, offset, buf, toRead)
            if (n <= 0) throw IOException("Unexpected EOF extracting ${entry.path}")
            output.write(buf, 0, n)
            remaining -= n
            offset += n
            onProgress?.invoke(offset, entry.sizeBytes)
        }
        output.flush()
    }

    private suspend fun traverseIsoTree(
        source: RandomAccessSectorSource,
        dirLba: Long,
        dirSize: Long,
        parentPath: String,
        isJoliet: Boolean,
        hasRockRidge: Boolean,
        out: MutableList<InspectedDiscEntry>
    ) {
        val totalSectors = ((dirSize + SECTOR_SIZE - 1L) / SECTOR_SIZE).coerceAtLeast(1L)
        val raw = ByteArray((totalSectors * SECTOR_SIZE).toInt())
        for (s in 0 until totalSectors) {
            val sec = source.readSector(dirLba + s)
            System.arraycopy(sec, 0, raw, (s * SECTOR_SIZE).toInt(), SECTOR_SIZE)
        }

        // Support ISO Level 3 multi-extent files by merging consecutive identical names
        val pendingChildren = mutableListOf<InspectedDiscEntry>()
        var pos = 0
        while (pos < raw.size) {
            currentCoroutineContext().ensureActive()
            val recLen = raw[pos].toInt() and 0xFF
            if (recLen == 0) {
                val nextSectorBoundary = ((pos / SECTOR_SIZE) + 1) * SECTOR_SIZE
                pos = nextSectorBoundary
                continue
            }
            if (pos + recLen > raw.size) break

            val extentLba = getU32LE(raw, pos + 2)
            val dataLen = getU32LE(raw, pos + 10)
            val flags = raw[pos + 25].toInt() and 0xFF
            val isDir = (flags and 0x02) != 0
            val idLen = raw[pos + 32].toInt() and 0xFF

            val isSpecialDot = idLen == 1 && (raw[pos + 33] == 0x00.toByte() || raw[pos + 33] == 0x01.toByte())
            if (!isSpecialDot && idLen > 0) {
                var name = if (isJoliet) {
                    decodeJolietString(raw, pos + 33, idLen)
                } else {
                    String(raw, pos + 33, idLen, StandardCharsets.US_ASCII)
                }.substringBefore(';')

                if (!isJoliet && hasRockRidge) {
                    val rrName = extractRockRidgeNm(raw, pos, recLen, idLen)
                    if (!rrName.isNullOrEmpty()) name = rrName
                }

                val path = if (parentPath.isEmpty()) "/$name" else "$parentPath/$name"
                val ts = parseIso7Date(raw, pos + 18)

                // Merge multi-extent records if non-final flag was used on previous record
                val prev = pendingChildren.lastOrNull()
                if (!isDir && prev != null && prev.path == path && prev.extentLba + ((prev.sizeBytes + SECTOR_SIZE - 1) / SECTOR_SIZE) == extentLba) {
                    pendingChildren[pendingChildren.lastIndex] = prev.copy(sizeBytes = prev.sizeBytes + dataLen)
                } else {
                    pendingChildren.add(
                        InspectedDiscEntry(
                            path = path,
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = dataLen,
                            extentLba = extentLba,
                            modifiedTimestamp = ts
                        )
                    )
                }
            }
            pos += recLen
        }

        for (entry in pendingChildren) {
            out.add(entry)
            if (entry.isDirectory) {
                traverseIsoTree(source, entry.extentLba, entry.sizeBytes, entry.path, isJoliet, hasRockRidge, out)
            }
        }
    }

    private suspend fun traverseUdfTree(
        source: RandomAccessSectorSource,
        partStart: Long,
        fsdRelLba: Long,
        out: MutableList<InspectedDiscEntry>
    ) {
        val fsdSec = source.readSector(partStart + fsdRelLba)
        if (getU16LE(fsdSec, 0) != 256) return
        val rootFeRelLba = getU32LE(fsdSec, 404)
        traverseUdfDir(source, partStart, rootFeRelLba, "", out)
    }

    private suspend fun traverseUdfDir(
        source: RandomAccessSectorSource,
        partStart: Long,
        feRelLba: Long,
        parentPath: String,
        out: MutableList<InspectedDiscEntry>
    ) {
        val feSec = source.readSector(partStart + feRelLba)
        val tagId = getU16LE(feSec, 0)
        if (tagId != 261 && tagId != 266) return
        val infoLen = getU64LE(feSec, 56)
        val adOffset = if (tagId == 266) 216 else 176
        val adLen = getU32LE(feSec, if (tagId == 266) 196 else 172).toInt()
        if (adLen < 8 || infoLen <= 0L) return

        val fidRelLba = getU32LE(feSec, adOffset + 4)
        val fidSectors = ((infoLen + SECTOR_SIZE - 1L) / SECTOR_SIZE).toInt()
        val fidBuf = ByteArray(fidSectors * SECTOR_SIZE)
        for (i in 0 until fidSectors) {
            val sec = source.readSector(partStart + fidRelLba + i)
            System.arraycopy(sec, 0, fidBuf, i * SECTOR_SIZE, SECTOR_SIZE)
        }

        var pos = 0
        while (pos + 38 <= infoLen.toInt()) {
            currentCoroutineContext().ensureActive()
            val fidTag = getU16LE(fidBuf, pos)
            if (fidTag != 257) break
            val chars = fidBuf[pos + 18].toInt() and 0xFF
            val idLen = fidBuf[pos + 19].toInt() and 0xFF
            val childFeRelLba = getU32LE(fidBuf, pos + 24)
            val implLen = getU16LE(fidBuf, pos + 36)
            val isParent = (chars and 0x08) != 0
            val isDir = (chars and 0x02) != 0

            if (!isParent && idLen > 0) {
                val name = decodeUdfCs0(fidBuf, pos + 38 + implLen, idLen)
                val path = if (parentPath.isEmpty()) "/$name" else "$parentPath/$name"
                val childFe = source.readSector(partStart + childFeRelLba)
                val childTag = getU16LE(childFe, 0)
                val childInfoLen = getU64LE(childFe, 56)
                val childAdOff = if (childTag == 266) 216 else 176
                val childAdLen = getU32LE(childFe, if (childTag == 266) 196 else 172).toInt()
                val childDataRel = if (childAdLen >= 8) getU32LE(childFe, childAdOff + 4) else 0L

                out.add(
                    InspectedDiscEntry(
                        path = path,
                        name = name,
                        isDirectory = isDir,
                        sizeBytes = childInfoLen,
                        extentLba = if (childInfoLen > 0L) partStart + childDataRel else 0L,
                        modifiedTimestamp = ""
                    )
                )
                if (isDir) {
                    traverseUdfDir(source, partStart, childFeRelLba, path, out)
                }
            }
            val rawLen = 38 + implLen + idLen
            val paddedLen = (rawLen + 3) and 3.inv()
            pos += paddedLen
        }
    }

    private fun verifyUdfTag(buf: ByteArray, offset: Int, expectedLba: Long): Boolean {
        var sum = 0
        for (i in 0 until 16) {
            if (i != 4) sum = (sum + (buf[offset + i].toInt() and 0xFF)) and 0xFF
        }
        if (sum != (buf[offset + 4].toInt() and 0xFF)) return false
        val tagLoc = getU32LE(buf, offset + 12)
        if (tagLoc != expectedLba) return false
        val crc = getU16LE(buf, offset + 8)
        val crcLen = getU16LE(buf, offset + 10)
        if (crcLen > 0 && offset + 16 + crcLen <= buf.size) {
            val computed = udfCrc16(buf, offset + 16, crcLen)
            return computed == crc
        }
        return true
    }

    private fun extractRockRidgeNm(raw: ByteArray, recStart: Int, recLen: Int, idLen: Int): String? {
        var p = recStart + 33 + idLen + if (idLen % 2 == 0) 1 else 0
        val end = recStart + recLen
        while (p + 4 <= end) {
            val sig1 = raw[p].toInt() and 0xFF
            val sig2 = raw[p + 1].toInt() and 0xFF
            val entryLen = raw[p + 2].toInt() and 0xFF
            if (entryLen < 4 || p + entryLen > end) break
            if (sig1 == 'N'.code && sig2 == 'M'.code && entryLen > 5) {
                return String(raw, p + 5, entryLen - 5, StandardCharsets.UTF_8)
            }
            p += entryLen
        }
        return null
    }

    private fun decodeJolietString(buf: ByteArray, offset: Int, len: Int): String {
        val evenLen = len - (len % 2)
        return String(buf, offset, evenLen, StandardCharsets.UTF_16BE).trim('\u0000', ' ')
    }

    private fun parseIso17Date(buf: ByteArray, offset: Int): String {
        val raw = String(buf, offset, 14, StandardCharsets.US_ASCII)
        if (raw.length < 14 || raw.any { !it.isDigit() }) return ""
        return "${raw.substring(0, 4)}-${raw.substring(4, 6)}-${raw.substring(6, 8)} " +
            "${raw.substring(8, 10)}:${raw.substring(10, 12)}:${raw.substring(12, 14)} UTC"
    }

    private fun parseIso7Date(buf: ByteArray, offset: Int): String {
        val year = 1900 + (buf[offset].toInt() and 0xFF)
        val month = buf[offset + 1].toInt() and 0xFF
        val day = buf[offset + 2].toInt() and 0xFF
        val hour = buf[offset + 3].toInt() and 0xFF
        val min = buf[offset + 4].toInt() and 0xFF
        val sec = buf[offset + 5].toInt() and 0xFF
        return "%04d-%02d-%02d %02d:%02d:%02d".format(year, month, day, hour, min, sec)
    }

    private fun detectIsoLevel(entries: List<InspectedDiscEntry>): String {
        val hasMultiExtentOrLong = entries.any { it.name.length > 12 }
        return if (hasMultiExtentOrLong) "ISO 9660 Level 2/3" else "ISO 9660 Level 1"
    }

    fun openExtentStream(
        source: RandomAccessSectorSource,
        extentLba: Long,
        sizeBytes: Long
    ): InputStream {
        return object : InputStream() {
            private var offset = 0L
            private val single = ByteArray(1)

            override fun read(): Int {
                val n = read(single, 0, 1)
                return if (n <= 0) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (offset >= sizeBytes) return -1
                val remaining = sizeBytes - offset
                val toRead = minOf(len.toLong(), remaining).toInt()
                if (toRead <= 0) return 0
                val n = if (off == 0) {
                    source.readBytesAtLba(extentLba, offset, b, toRead)
                } else {
                    val tmp = ByteArray(toRead)
                    val readCount = source.readBytesAtLba(extentLba, offset, tmp, toRead)
                    if (readCount > 0) System.arraycopy(tmp, 0, b, off, readCount)
                    readCount
                }
                if (n <= 0) return -1
                offset += n
                return n
            }

            override fun close() {
                source.close()
            }
        }
    }

    suspend fun computeChecksums(context: Context, uri: Uri): ImageChecksumResult = withContext(Dispatchers.IO) {
        val ins = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open image stream for checksums: $uri")
        ins.use { computeChecksumsFromStream(it) }
    }

    suspend fun computeChecksums(file: File): ImageChecksumResult = withContext(Dispatchers.IO) {
        FileInputStream(file).use { computeChecksumsFromStream(it) }
    }

    private suspend fun computeChecksumsFromStream(stream: InputStream): ImageChecksumResult {
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = stream.read(buf)
            if (n <= 0) break
            md5.update(buf, 0, n)
            sha1.update(buf, 0, n)
            sha256.update(buf, 0, n)
            total += n
        }
        fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
        return ImageChecksumResult(
            md5 = md5.digest().toHex(),
            sha1 = sha1.digest().toHex(),
            sha256 = sha256.digest().toHex(),
            byteCount = total
        )
    }
}
