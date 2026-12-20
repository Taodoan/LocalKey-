package com.kbtr.aikeyboard.pinyin

data class PinyinCandidate(
    val text: String,
    val pinyinDisplay: String,
    val consumedLength: Int,
    val isPhrase: Boolean = text.length > 1,
)

object PinyinEngine {

    private const val MAX_SYLLABLE_LEN = 6

    internal data class SyllableSegment(
        val syllable: String,
        val rawStart: Int,
        val rawEnd: Int,
    )

    internal data class SegmentationResult(
        val segments: List<SyllableSegment>,
        val leftoverClean: String,
        val fullCoverage: Boolean,
    )

    fun lookupCandidates(rawInput: String, maxResults: Int = 24): List<PinyinCandidate> {
        if (maxResults <= 0) return emptyList()
        val raw = normalizeRaw(rawInput)
        val clean = raw.replace("'", "")
        if (clean.isEmpty()) return emptyList()

        val hasApostrophe = raw.contains('\'')
        val seg = segmentWithMetadata(raw)
        val fullPinyinDisplay = if (seg.segments.isNotEmpty() && seg.fullCoverage) {
            seg.segments.joinToString(" ") { it.syllable }
        } else {
            formatComposingDisplay(raw)
        }

        val results = ArrayList<PinyinCandidate>(maxResults)
        val seenText = HashSet<String>(maxResults * 2)

        fun addUnique(candidate: PinyinCandidate) {
            if (results.size >= maxResults) return
            if (seenText.add(candidate.text)) {
                results.add(candidate)
            }
        }

        val singleSyllableChars = if (!hasApostrophe) PinyinDictionary.charsForSyllable(clean) else emptyList()
        val isSingleExactSyllable = singleSyllableChars.isNotEmpty()

        // When input is a valid single syllable without apostrophe (e.g. "xian", "qie", "ni"),
        // rank single-syllable characters ("先", "切", "你") BEFORE split phrases ("西安", "企鹅").
        if (isSingleExactSyllable) {
            for (ch in singleSyllableChars) {
                addUnique(
                    PinyinCandidate(
                        text = ch,
                        pinyinDisplay = clean,
                        consumedLength = raw.length,
                        isPhrase = false,
                    ),
                )
            }
        }

        // Exact phrase matches for clean input (top-ranked when !isSingleExactSyllable, e.g. "xi'an", "qi'e", "nihao")
        val exactPhrases = PinyinDictionary.exactPhrases(clean)
        for (phrase in exactPhrases) {
            addUnique(
                PinyinCandidate(
                    text = phrase,
                    pinyinDisplay = fullPinyinDisplay,
                    consumedLength = raw.length,
                    isPhrase = phrase.length > 1,
                ),
            )
        }

        // Prefix phrase matches (when clean >= 2 chars, and not explicitly split by apostrophe)
        if (clean.length >= 2 && !hasApostrophe) {
            val prefixLimit = if (isSingleExactSyllable) 4 else 6
            for ((phrase, key) in PinyinDictionary.prefixPhrases(clean, limit = prefixLimit)) {
                addUnique(
                    PinyinCandidate(
                        text = phrase,
                        pinyinDisplay = key,
                        consumedLength = raw.length,
                        isPhrase = phrase.length > 1,
                    ),
                )
            }
        }

        // Multi-syllable segmentation synthesis & first-syllable partial consumption
        if (seg.segments.isNotEmpty()) {
            if (seg.segments.size >= 2 && seg.fullCoverage) {
                val synthesized = buildString(seg.segments.size) {
                    for (s in seg.segments) {
                        val firstChar = PinyinDictionary.charsForSyllable(s.syllable).firstOrNull()
                        if (firstChar != null) append(firstChar)
                    }
                }
                if (synthesized.length >= 2) {
                    addUnique(
                        PinyinCandidate(
                            text = synthesized,
                            pinyinDisplay = fullPinyinDisplay,
                            consumedLength = raw.length,
                            isPhrase = true,
                        ),
                    )
                }
            }

            if (!isSingleExactSyllable) {
                val first = seg.segments.first()
                val hasUnsegmentedPrefix = first.rawStart > 0 &&
                    raw.substring(0, first.rawStart).any { it in 'a'..'z' }
                if (!hasUnsegmentedPrefix) {
                    var firstRawLen = first.rawEnd
                    while (firstRawLen < raw.length && raw[firstRawLen] == '\'') {
                        firstRawLen++
                    }
                    for (ch in PinyinDictionary.charsForSyllable(first.syllable)) {
                        addUnique(
                            PinyinCandidate(
                                text = ch,
                                pinyinDisplay = first.syllable,
                                consumedLength = firstRawLen,
                                isPhrase = false,
                            ),
                        )
                    }
                }
            }
        }

        // Partial single-syllable prefix matches (e.g. "zh", "ni", "nih")
        val partialTarget = if (seg.segments.isEmpty()) clean else ""
        if (partialTarget.isNotEmpty()) {
            for (syl in PinyinDictionary.prefixSyllables(partialTarget, limit = 8)) {
                val chars = PinyinDictionary.charsForSyllable(syl)
                for (ch in chars.take(3)) {
                    addUnique(
                        PinyinCandidate(
                            text = ch,
                            pinyinDisplay = syl,
                            consumedLength = raw.length,
                            isPhrase = false,
                        ),
                    )
                }
            }
        } else if (isSingleExactSyllable && results.size < maxResults) {
            for (syl in PinyinDictionary.prefixSyllables(clean, limit = 6)) {
                if (syl == clean) continue
                val chars = PinyinDictionary.charsForSyllable(syl)
                for (ch in chars.take(2)) {
                    addUnique(
                        PinyinCandidate(
                            text = ch,
                            pinyinDisplay = syl,
                            consumedLength = raw.length,
                            isPhrase = false,
                        ),
                    )
                }
            }
        }

        return results
    }

    fun formatComposingDisplay(rawInput: String): String {
        val raw = normalizeRaw(rawInput)
        if (raw.isEmpty()) return ""
        val seg = segmentWithMetadata(raw)
        if (seg.segments.isEmpty()) {
            return raw.replace("'", " ").trim().replace(Regex("\\s+"), " ")
        }
        val tokens = ArrayList<String>(seg.segments.size + 2)
        var cursor = 0
        fun emitGap(from: Int, to: Int) {
            if (from >= to) return
            val gap = raw.substring(from, to)
            for (part in gap.split('\'')) {
                if (part.isNotEmpty()) tokens.add(part)
            }
        }
        for (s in seg.segments) {
            emitGap(cursor, s.rawStart)
            tokens.add(s.syllable)
            cursor = s.rawEnd
        }
        emitGap(cursor, raw.length)
        return tokens.joinToString(" ")
    }

    internal fun segmentSyllables(rawInput: String): List<String> {
        val raw = normalizeRaw(rawInput)
        if (raw.isEmpty()) return emptyList()
        return segmentWithMetadata(raw).segments.map { it.syllable }
    }

    private fun normalizeRaw(rawInput: String): String {
        return rawInput.lowercase().filter { it in 'a'..'z' || it == '\'' }
    }

    private fun segmentWithMetadata(raw: String): SegmentationResult {
        val allSegments = ArrayList<SyllableSegment>()
        val leftover = StringBuilder()
        var fullCoverage = true

        var i = 0
        while (i < raw.length) {
            while (i < raw.length && raw[i] == '\'') i++
            if (i >= raw.length) break
            val chunkStart = i
            while (i < raw.length && raw[i] != '\'') i++
            val chunk = raw.substring(chunkStart, i)
            val chunkResult = segmentContiguousChunk(chunk, chunkStart)
            allSegments.addAll(chunkResult.segments)
            if (!chunkResult.fullCoverage) {
                fullCoverage = false
                if (chunkResult.leftoverClean.isNotEmpty()) {
                    leftover.append(chunkResult.leftoverClean)
                }
            }
        }

        return SegmentationResult(
            segments = allSegments,
            leftoverClean = leftover.toString(),
            fullCoverage = fullCoverage && allSegments.isNotEmpty(),
        )
    }

    /**
     * DP segmentation of a contiguous a-z chunk:
     * Maximizes covered valid Pinyin characters; ties broken by fewer syllables (longer syllables).
     */
    private fun segmentContiguousChunk(chunk: String, baseRawOffset: Int): SegmentationResult {
        val n = chunk.length
        if (n == 0) return SegmentationResult(emptyList(), "", true)

        // dpCovered[i] = max valid chars covered in chunk[i..n)
        // dpCount[i] = min syllable count achieving dpCovered[i]
        // dpNext[i] = end index (> i) of chosen step, negative if 1-char skip
        val dpCovered = IntArray(n + 1)
        val dpCount = IntArray(n + 1)
        val dpNext = IntArray(n + 1)

        for (i in n - 1 downTo 0) {
            // Default: skip 1 char
            var bestCovered = dpCovered[i + 1]
            var bestCount = dpCount[i + 1]
            var bestNext = -(i + 1)

            val maxEnd = (i + MAX_SYLLABLE_LEN).coerceAtMost(n)
            for (end in maxEnd downTo i + 1) {
                val sub = chunk.substring(i, end)
                if (PinyinDictionary.isValidSyllable(sub)) {
                    val candCovered = (end - i) + dpCovered[end]
                    val candCount = 1 + dpCount[end]
                    if (candCovered > bestCovered || (candCovered == bestCovered && candCount < bestCount)) {
                        bestCovered = candCovered
                        bestCount = candCount
                        bestNext = end
                    }
                }
            }

            dpCovered[i] = bestCovered
            dpCount[i] = bestCount
            dpNext[i] = bestNext
        }

        val segments = ArrayList<SyllableSegment>()
        val leftover = StringBuilder()
        var pos = 0
        while (pos < n) {
            val next = dpNext[pos]
            if (next > 0) {
                segments.add(
                    SyllableSegment(
                        syllable = chunk.substring(pos, next),
                        rawStart = baseRawOffset + pos,
                        rawEnd = baseRawOffset + next,
                    ),
                )
                pos = next
            } else {
                leftover.append(chunk[pos])
                pos = -next
            }
        }

        return SegmentationResult(
            segments = segments,
            leftoverClean = leftover.toString(),
            fullCoverage = leftover.isEmpty() && dpCovered[0] == n,
        )
    }
}

class PinyinComposer {
    var rawBuffer: String = ""
        private set

    val isEmpty: Boolean
        get() = rawBuffer.isEmpty()

    val composingDisplay: String
        get() = if (rawBuffer.isEmpty()) "" else PinyinEngine.formatComposingDisplay(rawBuffer)

    var candidates: List<PinyinCandidate> = emptyList()
        private set

    fun appendChar(ch: Char): List<PinyinCandidate> {
        val lower = ch.lowercaseChar()
        val canAppend = lower in 'a'..'z' ||
            (lower == '\'' && rawBuffer.isNotEmpty() && !rawBuffer.endsWith("'"))
        if (canAppend && rawBuffer.length < 48) {
            rawBuffer += lower
            refresh()
        }
        return candidates
    }

    fun backspace(): List<PinyinCandidate> {
        if (rawBuffer.isNotEmpty()) {
            rawBuffer = rawBuffer.dropLast(1)
            refresh()
        }
        return candidates
    }

    fun selectCandidate(candidate: PinyinCandidate): String {
        val consume = candidate.consumedLength.coerceIn(0, rawBuffer.length)
        rawBuffer = rawBuffer.drop(consume).dropWhile { it == '\'' }
        refresh()
        return candidate.text
    }

    fun commitTopOrRaw(): String? {
        if (rawBuffer.isEmpty()) return null
        val top = candidates.firstOrNull()
        if (top != null) {
            return selectCandidate(top)
        }
        return commitRawAndClear()
    }

    fun commitRawAndClear(): String {
        val raw = rawBuffer
        reset()
        return raw
    }

    fun reset() {
        rawBuffer = ""
        candidates = emptyList()
    }

    private fun refresh() {
        candidates = if (rawBuffer.isEmpty()) emptyList() else PinyinEngine.lookupCandidates(rawBuffer)
    }
}
