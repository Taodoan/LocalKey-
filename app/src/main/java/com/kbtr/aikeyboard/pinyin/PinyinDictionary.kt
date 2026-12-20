package com.kbtr.aikeyboard.pinyin

import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

object PinyinDictionary {

    private class DictionaryData(
        val syllables: Map<String, List<String>>,
        val sortedSyllables: List<String>,
        val phrases: Map<String, List<String>>,
        val sortedPhraseKeys: List<String>,
    )

    private val data: DictionaryData by lazy { loadDictionary() }

    val isLoaded: Boolean
        get() = data.syllables.isNotEmpty() && data.phrases.isNotEmpty()

    val syllableCount: Int
        get() = data.syllables.size

    val phraseKeyCount: Int
        get() = data.phrases.size

    val totalPhraseCount: Int
        get() = data.phrases.values.sumOf { it.size }

    fun isValidSyllable(syllable: String): Boolean = data.syllables.containsKey(syllable)

    fun charsForSyllable(syllable: String): List<String> =
        data.syllables[syllable] ?: emptyList()

    fun exactPhrases(pinyinKey: String): List<String> =
        data.phrases[pinyinKey] ?: emptyList()

    fun prefixPhrases(prefix: String, limit: Int = 4): List<Pair<String, String>> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val keys = data.sortedPhraseKeys
        val startIdx = lowerBound(keys, prefix)
        val result = ArrayList<Pair<String, String>>(limit)
        for (i in startIdx until keys.size) {
            val key = keys[i]
            if (!key.startsWith(prefix)) break
            if (key == prefix) continue
            val list = data.phrases[key] ?: continue
            for (phrase in list) {
                result.add(phrase to key)
                if (result.size >= limit) return result
            }
        }
        return result
    }

    fun prefixSyllables(prefix: String, limit: Int = 8): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val keys = data.sortedSyllables
        val startIdx = lowerBound(keys, prefix)
        val result = ArrayList<String>(limit)
        for (i in startIdx until keys.size) {
            val key = keys[i]
            if (!key.startsWith(prefix)) break
            result.add(key)
            if (result.size >= limit) break
        }
        return result
    }

    private fun lowerBound(sorted: List<String>, target: String): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < target) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun loadDictionary(): DictionaryData {
        val syllableMap = LinkedHashMap<String, MutableList<String>>(512)
        val phraseMap = LinkedHashMap<String, MutableList<String>>(2048)

        val stream = PinyinDictionary::class.java.getResourceAsStream("/pinyin_dict.tsv")
            ?: return DictionaryData(emptyMap(), emptyList(), emptyMap(), emptyList())

        stream.use { input ->
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                        val parts = trimmed.split('\t')
                        if (parts.size >= 3) {
                            val type = parts[0]
                            val key = parts[1].trim().lowercase()
                            val entries = parts[2].trim().split(' ').filter { it.isNotEmpty() }
                            if (key.isNotEmpty() && entries.isNotEmpty()) {
                                when (type) {
                                    "S" -> {
                                        val bucket = syllableMap.getOrPut(key) { ArrayList(entries.size) }
                                        for (entry in entries) {
                                            if (!bucket.contains(entry)) bucket.add(entry)
                                        }
                                    }
                                    "P" -> {
                                        val bucket = phraseMap.getOrPut(key) { ArrayList(entries.size) }
                                        for (entry in entries) {
                                            if (!bucket.contains(entry)) bucket.add(entry)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    line = reader.readLine()
                }
            }
        }

        val sortedSyllables = syllableMap.keys.sorted()
        val sortedPhraseKeys = phraseMap.keys.sorted()
        return DictionaryData(
            syllables = syllableMap,
            sortedSyllables = sortedSyllables,
            phrases = phraseMap,
            sortedPhraseKeys = sortedPhraseKeys,
        )
    }
}
