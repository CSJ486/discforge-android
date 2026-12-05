package com.example.engine

import com.example.model.AudioRipFormat
import com.example.model.InspectedAudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object AudioRipperEncoder {

    private const val CD_SECTOR_SIZE = 2352
    private const val SAMPLE_RATE = 44100
    private const val CHANNELS = 2

    suspend fun ripTrackToStream(
        sectorSource: RandomAccessSectorSource,
        track: InspectedAudioTrack,
        format: AudioRipFormat,
        albumTitle: String,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val totalSectors = track.sectorCount.coerceAtLeast(0L)
        val totalPcmBytes = totalSectors * CD_SECTOR_SIZE.toLong()
        if (totalSectors <= 0L) {
            throw IllegalArgumentException("Track ${track.trackNumber} has 0 sectors to rip.")
        }

        when (format) {
            AudioRipFormat.WAV -> ripAsWav(sectorSource, track.startSector, totalSectors, totalPcmBytes, output, onProgress)
            AudioRipFormat.FLAC -> ripAsFlac(sectorSource, track, totalPcmBytes, albumTitle, output, onProgress)
            AudioRipFormat.MP3_320 -> ripAsMp3320(sectorSource, track, totalPcmBytes, albumTitle, output, onProgress)
        }
        output.flush()
    }

    private suspend fun ripAsWav(
        sectorSource: RandomAccessSectorSource,
        startSector: Long,
        totalSectors: Long,
        totalPcmBytes: Long,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        output.write(AudioCdEngine.buildWavHeader44(totalPcmBytes))
        val chunkSectors = 32
        val buf = ByteArray(chunkSectors * CD_SECTOR_SIZE)
        var doneSectors = 0L
        while (doneSectors < totalSectors) {
            currentCoroutineContext().ensureActive()
            val count = minOf(chunkSectors.toLong(), totalSectors - doneSectors).toInt()
            val wantBytes = count * CD_SECTOR_SIZE
            val filePos = (startSector + doneSectors) * CD_SECTOR_SIZE.toLong()
            val read = sectorSource.readRawBytesAt(filePos, buf, 0, wantBytes)
            if (read <= 0) break
            output.write(buf, 0, read)
            doneSectors += count
            onProgress?.invoke(doneSectors * CD_SECTOR_SIZE, totalPcmBytes)
        }
    }

    private suspend fun ripAsFlac(
        sectorSource: RandomAccessSectorSource,
        track: InspectedAudioTrack,
        totalPcmBytes: Long,
        albumTitle: String,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        val totalSamples = totalPcmBytes / 4L
        val startBytePos = track.startSector * CD_SECTOR_SIZE.toLong()

        // Pass 1: Compute exact RFC 9639 STREAMINFO MD5 of unencoded signed 16-bit LE PCM
        val md5 = MessageDigest.getInstance("MD5")
        val scanBuf = ByteArray(64 * 1024)
        var scanned = 0L
        while (scanned < totalPcmBytes) {
            currentCoroutineContext().ensureActive()
            val toRead = minOf(scanBuf.size.toLong(), totalPcmBytes - scanned).toInt()
            val n = sectorSource.readRawBytesAt(startBytePos + scanned, scanBuf, 0, toRead)
            if (n <= 0) break
            md5.update(scanBuf, 0, n)
            scanned += n
        }
        val md5Digest = md5.digest()

        // "fLaC" stream marker
        output.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))

        // Metadata Block 0: STREAMINFO (34 bytes, isLast = 0 because VORBIS_COMMENT follows)
        val streamInfo = ByteArray(38)
        streamInfo[0] = 0x00 // not last, type 0 (STREAMINFO)
        streamInfo[1] = 0x00; streamInfo[2] = 0x00; streamInfo[3] = 34
        val blockSize = 4096
        streamInfo[4] = (blockSize ushr 8).toByte(); streamInfo[5] = (blockSize and 0xFF).toByte()
        streamInfo[6] = (blockSize ushr 8).toByte(); streamInfo[7] = (blockSize and 0xFF).toByte()
        // min/max frame size = 0 (bytes 8..13)
        // 20-bit sampleRate (44100), 3-bit channels-1 (1), 5-bit bps-1 (15), 36-bit totalSamples
        val meta64 = ((SAMPLE_RATE.toLong() and 0xFFFFFL) shl 44) or
            (((CHANNELS - 1).toLong() and 0x7L) shl 41) or
            ((15L and 0x1FL) shl 36) or
            (totalSamples and 0xFFFFFFFFFL)
        for (i in 0 until 8) {
            streamInfo[14 + i] = ((meta64 ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
        System.arraycopy(md5Digest, 0, streamInfo, 22, 16)
        output.write(streamInfo)

        // Metadata Block 1: VORBIS_COMMENT (isLast = 1, type = 4)
        val vorbisPayload = buildFlacVorbisComment(track, albumTitle)
        val vLen = vorbisPayload.size
        output.write(
            byteArrayOf(
                0x84.toByte(), // last=1, type=4
                ((vLen ushr 16) and 0xFF).toByte(),
                ((vLen ushr 8) and 0xFF).toByte(),
                (vLen and 0xFF).toByte()
            )
        )
        output.write(vorbisPayload)

        // Pass 2: Encode 4096-sample stereo FLAC frames cleanly (CONSTANT for silence/flat, VERBATIM otherwise)
        val frameBufferBytes = ByteArray(blockSize * 4)
        var offsetBytes = 0L
        var frameIdx = 0L

        while (offsetBytes < totalPcmBytes) {
            currentCoroutineContext().ensureActive()
            val wantBytes = minOf(frameBufferBytes.size.toLong(), totalPcmBytes - offsetBytes).toInt()
            var got = 0
            while (got < wantBytes) {
                val n = sectorSource.readRawBytesAt(startBytePos + offsetBytes + got, frameBufferBytes, got, wantBytes - got)
                if (n <= 0) break
                got += n
            }
            if (got < 4) break
            val samplesInBlock = got / 4
            val frameData = encodeFlacFrame(frameBufferBytes, samplesInBlock, frameIdx)
            output.write(frameData)
            offsetBytes += got
            frameIdx++
            onProgress?.invoke(offsetBytes, totalPcmBytes)
        }
    }

    private fun buildFlacVorbisComment(track: InspectedAudioTrack, albumTitle: String): ByteArray {
        val baos = ByteArrayOutputStream()
        fun writeU32LE(v: Int) {
            baos.write(v and 0xFF)
            baos.write((v ushr 8) and 0xFF)
            baos.write((v ushr 16) and 0xFF)
            baos.write((v ushr 24) and 0xFF)
        }
        val vendor = "DiscForge Audio CD Ripper".toByteArray(StandardCharsets.UTF_8)
        writeU32LE(vendor.size)
        baos.write(vendor)

        val comments = mutableListOf<String>()
        if (track.title.isNotBlank()) comments.add("TITLE=${track.title}")
        if (track.performer.isNotBlank()) comments.add("ARTIST=${track.performer}")
        if (albumTitle.isNotBlank()) comments.add("ALBUM=$albumTitle")
        comments.add("TRACKNUMBER=%02d".format(track.trackNumber))
        if (track.isrc.isNotBlank()) comments.add("ISRC=${track.isrc}")

        writeU32LE(comments.size)
        for (c in comments) {
            val cb = c.toByteArray(StandardCharsets.UTF_8)
            writeU32LE(cb.size)
            baos.write(cb)
        }
        return baos.toByteArray()
    }

    private fun encodeFlacFrame(pcmLe: ByteArray, sampleCount: Int, frameIdx: Long): ByteArray {
        val out = ByteArrayOutputStream(sampleCount * 4 + 32)
        // Frame sync 0xFFF8 (fixed blocksize)
        out.write(0xFF)
        out.write(0xF8)

        val blockCode = when (sampleCount) {
            4096 -> 0xC
            2048 -> 0xB
            1024 -> 0xA
            512 -> 0x9
            256 -> 0x8
            else -> 0x7 // 16-bit (sampleCount - 1) follows
        }
        // sampleRate code 9 = 44.1 kHz
        out.write((blockCode shl 4) or 0x09)
        // channel assignment 1 = Left/Right stereo, sample size 4 = 16-bit, reserved 0
        out.write((1 shl 4) or (4 shl 1))
        writeFlacUtf8Number(out, frameIdx)
        if (blockCode == 0x7) {
            val v = sampleCount - 1
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        val headerBytes = out.toByteArray()
        out.write(flacCrc8(headerBytes, 0, headerBytes.size))

        // Encode Channel 0 (Left) & Channel 1 (Right)
        for (ch in 0 until 2) {
            val firstLo = pcmLe[ch * 2].toInt() and 0xFF
            val firstHi = pcmLe[ch * 2 + 1].toInt() and 0xFF
            var allConstant = true
            for (s in 1 until sampleCount) {
                val base = s * 4 + ch * 2
                if ((pcmLe[base].toInt() and 0xFF) != firstLo || (pcmLe[base + 1].toInt() and 0xFF) != firstHi) {
                    allConstant = false
                    break
                }
            }
            if (allConstant) {
                out.write(0x00) // SUBFRAME_CONSTANT
                out.write(firstHi)
                out.write(firstLo)
            } else {
                out.write(0x02) // SUBFRAME_VERBATIM
                for (s in 0 until sampleCount) {
                    val base = s * 4 + ch * 2
                    out.write(pcmLe[base + 1].toInt() and 0xFF) // Big-endian high byte
                    out.write(pcmLe[base].toInt() and 0xFF)     // Big-endian low byte
                }
            }
        }

        val frameWithoutFooter = out.toByteArray()
        val crc16 = flacCrc16(frameWithoutFooter, 0, frameWithoutFooter.size)
        out.write((crc16 ushr 8) and 0xFF)
        out.write(crc16 and 0xFF)
        return out.toByteArray()
    }

    private fun writeFlacUtf8Number(out: ByteArrayOutputStream, value: Long) {
        when {
            value < 0x80L -> out.write(value.toInt())
            value < 0x800L -> {
                out.write((0xC0 or (value ushr 6).toInt()))
                out.write((0x80 or (value and 0x3FL).toInt()))
            }
            value < 0x10000L -> {
                out.write((0xE0 or (value ushr 12).toInt()))
                out.write((0x80 or ((value ushr 6) and 0x3FL).toInt()))
                out.write((0x80 or (value and 0x3FL).toInt()))
            }
            value < 0x200000L -> {
                out.write((0xF0 or (value ushr 18).toInt()))
                out.write((0x80 or ((value ushr 12) and 0x3FL).toInt()))
                out.write((0x80 or ((value ushr 6) and 0x3FL).toInt()))
                out.write((0x80 or (value and 0x3FL).toInt()))
            }
            else -> {
                out.write((0xF8 or (value ushr 24).toInt()))
                out.write((0x80 or ((value ushr 18) and 0x3FL).toInt()))
                out.write((0x80 or ((value ushr 12) and 0x3FL).toInt()))
                out.write((0x80 or ((value ushr 6) and 0x3FL).toInt()))
                out.write((0x80 or (value and 0x3FL).toInt()))
            }
        }
    }

    private fun flacCrc8(buf: ByteArray, off: Int, len: Int): Int {
        var crc = 0
        for (i in 0 until len) {
            crc = crc xor (buf[off + i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc and 0xFF
    }

    private fun flacCrc16(buf: ByteArray, off: Int, len: Int): Int {
        var crc = 0
        for (i in 0 until len) {
            crc = crc xor ((buf[off + i].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    // ==================== Pure Kotlin MPEG-1 Layer III 320 kbps CBR Encoder ====================

    private suspend fun ripAsMp3320(
        sectorSource: RandomAccessSectorSource,
        track: InspectedAudioTrack,
        totalPcmBytes: Long,
        albumTitle: String,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        output.write(buildId3v2Tag(track, albumTitle))

        val encoder = Mpeg1Layer3Cbr320Encoder()
        val startBytePos = track.startSector * CD_SECTOR_SIZE.toLong()
        val samplesPerFrame = 1152 // MPEG-1 Layer III: 2 granules * 576 samples
        val pcmChunk = ByteArray(samplesPerFrame * 4)
        var offsetBytes = 0L

        while (offsetBytes < totalPcmBytes) {
            currentCoroutineContext().ensureActive()
            pcmChunk.fill(0)
            val want = minOf(pcmChunk.size.toLong(), totalPcmBytes - offsetBytes).toInt()
            var got = 0
            while (got < want) {
                val n = sectorSource.readRawBytesAt(startBytePos + offsetBytes + got, pcmChunk, got, want - got)
                if (n <= 0) break
                got += n
            }
            if (got <= 0) break
            val mp3Frame = encoder.encodeFrame(pcmChunk)
            output.write(mp3Frame)
            offsetBytes += got
            onProgress?.invoke(offsetBytes, totalPcmBytes)
        }
    }

    private fun buildId3v2Tag(track: InspectedAudioTrack, albumTitle: String): ByteArray {
        val framesOut = ByteArrayOutputStream()
        fun addTextFrame(frameId: String, text: String) {
            if (text.isBlank()) return
            val payload = ByteArrayOutputStream().apply {
                write(0x03) // UTF-8
                write(text.toByteArray(StandardCharsets.UTF_8))
            }.toByteArray()
            framesOut.write(frameId.toByteArray(StandardCharsets.US_ASCII), 0, 4)
            framesOut.write(
                byteArrayOf(
                    ((payload.size ushr 24) and 0xFF).toByte(),
                    ((payload.size ushr 16) and 0xFF).toByte(),
                    ((payload.size ushr 8) and 0xFF).toByte(),
                    (payload.size and 0xFF).toByte(),
                    0, 0
                )
            )
            framesOut.write(payload)
        }
        addTextFrame("TIT2", track.title.ifBlank { "Track ${track.trackNumber}" })
        if (track.performer.isNotBlank()) addTextFrame("TPE1", track.performer)
        if (albumTitle.isNotBlank()) addTextFrame("TALB", albumTitle)
        addTextFrame("TRCK", "%02d".format(track.trackNumber))

        val body = framesOut.toByteArray()
        val size = body.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, // ID3v2.3
            0,
            ((size ushr 21) and 0x7F).toByte(),
            ((size ushr 14) and 0x7F).toByte(),
            ((size ushr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte()
        )
        return header + body
    }

    /**
     * Pure-Kotlin ISO 11172-3 MPEG-1 Layer III (320 kbps CBR, 44.1 kHz Stereo) Encoder.
     * Uses 32-band polyphase analysis filterbank, 36-tap sine-windowed MDCT, per-band scalefactors,
     * and ISO 11172-3 deterministic Count1 Table B coding + bit-budget matching for universal playback.
     */
    private class Mpeg1Layer3Cbr320Encoder {
        private val ringBuf = Array(2) { DoubleArray(512) }
        private val ringPos = IntArray(2) { 0 }
        private val prevSubband = Array(2) { Array(32) { DoubleArray(18) } }
        private var paddingSlotAcc = 0

        fun encodeFrame(pcm1152StereoLe: ByteArray): ByteArray {
            // Exact 320 kbps CBR padding cadence for 44.1 kHz: 144 * 320000 = 46,080,000; mod 44100 = 39600
            paddingSlotAcc += 39_600
            val padding = if (paddingSlotAcc >= SAMPLE_RATE) {
                paddingSlotAcc -= SAMPLE_RATE
                1
            } else {
                0
            }
            val frameBytes = 1044 + padding
            val mainDataBytes = frameBytes - 4 - 32
            val mainBitsTotal = mainDataBytes * 8
            val bitsPerGrCh = mainBitsTotal / 4 // 2016 bits/gr/ch (+ remainder in last)

            // 1. Deinterleave & run Polyphase + MDCT for 2 granules x 2 channels
            val mdctOut = Array(2) { Array(2) { DoubleArray(576) } }
            for (gr in 0 until 2) {
                for (ch in 0 until 2) {
                    val sbSamples = Array(18) { DoubleArray(32) }
                    for (t in 0 until 18) {
                        val sampleIdx = gr * 576 + t * 32
                        for (s in 0 until 32) {
                            val byteIdx = (sampleIdx + s) * 4 + ch * 2
                            val raw = ((pcm1152StereoLe[byteIdx + 1].toInt() shl 8) or
                                (pcm1152StereoLe[byteIdx].toInt() and 0xFF)).toShort().toDouble()
                            pushAndAnalyzeSubband(ch, raw / 32768.0, sbSamples[t])
                        }
                    }
                    // 18-point MDCT over 32 subbands with frequency inversion on odd bands/samples
                    for (sb in 0 until 32) {
                        val inp = DoubleArray(36)
                        for (k in 0 until 18) {
                            inp[k] = prevSubband[ch][sb][k]
                            inp[k + 18] = sbSamples[k][sb]
                            prevSubband[ch][sb][k] = sbSamples[k][sb]
                        }
                        for (i in 0 until 18) {
                            val signInv = if ((sb and 1) != 0 && (i and 1) != 0) -1.0 else 1.0
                            mdctOut[gr][ch][sb * 18 + i] = mdct36(inp, i) * signInv
                        }
                    }
                }
            }

            // 2. Quantize & pack Side Info + Main Data (self-contained, main_data_begin = 0)
            val sideBits = BitWriter(32)
            val mainBits = BitWriter(mainDataBytes)

            sideBits.writeBits(0, 9) // main_data_begin = 0
            sideBits.writeBits(0, 3) // private_bits = 0
            sideBits.writeBits(0, 8) // scfsi = 0 for both channels

            for (gr in 0 until 2) {
                for (ch in 0 until 2) {
                    val allocBits = if (gr == 1 && ch == 1) {
                        mainBitsTotal - bitsPerGrCh * 3
                    } else {
                        bitsPerGrCh
                    }
                    val xr = mdctOut[gr][ch]
                    val (globalGain, sfBands, qVals) = quantizeForCount1(xr)

                    // Side Info for (gr, ch): 59 bits
                    sideBits.writeBits(allocBits, 12) // part2_3_length
                    sideBits.writeBits(0, 9)          // big_values = 0 (all bins coded via Count1 Table B)
                    sideBits.writeBits(globalGain.coerceIn(0, 255), 8)
                    sideBits.writeBits(14, 4)         // scalefac_compress = 14 (slen1=4 bits sfb 0..10, slen2=2 bits sfb 11..20)
                    sideBits.writeBits(0, 1)          // window_switching_flag = 0
                    sideBits.writeBits(0, 5)          // table_select[0]
                    sideBits.writeBits(0, 5)          // table_select[1]
                    sideBits.writeBits(0, 5)          // table_select[2]
                    sideBits.writeBits(0, 4)          // region0_count
                    sideBits.writeBits(0, 3)          // region1_count
                    sideBits.writeBits(0, 1)          // preflag = 0
                    sideBits.writeBits(1, 1)          // scalefac_scale = 1 (step factor 2^(sf))
                    sideBits.writeBits(1, 1)          // count1table_select = 1 (Table B)

                    // Main Data for (gr, ch): exact allocBits bits
                    var bitsWritten = 0
                    for (sfb in 0 until 21) {
                        val bLen = if (sfb < 11) 4 else 2
                        mainBits.writeBits(sfBands[sfb], bLen)
                        bitsWritten += bLen
                    }
                    // Write 144 Count1 quads (4*144 = 576 spectral bins) using Table B:
                    // Codeword = (!quadMask) & 0xF (4 bits) + 1 sign bit per non-zero value
                    for (q in 0 until 144) {
                        if (bitsWritten + 8 > allocBits) break
                        val idx = q * 4
                        var zeroOneMask = 0
                        var signs = 0
                        var signCount = 0
                        for (k in 0 until 4) {
                            val v = qVals[idx + k]
                            if (v != 0) {
                                zeroOneMask = zeroOneMask or (1 shl (3 - k))
                                signs = (signs shl 1) or (if (v < 0) 1 else 0)
                                signCount++
                            }
                        }
                        mainBits.writeBits(zeroOneMask xor 0x0F, 4)
                        if (signCount > 0) mainBits.writeBits(signs, signCount)
                        bitsWritten += 4 + signCount
                    }
                    // Pad remainder of allocBits with zeros cleanly
                    while (bitsWritten < allocBits) {
                        val chunk = minOf(32, allocBits - bitsWritten)
                        mainBits.writeBits(0, chunk)
                        bitsWritten += chunk
                    }
                }
            }

            val frame = ByteArray(frameBytes)
            // MPEG-1 Layer III 320 kbps 44.1 kHz Stereo Header
            frame[0] = 0xFF.toByte()
            frame[1] = 0xFB.toByte()
            frame[2] = (0xE0 or (padding shl 1)).toByte()
            frame[3] = 0x04 // Stereo, Original=1
            val sBytes = sideBits.toByteArray()
            val mBytes = mainBits.toByteArray()
            System.arraycopy(sBytes, 0, frame, 4, minOf(32, sBytes.size))
            System.arraycopy(mBytes, 0, frame, 36, minOf(mainDataBytes, mBytes.size))
            return frame
        }

        private fun pushAndAnalyzeSubband(ch: Int, sample: Double, outSb32: DoubleArray) {
            val pos = (ringPos[ch] - 1 + 512) and 511
            ringPos[ch] = pos
            ringBuf[ch][pos] = sample
            // Simplified polyphase prototype window sum across 8 groups of 64
            val y = DoubleArray(64)
            for (i in 0 until 64) {
                var sum = 0.0
                for (j in 0 until 8) {
                    val idx = (i + j * 64)
                    val rIdx = (pos + idx) and 511
                    sum += ringBuf[ch][rIdx] * ENWINDOW_APPROX[idx]
                }
                y[i] = sum
            }
            for (k in 0 until 32) {
                var acc = 0.0
                for (i in 0 until 64) {
                    acc += POLYPHASE_COS[k][i] * y[i]
                }
                outSb32[k] = acc
            }
        }

        private fun mdct36(inp: DoubleArray, k: Int): Double {
            var sum = 0.0
            for (n in 0 until 36) {
                sum += inp[n] * SINE_WIN_36[n] * MDCT_COS_36[k][n]
            }
            return sum
        }

        private data class QuantizedGrCh(
            val globalGain: Int,
            val sfBands: IntArray,
            val qVals: IntArray
        )

        private fun quantizeForCount1(xr: DoubleArray): QuantizedGrCh {
            var peak = 0.0
            for (v in xr) {
                val av = abs(v)
                if (av > peak) peak = av
            }
            // Choose globalGain so max band scales into Count1 active threshold smoothly
            val targetStep = (peak * 1.15).coerceAtLeast(1e-6)
            // ISO 11172-3 step = 2^((g - 210) / 4) -> g = 210 + 4 * log2(step)
            val gFloat = 210.0 + 4.0 * (kotlin.math.ln(targetStep) / kotlin.math.ln(2.0))
            val globalGain = gFloat.roundToInt().coerceIn(80, 250)
            val baseStep = 2.0.pow((globalGain - 210) / 4.0)

            val sfBands = IntArray(21)
            val qVals = IntArray(576)
            for (sfb in 0 until 21) {
                val start = SFB_L_STARTS[sfb]
                val end = SFB_L_STARTS[sfb + 1]
                var bandMax = 0.0
                for (i in start until end) {
                    val av = abs(xr[i])
                    if (av > bandMax) bandMax = av
                }
                val maxSf = if (sfb < 11) 15 else 3
                var bestSf = 0
                if (bandMax > 0.0 && bandMax < baseStep * 0.5) {
                    val ratio = baseStep / bandMax
                    bestSf = (kotlin.math.ln(ratio) / kotlin.math.ln(2.0)).toInt().coerceIn(0, maxSf)
                }
                sfBands[sfb] = bestSf
                val bandStep = baseStep * 2.0.pow(-bestSf.toDouble())
                for (i in start until end) {
                    val norm = abs(xr[i]) / bandStep
                    val mag = if (norm >= 0.45) 1 else 0
                    qVals[i] = if (xr[i] < 0.0) -mag else mag
                }
            }
            return QuantizedGrCh(globalGain, sfBands, qVals)
        }

        private class BitWriter(capacityBytes: Int) {
            private val data = ByteArray(capacityBytes + 8)
            private var bitPos = 0

            fun writeBits(value: Int, count: Int) {
                for (i in count - 1 downTo 0) {
                    val bit = (value ushr i) and 1
                    val byteIdx = bitPos ushr 3
                    val bitInByte = 7 - (bitPos and 7)
                    if (bit != 0) {
                        data[byteIdx] = (data[byteIdx].toInt() or (1 shl bitInByte)).toByte()
                    }
                    bitPos++
                }
            }

            fun toByteArray(): ByteArray {
                val len = (bitPos + 7) / 8
                return data.copyOf(len)
            }
        }

        companion object {
            // Standard ISO 11172-3 44.1 kHz long-block scalefactor band boundaries (21 bands + end 576)
            private val SFB_L_STARTS = intArrayOf(
                0, 4, 8, 12, 16, 20, 24, 30, 36, 44, 52, 62, 74, 90, 110, 134, 162, 196, 238, 288, 342, 576
            )

            private val ENWINDOW_APPROX = DoubleArray(512) { i ->
                // Smooth normalized Lanczos-sinc low-pass prototype window for 32-band filterbank
                val x = (i - 255.5) / 32.0
                val sinc = if (abs(x) < 1e-6) 1.0 else sin(PI * x) / (PI * x)
                val hann = 0.5 * (1.0 - cos(2.0 * PI * i / 511.0))
                sinc * hann
            }

            private val POLYPHASE_COS = Array(32) { k ->
                DoubleArray(64) { i ->
                    cos(((2 * k + 1) * (16 + i) * PI) / 64.0)
                }
            }

            private val SINE_WIN_36 = DoubleArray(36) { n ->
                sin(PI / 36.0 * (n + 0.5))
            }

            private val MDCT_COS_36 = Array(18) { k ->
                DoubleArray(36) { n ->
                    cos((PI / 36.0) * (2.0 * n + 1.0 + 18.0) * (2.0 * k + 1.0))
                }
            }
        }
    }
}
