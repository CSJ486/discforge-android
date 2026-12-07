package com.example.engine

import com.example.model.DiscTrackDescriptor
import com.example.model.ParsedCueOrCcdSheet
import java.util.Locale

object CcdCueSheetParser {

    fun parseCcd(text: String): ParsedCueOrCcdSheet {
        var version = "3"
        var sessions = 1
        var tocEntries = 0
        var scrambled = false

        var currentSection = ""
        val trackModes = sortedMapOf<Int, Int>()
        val trackIndices = sortedMapOf<Int, Long>()
        val entryModes = mutableMapOf<Int, Pair<Int, Long>>() // point -> (control, plba)

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#")) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length - 1).trim()
                return@forEach
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) return@forEach
            val key = line.substring(0, eqIdx).trim()
            val value = line.substring(eqIdx + 1).trim()

            when {
                currentSection.equals("CloneCD", ignoreCase = true) -> {
                    if (key.equals("Version", ignoreCase = true)) version = value
                }
                currentSection.equals("Disc", ignoreCase = true) -> {
                    when {
                        key.equals("Sessions", ignoreCase = true) -> sessions = value.toIntOrNull() ?: 1
                        key.equals("TocEntries", ignoreCase = true) -> tocEntries = value.toIntOrNull() ?: 0
                        key.equals("DataTracksScrambled", ignoreCase = true) -> scrambled = value == "1"
                    }
                }
                currentSection.startsWith("TRACK ", ignoreCase = true) -> {
                    val trackNum = currentSection.substringAfter("TRACK ", "").trim().toIntOrNull() ?: return@forEach
                    when {
                        key.equals("MODE", ignoreCase = true) -> {
                            trackModes[trackNum] = value.toIntOrNull() ?: 1
                        }
                        key.equals("INDEX 1", ignoreCase = true) -> {
                            trackIndices[trackNum] = value.toLongOrNull() ?: 0L
                        }
                        key.equals("INDEX 0", ignoreCase = true) && !trackIndices.containsKey(trackNum) -> {
                            trackIndices[trackNum] = value.toLongOrNull() ?: 0L
                        }
                    }
                }
                currentSection.startsWith("Entry ", ignoreCase = true) -> {
                    val idx = currentSection.substringAfter("Entry ", "").trim().toIntOrNull() ?: return@forEach
                    if (key.equals("PLBA", ignoreCase = true)) {
                        val plba = value.toLongOrNull() ?: 0L
                        val existing = entryModes[idx]
                        entryModes[idx] = (existing?.first ?: 0x14) to plba
                    } else if (key.equals("Control", ignoreCase = true)) {
                        val ctrl = parseHexOrInt(value)
                        val existing = entryModes[idx]
                        entryModes[idx] = ctrl to (existing?.second ?: 0L)
                    }
                }
            }
        }

        val tracks = if (trackModes.isNotEmpty() || trackIndices.isNotEmpty()) {
            val allTrackNums = (trackModes.keys + trackIndices.keys).toSortedSet()
            val ordered = allTrackNums.toList()
            ordered.mapIndexed { idx, trackNum ->
                val modeInt = trackModes[trackNum] ?: 1
                val start = trackIndices[trackNum] ?: 0L
                val nextStart = if (idx + 1 < ordered.size) trackIndices[ordered[idx + 1]] else null
                val frames = if (nextStart != null && nextStart > start) nextStart - start else 0L
                val isAudio = modeInt == 0
                val isMode2 = modeInt == 2
                DiscTrackDescriptor(
                    trackNumber = trackNum,
                    modeLabel = when (modeInt) {
                        0 -> "AUDIO"
                        2 -> "MODE2_RAW"
                        else -> "MODE1_RAW"
                    },
                    sectorSize = 2352,
                    startLba = start,
                    frameCount = frames,
                    controlFlags = if (isAudio) 0x10 else 0x14,
                    isAudio = isAudio,
                    isMode2 = isMode2
                )
            }
        } else {
            listOf(
                DiscTrackDescriptor(
                    trackNumber = 1,
                    modeLabel = "MODE1_RAW",
                    sectorSize = 2352,
                    startLba = 0L,
                    isAudio = false,
                    isMode2 = false
                )
            )
        }

        return ParsedCueOrCcdSheet(
            formatLabel = "CloneCD (.ccd)",
            version = version,
            sessions = sessions,
            tocEntries = tocEntries,
            dataTracksScrambled = scrambled,
            tracks = tracks,
            rawText = text
        )
    }

    fun parseCue(text: String): ParsedCueOrCcdSheet {
        var fileRef: String? = null
        val tracks = mutableListOf<DiscTrackDescriptor>()
        var currentTrackNum: Int? = null
        var currentMode = "MODE1/2352"
        var currentSectorSize = 2352
        var currentIndex0: Long? = null

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("REM", ignoreCase = true)) return@forEach
            val upper = line.uppercase(Locale.US)
            when {
                upper.startsWith("FILE ") -> {
                    val firstQuote = line.indexOf('"')
                    val lastQuote = line.lastIndexOf('"')
                    fileRef = if (firstQuote >= 0 && lastQuote > firstQuote) {
                        line.substring(firstQuote + 1, lastQuote)
                    } else {
                        line.substringAfter("FILE ").substringBeforeLast(' ').trim()
                    }
                }
                upper.startsWith("TRACK ") -> {
                    val parts = line.split(Regex("\\s+"))
                    currentTrackNum = parts.getOrNull(1)?.toIntOrNull()
                    currentMode = parts.getOrNull(2)?.uppercase(Locale.US) ?: "MODE1/2352"
                    currentSectorSize = currentMode.substringAfter('/', "").toIntOrNull() ?: 2352
                    currentIndex0 = null
                }
                upper.startsWith("INDEX ") -> {
                    val parts = line.split(Regex("\\s+"))
                    val idxNo = parts.getOrNull(1)?.toIntOrNull()
                    val msf = parts.getOrNull(2)?.let(::parseMsfToLba) ?: 0L
                    val tNum = currentTrackNum ?: return@forEach
                    if (idxNo == 0) {
                        currentIndex0 = msf
                    } else if (idxNo == 1) {
                        val isAudio = currentMode.contains("AUDIO")
                        val isMode2 = currentMode.contains("MODE2")
                        val pregap = if (currentIndex0 != null && msf >= currentIndex0!!) msf - currentIndex0!! else 0L
                        tracks.add(
                            DiscTrackDescriptor(
                                trackNumber = tNum,
                                modeLabel = when {
                                    isAudio -> "AUDIO"
                                    isMode2 -> "MODE2_RAW"
                                    else -> "MODE1_RAW"
                                },
                                sectorSize = currentSectorSize,
                                startLba = msf,
                                pregapFrames = pregap,
                                controlFlags = if (isAudio) 0x10 else 0x14,
                                isAudio = isAudio,
                                isMode2 = isMode2
                            )
                        )
                    }
                }
            }
        }

        val resolved = tracks.mapIndexed { idx, t ->
            val next = tracks.getOrNull(idx + 1)
            val count = if (next != null && next.startLba > t.startLba) next.startLba - t.startLba else t.frameCount
            t.copy(frameCount = count)
        }.ifEmpty {
            listOf(
                DiscTrackDescriptor(
                    trackNumber = 1,
                    modeLabel = "MODE1_RAW",
                    sectorSize = 2352,
                    startLba = 0L
                )
            )
        }

        return ParsedCueOrCcdSheet(
            formatLabel = "CUE Sheet (.cue)",
            version = "1",
            sessions = 1,
            tocEntries = resolved.size,
            referencedImageFilename = fileRef,
            tracks = resolved,
            rawText = text
        )
    }

    fun buildCcdDescriptor(
        tracks: List<DiscTrackDescriptor>,
        totalSectors: Long,
        defaultIsMode2: Boolean = false
    ): String {
        val effectiveTracks = tracks.ifEmpty {
            listOf(
                DiscTrackDescriptor(
                    trackNumber = 1,
                    modeLabel = if (defaultIsMode2) "MODE2_RAW" else "MODE1_RAW",
                    sectorSize = 2352,
                    startLba = 0L,
                    frameCount = totalSectors,
                    isAudio = false,
                    isMode2 = defaultIsMode2
                )
            )
        }
        val firstTrack = effectiveTracks.first()
        val lastTrack = effectiveTracks.last()
        val firstIsMode2 = firstTrack.isMode2
        val tocEntries = 3 + effectiveTracks.size

        fun lbaToMsfTriple(lbaWithPregap: Long): Triple<Int, Int, Int> {
            val frames = (lbaWithPregap + 150L).coerceAtLeast(0L)
            val m = (frames / (75L * 60L)).toInt()
            val s = ((frames / 75L) % 60L).toInt()
            val f = (frames % 75L).toInt()
            return Triple(m, s, f)
        }

        val (leadOutM, leadOutS, leadOutF) = lbaToMsfTriple(totalSectors)

        return buildString {
            appendLine("[CloneCD]")
            appendLine("Version=3")
            appendLine()
            appendLine("[Disc]")
            appendLine("TocEntries=$tocEntries")
            appendLine("Sessions=1")
            appendLine("DataTracksScrambled=0")
            appendLine("CDTextLength=0")
            appendLine()
            appendLine("[Session 1]")
            appendLine("PreGapMode=${if (firstIsMode2) 2 else if (firstTrack.isAudio) 0 else 1}")
            appendLine("PreGapSubC=0")
            appendLine()
            // Entry 0: Point 0xa0 (First track)
            appendLine("[Entry 0]")
            appendLine("Session=1")
            appendLine("Point=0xa0")
            appendLine("ADR=0x01")
            appendLine("Control=0x${if (firstTrack.isAudio) "00" else "04"}")
            appendLine("TrackNo=0")
            appendLine("AMin=0")
            appendLine("ASec=0")
            appendLine("AFrame=0")
            appendLine("ALBA=-150")
            appendLine("Zero=0")
            appendLine("PMin=${firstTrack.trackNumber}")
            appendLine("PSec=${if (firstTrack.isMode2) 32 else 0}")
            appendLine("PFrame=0")
            appendLine("PLBA=0")
            appendLine()
            // Entry 1: Point 0xa1 (Last track)
            appendLine("[Entry 1]")
            appendLine("Session=1")
            appendLine("Point=0xa1")
            appendLine("ADR=0x01")
            appendLine("Control=0x${if (lastTrack.isAudio) "00" else "04"}")
            appendLine("TrackNo=0")
            appendLine("AMin=0")
            appendLine("ASec=0")
            appendLine("AFrame=0")
            appendLine("ALBA=-150")
            appendLine("Zero=0")
            appendLine("PMin=${lastTrack.trackNumber}")
            appendLine("PSec=0")
            appendLine("PFrame=0")
            appendLine("PLBA=0")
            appendLine()
            // Entry 2: Point 0xa2 (Lead-out)
            appendLine("[Entry 2]")
            appendLine("Session=1")
            appendLine("Point=0xa2")
            appendLine("ADR=0x01")
            appendLine("Control=0x${if (lastTrack.isAudio) "00" else "04"}")
            appendLine("TrackNo=0")
            appendLine("AMin=0")
            appendLine("ASec=0")
            appendLine("AFrame=0")
            appendLine("ALBA=-150")
            appendLine("Zero=0")
            appendLine("PMin=$leadOutM")
            appendLine("PSec=$leadOutS")
            appendLine("PFrame=$leadOutF")
            appendLine("PLBA=$totalSectors")
            appendLine()

            effectiveTracks.forEachIndexed { idx, track ->
                val (m, s, f) = lbaToMsfTriple(track.startLba)
                val entryIdx = 3 + idx
                val ctrlHex = if (track.isAudio) "00" else "04"
                appendLine("[Entry $entryIdx]")
                appendLine("Session=1")
                appendLine("Point=0x%02x".format(Locale.US, track.trackNumber))
                appendLine("ADR=0x01")
                appendLine("Control=0x$ctrlHex")
                appendLine("TrackNo=0")
                appendLine("AMin=0")
                appendLine("ASec=0")
                appendLine("AFrame=0")
                appendLine("ALBA=-150")
                appendLine("Zero=0")
                appendLine("PMin=$m")
                appendLine("PSec=$s")
                appendLine("PFrame=$f")
                appendLine("PLBA=${track.startLba}")
                appendLine()
            }

            effectiveTracks.forEach { track ->
                val modeNum = when {
                    track.isAudio -> 0
                    track.isMode2 -> 2
                    else -> 1
                }
                appendLine("[TRACK ${track.trackNumber}]")
                appendLine("MODE=$modeNum")
                if (track.pregapFrames > 0L) {
                    appendLine("INDEX 0=${(track.startLba - track.pregapFrames).coerceAtLeast(0L)}")
                }
                appendLine("INDEX 1=${track.startLba}")
                appendLine()
            }
        }
    }

    fun buildCueSheet(
        primaryFilename: String,
        tracks: List<DiscTrackDescriptor>,
        defaultIsMode2: Boolean = false
    ): String {
        val effectiveTracks = tracks.ifEmpty {
            listOf(
                DiscTrackDescriptor(
                    trackNumber = 1,
                    modeLabel = if (defaultIsMode2) "MODE2_RAW" else "MODE1_RAW",
                    sectorSize = 2352,
                    startLba = 0L,
                    isAudio = false,
                    isMode2 = defaultIsMode2
                )
            )
        }
        return buildString {
            appendLine("FILE \"$primaryFilename\" BINARY")
            effectiveTracks.forEach { track ->
                val cueMode = when {
                    track.isAudio -> "AUDIO"
                    track.isMode2 -> "MODE2/2352"
                    else -> "MODE1/2352"
                }
                appendLine("  TRACK %02d %s".format(Locale.US, track.trackNumber, cueMode))
                if (track.pregapFrames > 0L) {
                    val pregapStart = (track.startLba - track.pregapFrames).coerceAtLeast(0L)
                    appendLine("    INDEX 00 ${formatLbaAsMsf(pregapStart)}")
                }
                appendLine("    INDEX 01 ${formatLbaAsMsf(track.startLba)}")
            }
        }
    }

    private fun formatLbaAsMsf(lba: Long): String {
        val safe = lba.coerceAtLeast(0L)
        val m = safe / (75L * 60L)
        val s = (safe / 75L) % 60L
        val f = safe % 75L
        return "%02d:%02d:%02d".format(Locale.US, m, s, f)
    }

    private fun parseMsfToLba(msf: String): Long {
        val parts = msf.trim().split(':')
        if (parts.size != 3) return 0L
        val m = parts[0].toLongOrNull() ?: 0L
        val s = parts[1].toLongOrNull() ?: 0L
        val f = parts[2].toLongOrNull() ?: 0L
        return (m * 60L + s) * 75L + f
    }

    private fun parseHexOrInt(raw: String): Int {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("0x", ignoreCase = true)) {
            trimmed.substring(2).toIntOrNull(16) ?: 0
        } else {
            trimmed.toIntOrNull() ?: 0
        }
    }
}
