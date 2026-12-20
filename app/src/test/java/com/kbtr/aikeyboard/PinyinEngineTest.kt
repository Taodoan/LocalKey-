package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.pinyin.PinyinComposer
import com.kbtr.aikeyboard.pinyin.PinyinDictionary
import com.kbtr.aikeyboard.pinyin.PinyinEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinEngineTest {

    @Test
    fun dictionaryLoadsSyllablesAndPhrases() {
        assertTrue(PinyinDictionary.isLoaded)
        assertTrue(PinyinDictionary.syllableCount > 100)
        assertTrue(PinyinDictionary.phraseKeyCount > 100)
        assertTrue(PinyinDictionary.isValidSyllable("ni"))
        assertTrue(PinyinDictionary.charsForSyllable("ni").contains("你"))
        assertTrue(PinyinDictionary.exactPhrases("nihao").contains("你好"))
    }

    @Test
    fun singleSyllableLookupReturnsExpectedHanziFirst() {
        val ni = PinyinEngine.lookupCandidates("ni")
        assertTrue(ni.isNotEmpty())
        assertEquals("你", ni.first().text)
        assertEquals(2, ni.first().consumedLength)
        assertFalse(ni.first().isPhrase)

        val hao = PinyinEngine.lookupCandidates("hao")
        assertTrue(hao.isNotEmpty())
        assertEquals("好", hao.first().text)
        assertEquals(3, hao.first().consumedLength)

        val zhong = PinyinEngine.lookupCandidates("zhong")
        assertTrue(zhong.isNotEmpty())
        assertEquals("中", zhong.first().text)
        assertEquals(5, zhong.first().consumedLength)
    }

    @Test
    fun multiSyllablePhraseLookupReturnsExactAndSynthesizedPhrases() {
        val cases = listOf(
            "nihao" to "你好",
            "zhongguo" to "中国",
            "woaini" to "我爱你",
            "xiexie" to "谢谢",
            "beijing" to "北京",
        )
        for ((pinyin, expectedPhrase) in cases) {
            val cands = PinyinEngine.lookupCandidates(pinyin)
            assertTrue("Expected candidates for '$pinyin'", cands.isNotEmpty())
            assertEquals("Top phrase mismatch for '$pinyin'", expectedPhrase, cands.first().text)
            assertEquals(pinyin.length, cands.first().consumedLength)
            assertTrue(cands.first().isPhrase)
        }
    }

    @Test
    fun apostropheSplitsAmbiguousSyllablesLikeXianVsXiAn() {
        assertEquals(listOf("xian"), PinyinEngine.segmentSyllables("xian"))
        assertEquals(listOf("xi", "an"), PinyinEngine.segmentSyllables("xi'an"))
        assertEquals("xi an", PinyinEngine.formatComposingDisplay("xi'an"))

        val splitCandidates = PinyinEngine.lookupCandidates("xi'an")
        assertTrue(splitCandidates.any { it.text == "西安" && it.consumedLength == 5 })
        val firstCharOfXi = splitCandidates.first { it.text == "西" }
        // Consuming first syllable of "xi'an" must also strip the trailing apostrophe ("xi'")
        assertEquals(3, firstCharOfXi.consumedLength)
        assertEquals("xi", firstCharOfXi.pinyinDisplay)

        val unsplitCandidates = PinyinEngine.lookupCandidates("xian")
        assertTrue(unsplitCandidates.any { it.text == "先" && it.consumedLength == 4 })
    }

    @Test
    fun partialAndPrefixLookupAndBoundsWorkCleanly() {
        val zh = PinyinEngine.lookupCandidates("zh")
        assertTrue(zh.isNotEmpty())
        assertTrue(zh.all { it.consumedLength == 2 })

        val nih = PinyinEngine.lookupCandidates("nih")
        assertTrue(nih.any { it.text == "你好" })

        assertTrue(PinyinEngine.lookupCandidates("").isEmpty())
        assertTrue(PinyinEngine.lookupCandidates("ni", maxResults = 0).isEmpty())
        assertEquals(2, PinyinEngine.lookupCandidates("ni", maxResults = 2).size)
    }

    @Test
    fun composerSupportsPartialConsumptionBackspaceAndCommits() {
        val composer = PinyinComposer()
        assertNull(composer.commitTopOrRaw())

        // Apostrophe guard: leading apostrophe ignored, duplicate apostrophe ignored, uppercase normalized
        composer.appendChar('\'')
        assertTrue(composer.isEmpty)

        for (ch in "NiHao") {
            composer.appendChar(ch)
        }
        assertEquals("nihao", composer.rawBuffer)
        assertEquals("ni hao", composer.composingDisplay)
        assertEquals("你好", composer.candidates.first().text)

        // Select single-char candidate "你" (consumedLength = 2) -> leaves "hao"
        val partialChar = composer.candidates.first { it.text == "你" }
        assertEquals("你", composer.selectCandidate(partialChar))
        assertEquals("hao", composer.rawBuffer)
        assertEquals("hao", composer.composingDisplay)
        assertEquals("好", composer.candidates.first().text)

        // Commit remaining top candidate "好"
        assertEquals("好", composer.commitTopOrRaw())
        assertTrue(composer.isEmpty)
        assertTrue(composer.candidates.isEmpty())
    }

    @Test
    fun composerBackspaceAndRawFallbackBehavePredictably() {
        val composer = PinyinComposer()
        for (ch in "xi''an") {
            composer.appendChar(ch)
        }
        assertEquals("xi'an", composer.rawBuffer)
        assertEquals("xi an", composer.composingDisplay)

        composer.backspace()
        assertEquals("xi'a", composer.rawBuffer)
        composer.backspace()
        assertEquals("xi'", composer.rawBuffer)
        composer.backspace()
        assertEquals("xi", composer.rawBuffer)
        assertTrue(composer.candidates.any { it.text == "西" })

        assertEquals("xi", composer.commitRawAndClear())
        assertTrue(composer.isEmpty)
        assertTrue(composer.candidates.isEmpty())

        // Unmapped input with no candidates falls back to raw text on commitTopOrRaw()
        for (ch in "vvv") {
            composer.appendChar(ch)
        }
        assertTrue(composer.candidates.isEmpty())
        val fallback = composer.commitTopOrRaw()
        assertNotNull(fallback)
        assertEquals("vvv", fallback)
        assertTrue(composer.isEmpty)
    }

    @Test
    fun dictionaryTsvResourceIsWellFormedAndAllPhrasesSegmentable() {
        val stream = PinyinDictionary::class.java.getResourceAsStream("/pinyin_dict.tsv")
        assertNotNull("pinyin_dict.tsv must exist on classpath", stream)
        val syllables = HashSet<String>()
        val phraseKeys = ArrayList<String>()
        val keyRegex = Regex("^[a-z]+$")

        stream!!.bufferedReader(Charsets.UTF_8).use { reader ->
            var lineNo = 0
            reader.forEachLine { raw ->
                lineNo++
                val s = raw.trim()
                if (s.isEmpty() || s.startsWith("#")) return@forEachLine
                val parts = s.split('\t')
                assertTrue("Line $lineNo malformed (< 3 tab parts): $s", parts.size >= 3)
                val type = parts[0]
                assertTrue("Line $lineNo unknown type '$type'", type == "S" || type == "P")
                val key = parts[1].trim()
                assertTrue("Line $lineNo non-lowercase-ascii key '$key'", keyRegex.matches(key))
                val entries = parts[2].trim().split(' ').filter { it.isNotEmpty() }
                assertTrue("Line $lineNo has empty entries", entries.isNotEmpty())
                if (type == "S") {
                    syllables.add(key)
                } else {
                    phraseKeys.add(key)
                }
            }
        }

        assertTrue(syllables.size >= 400)
        assertTrue(phraseKeys.size >= 1500)

        for (key in phraseKeys) {
            val n = key.length
            val dp = BooleanArray(n + 1)
            dp[n] = true
            for (i in n - 1 downTo 0) {
                val maxEnd = (i + 6).coerceAtMost(n)
                for (end in i + 1..maxEnd) {
                    if (dp[end] && key.substring(i, end) in syllables) {
                        dp[i] = true
                        break
                    }
                }
            }
            assertTrue("Phrase key '$key' cannot be segmented into valid syllables", dp[0])
        }
    }

    @Test
    fun singleSyllablesOutrankSplitApostropheCollisionsAndVShapedSyllablesWork() {
        val xian = PinyinEngine.lookupCandidates("xian")
        assertTrue(xian.isNotEmpty())
        assertEquals("先", xian.first().text)

        val xiAn = PinyinEngine.lookupCandidates("xi'an")
        assertTrue(xiAn.isNotEmpty())
        assertEquals("西安", xiAn.first().text)
        assertEquals(5, xiAn.first().consumedLength)

        val qie = PinyinEngine.lookupCandidates("qie")
        assertTrue(qie.isNotEmpty())
        assertEquals("切", qie.first().text)

        val qiE = PinyinEngine.lookupCandidates("qi'e")
        assertTrue(qiE.isNotEmpty())
        assertEquals("企鹅", qiE.first().text)
        assertEquals(4, qiE.first().consumedLength)

        assertTrue(PinyinEngine.lookupCandidates("changan").isNotEmpty())
        assertEquals("方案", PinyinEngine.lookupCandidates("fangan").first().text)
        assertEquals(listOf("fan", "an"), PinyinEngine.segmentSyllables("fanan"))
        assertEquals(listOf("tian", "an", "men"), PinyinEngine.segmentSyllables("tiananmen"))
        val tiananmen = PinyinEngine.lookupCandidates("tiananmen")
        assertTrue(tiananmen.isNotEmpty())
        assertEquals(9, tiananmen.first().consumedLength)
        assertEquals("新年快乐", PinyinEngine.lookupCandidates("xinniankuaile").first().text)

        assertEquals("女", PinyinEngine.lookupCandidates("nv").first().text)
        assertEquals("绿", PinyinEngine.lookupCandidates("lv").first().text)
        assertEquals("略", PinyinEngine.lookupCandidates("lve").first().text)
        assertEquals("虐", PinyinEngine.lookupCandidates("nve").first().text)
    }

    @Test
    fun unsegmentedLeadingCharsPreserveDisplayOrderAndAreNotSwallowed() {
        val nHaoDisplay = PinyinEngine.formatComposingDisplay("n'hao")
        assertTrue("Expected 'n' before 'hao', got '$nHaoDisplay'", nHaoDisplay.startsWith("n "))
        val nHaoCands = PinyinEngine.lookupCandidates("n'hao")
        assertFalse(
            "Candidate for 'hao' must not swallow leading \"n'\" via consumedLength=5",
            nHaoCands.any { it.pinyinDisplay == "hao" && it.consumedLength == 5 },
        )

        val xNiHaoDisplay = PinyinEngine.formatComposingDisplay("xnihao")
        assertTrue("Expected 'x' before 'ni hao', got '$xNiHaoDisplay'", xNiHaoDisplay.startsWith("x "))
        val xNiHaoCands = PinyinEngine.lookupCandidates("xnihao")
        assertFalse(
            "Candidate for 'ni' must not swallow leading 'x' via consumedLength=3",
            xNiHaoCands.any { it.pinyinDisplay == "ni" && it.consumedLength == 3 },
        )

        val vniDisplay = PinyinEngine.formatComposingDisplay("vni")
        assertTrue("Expected 'v' before 'ni', got '$vniDisplay'", vniDisplay.startsWith("v "))
    }

    @Test
    fun composerEnforces48CharCapAndMultiStepPartialConsumption() {
        val composer = PinyinComposer()
        repeat(60) { composer.appendChar('a') }
        assertEquals(48, composer.rawBuffer.length)

        composer.reset()
        for (ch in "woaini") {
            composer.appendChar(ch)
        }
        assertEquals("wo ai ni", composer.composingDisplay)
        val wo = composer.candidates.first { it.text == "我" }
        assertEquals("我", composer.selectCandidate(wo))
        assertEquals("aini", composer.rawBuffer)
        assertEquals("ai ni", composer.composingDisplay)

        val ai = composer.candidates.first { it.text == "爱" }
        assertEquals("爱", composer.selectCandidate(ai))
        assertEquals("ni", composer.rawBuffer)
        assertEquals("你", composer.commitTopOrRaw())
        assertTrue(composer.isEmpty)
    }
}
