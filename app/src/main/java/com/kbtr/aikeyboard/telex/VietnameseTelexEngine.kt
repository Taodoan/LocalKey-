package com.kbtr.aikeyboard.telex

/**
 * Pure Kotlin Vietnamese Telex IME engine (zero Android dependencies for easy unit testing).
 *
 * Supports:
 * - dd -> đ (at word start or delayed in a d... word; 3rd d undoes to raw d...d)
 * - Vowel modifiers: aa->â, aw->ă, ee->ê, oo->ô, ow->ơ, uw->ư
 * - Compound ươ: uow, uwow, uwo, or uo+w after trailing consonants (thuongw->thương, duocwj->được)
 * - Standalone w -> ư (nhw->như, twf->từ); double ww -> literal w (vieww->view)
 * - Free-form tones: s (sắc), f (huyền), r (hỏi), x (ngã), j (nặng), z (remove tone)
 * - Automatic tone repositioning when vowels/consonants are appended (hoà+n -> hoàn)
 * - Correct qu/gi rules (quá, quốc, giá, giường, gì)
 * - Double-key undo for modifiers & tones (tess->tes, aaa->aa, etc.)
 * - Uppercase / mixed-case preservation (DD->Đ, Dd->Đ, VIETEJ->VIỆT)
 */
object VietnameseTelexEngine {

    private enum class Tone(val index: Int) {
        NONE(0),
        ACUTE(1),    // s - sắc
        GRAVE(2),    // f - huyền
        HOOK(3),     // r - hỏi
        TILDE(4),    // x - ngã
        DOT(5),      // j - nặng
    }

    private enum class BaseVowel(val chars: String) {
        A("aáàảãạ"),
        A_BREVE("ăắằẳẵặ"),
        A_CIRC("âấầẩẫậ"),
        E("eéèẻẽẹ"),
        E_CIRC("êếềểễệ"),
        I("iíìỉĩị"),
        O("oóòỏõọ"),
        O_CIRC("ôốồổỗộ"),
        O_HORN("ơớờởỡợ"),
        U("uúùủũụ"),
        U_HORN("ưứừửữự"),
        Y("yýỳỷỹỵ"),
    }

    private data class VowelInfo(
        val base: BaseVowel,
        val tone: Tone,
        val upper: Boolean,
    )

    private val CHAR_TO_VOWEL: Map<Char, VowelInfo> = buildMap {
        for (bv in BaseVowel.entries) {
            for (tone in Tone.entries) {
                val lower = bv.chars[tone.index]
                val upper = lower.uppercaseChar()
                put(lower, VowelInfo(bv, tone, false))
                put(upper, VowelInfo(bv, tone, true))
            }
        }
    }

    private fun vowelChar(base: BaseVowel, tone: Tone, upper: Boolean): Char {
        val ch = base.chars[tone.index]
        return if (upper) ch.uppercaseChar() else ch
    }

    private fun isVowel(ch: Char): Boolean = CHAR_TO_VOWEL.containsKey(ch)

    private fun isToneKey(lower: Char): Tone? = when (lower) {
        's' -> Tone.ACUTE
        'f' -> Tone.GRAVE
        'r' -> Tone.HOOK
        'x' -> Tone.TILDE
        'j' -> Tone.DOT
        else -> null
    }

    private fun isToneChar(ch: Char): Boolean = CHAR_TO_VOWEL[ch]?.tone != null && CHAR_TO_VOWEL[ch]?.tone != Tone.NONE

    private data class ModResult(
        val text: String,
        val handled: Boolean,
        val isUndo: Boolean = false,
        val isStandaloneW: Boolean = false,
    )

    private val VALID_ONSETS = setOf(
        "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh",
        "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "q", "r", "s",
        "t", "th", "tr", "v", "x",
    )

    private val VALID_CODAS = setOf(
        "", "c", "ch", "m", "n", "ng", "nh", "p", "t",
    )

    private val VOICELESS_STOP_CODAS = setOf("c", "ch", "p", "t")

    private val OPEN_ONLY_VOWELS = setOf(
        "ai", "ao", "au", "ay", "âu", "ây",
        "eo", "eu", "êu", "ia", "iu",
        "oi", "ôi", "ơi",
        "ua", "ue", "ui", "uu", "ưa", "ưi", "ưu",
        "iêu", "ieu", "oai", "oao", "oay", "oeo",
        "uai", "uay", "uây", "uôi", "uoi",
        "ươi", "ươu", "uou", "uya", "uyu", "yêu", "yeu",
    )

    private val CLOSED_CAPABLE_VOWELS = setOf(
        "a", "ă", "â", "e", "ê", "i", "o", "ô", "ơ", "u", "ư", "y",
        "ie", "iê", "oa", "oă", "oe", "ua", "uâ", "ue", "uê", "uo", "uô", "uơ",
        "ươ", "ưo", "uy", "uye", "uyê", "ye", "yê",
    )

    private val CONSONANT_ABBREVIATIONS = setOf("đ", "đc", "đk", "đt", "đn", "đm")

    private data class ParsedSyllable(
        val onset: String,
        val vowels: String,
        val coda: String,
        val tone: Tone,
    )

    private fun parseSyllable(word: String): ParsedSyllable? {
        if (word.isEmpty() || word.length > 7) return null
        var tone = Tone.NONE
        val stripped = StringBuilder(word.length)
        for (ch in word) {
            if (!ch.isLetter()) return null
            val info = CHAR_TO_VOWEL[ch]
            if (info != null) {
                if (info.tone != Tone.NONE) {
                    if (tone != Tone.NONE) return null
                    tone = info.tone
                }
                stripped.append(vowelChar(info.base, Tone.NONE, false))
            } else {
                val lower = ch.lowercaseChar()
                if (lower == 'f' || lower == 'j' || lower == 'w' || lower == 'z') return null
                stripped.append(lower)
            }
        }
        val s = stripped.toString()

        var firstVowel = -1
        var lastVowel = -1
        for (i in s.indices) {
            if (isVowel(s[i])) {
                if (firstVowel == -1) firstVowel = i
                lastVowel = i
            } else if (firstVowel != -1) {
                for (k in (i + 1) until s.length) {
                    if (isVowel(s[k])) return null
                }
                break
            }
        }

        if (firstVowel == -1) {
            return ParsedSyllable(onset = s, vowels = "", coda = "", tone = tone)
        }

        val onset = s.substring(0, firstVowel)
        val vowels = s.substring(firstVowel, lastVowel + 1)
        val coda = s.substring(lastVowel + 1)
        return ParsedSyllable(onset = onset, vowels = vowels, coda = coda, tone = tone)
    }

    /**
     * Checks whether [word] conforms to Vietnamese syllable phonotactics (including valid partial
     * consonant-only prefixes while typing and common abbreviations like đc/đk/đt).
     */
    internal fun isValidVietnameseSyllable(word: String): Boolean {
        if (word.isEmpty()) return true
        val parsed = parseSyllable(word) ?: return false

        // Consonant-only word (still typing onset, or common abbreviation like đc/đk/đt)
        if (parsed.vowels.isEmpty()) {
            return parsed.tone == Tone.NONE &&
                (parsed.onset in VALID_ONSETS || parsed.onset in CONSONANT_ABBREVIATIONS)
        }

        if (parsed.onset !in VALID_ONSETS) return false
        if (parsed.coda !in VALID_CODAS) return false

        // 'q' must always be followed by 'u'
        if (parsed.onset == "q" && !parsed.vowels.startsWith('u')) return false

        val effectiveVowels = when {
            parsed.onset == "q" && parsed.vowels.length > 1 -> parsed.vowels.substring(1)
            parsed.onset == "g" && parsed.vowels.startsWith('i') && parsed.vowels.length > 1 -> parsed.vowels.substring(1)
            else -> parsed.vowels
        }

        val vowelOk = if (parsed.coda.isEmpty()) {
            effectiveVowels in OPEN_ONLY_VOWELS || effectiveVowels in CLOSED_CAPABLE_VOWELS ||
                parsed.vowels in OPEN_ONLY_VOWELS || parsed.vowels in CLOSED_CAPABLE_VOWELS
        } else {
            effectiveVowels in CLOSED_CAPABLE_VOWELS || parsed.vowels in CLOSED_CAPABLE_VOWELS
        }
        if (!vowelOk) return false

        // Stop codas (c, ch, p, t) only allow none, acute (sắc), or dot (nặng)
        if (parsed.coda in VOICELESS_STOP_CODAS &&
            parsed.tone != Tone.NONE &&
            parsed.tone != Tone.ACUTE &&
            parsed.tone != Tone.DOT
        ) {
            return false
        }

        return true
    }

    /**
     * Returns true when an already-committed [existingWord] immediately before the cursor should
     * be re-attached so typing [nextChar] can modify or add tones/horns seamlessly.
     */
    fun shouldReattachExistingWord(existingWord: String, nextChar: Char): Boolean {
        if (existingWord.isEmpty() || !existingWord.all { it.isLetter() }) return false
        if (isValidVietnameseSyllable(existingWord)) return true
        val combined = existingWord + nextChar
        return transform(combined) != combined
    }

    /**
     * Drops the last visible character of [word] and rebalances any remaining tone mark onto the
     * proper vowel position (e.g. "đồng" -> "đồn", "toán" -> "toá", "hoàn" -> "hoà").
     */
    fun rebalanceAfterDropLast(word: String): String {
        if (word.length <= 1) return ""
        val shortened = word.dropLast(1)
        val existingTone = findExistingTone(shortened)
        if (existingTone != Tone.NONE && hasNucleusVowel(shortened)) {
            return applyTone(stripTones(shortened), existingTone)
        }
        return shortened
    }

    /**
     * Transforms a raw ASCII Telex key sequence into Vietnamese text.
     * Supports phonotactics validation, auto-restore for English/tech words, and re-editing
     * already-committed Vietnamese words seeded at the start of [raw].
     */
    fun transform(raw: String): String {
        if (raw.isEmpty()) return ""
        val result = StringBuilder(raw.length)
        var wordStartOut = 0
        var wordStartRaw = 0
        var transformed = false
        var toneUndone = false
        var lockedRaw = false
        var standaloneWUsed = false
        var uoAutoHorned = false

        fun currentWord(): String = result.substring(wordStartOut)
        fun replaceCurrentWord(newWord: String) {
            result.delete(wordStartOut, result.length)
            result.append(newWord)
        }

        for (i in raw.indices) {
            val ch = raw[i]
            val lower = ch.lowercaseChar()
            val wasUoAutoHorned = uoAutoHorned
            uoAutoHorned = false
            if (!ch.isLetter()) {
                result.append(ch)
                wordStartOut = result.length
                wordStartRaw = i + 1
                transformed = false
                toneUndone = false
                lockedRaw = false
                standaloneWUsed = false
                continue
            }
            if (lockedRaw) {
                // If a double-tap tone undo happened earlier (e.g. "p-a-s-s" -> "pas", "e-r-r" -> "er")
                // and a vowel or non-Vietnamese letter (f/j/w/z) follows, restore full raw English word
                // (so "password" and "error" keep both letters, while "tess"->"tes" and "tesst"->"test" stay intact).
                if (toneUndone && (isVowel(ch) || lower == 'f' || lower == 'j' || lower == 'w' || lower == 'z')) {
                    replaceCurrentWord(raw.substring(wordStartRaw, i + 1))
                    toneUndone = false
                    continue
                }
                result.append(ch)
                continue
            }

            // Consume an optional immediately following second 'w' after auto-upgrading explicit u/ư + o -> ươ
            // (so "dduwowcj", "truwowngf", and "uwow" stay "được", "trường", "ươ" without undoing).
            if (lower == 'w' && wasUoAutoHorned) {
                continue
            }

            val current = currentWord()

            // 1. Handle 'd' -> 'đ' (or undo 'đ' -> 'd' + 'd')
            if (lower == 'd') {
                val dRes = tryHandleD(current, ch)
                if (dRes.handled) {
                    if (dRes.isUndo) {
                        replaceCurrentWord(dRes.text)
                        lockedRaw = true
                        continue
                    } else if (isValidVietnameseSyllable(dRes.text)) {
                        replaceCurrentWord(dRes.text)
                        transformed = true
                        continue
                    }
                }
            }

            // 2. Handle 'z' -> remove tone
            if (lower == 'z') {
                val existingTone = findExistingTone(current)
                if (existingTone != Tone.NONE) {
                    replaceCurrentWord(applyTone(stripTones(current), Tone.NONE))
                    transformed = true
                    continue
                }
                result.append(ch)
                lockedRaw = true
                continue
            }

            // 3. Handle tone keys (s, f, r, x, j)
            val tone = isToneKey(lower)
            if (tone != null && hasNucleusVowel(current)) {
                val existingTone = findExistingTone(current)
                if (existingTone == tone) {
                    // For 'f'/'j' (non-Vietnamese letters), restore full raw keystrokes so English words
                    // like "coffee" and "offer" keep both letters. For s/r/x keep classic Telex undo (tess -> tes).
                    if (lower == 'f' || lower == 'j') {
                        replaceCurrentWord(raw.substring(wordStartRaw, i + 1))
                    } else {
                        replaceCurrentWord(stripTones(current) + ch)
                        toneUndone = true
                    }
                    lockedRaw = true
                    continue
                }
                if (canApplyTone(current)) {
                    val candidate = applyTone(stripTones(current), tone)
                    if (isValidVietnameseSyllable(candidate)) {
                        replaceCurrentWord(candidate)
                        transformed = true
                        continue
                    }
                }
            }

            // 4. Handle vowel modifier keys (a, e, o, w)
            if (lower == 'a' || lower == 'e' || lower == 'o' || lower == 'w') {
                val existingTone = findExistingTone(current)
                val stripped = if (existingTone != Tone.NONE) stripTones(current) else current
                val modRes = tryHandleModifier(stripped, ch, lower)
                if (modRes.handled) {
                    val finalText = if (existingTone != Tone.NONE) {
                        applyTone(modRes.text, existingTone)
                    } else {
                        modRes.text
                    }
                    if (modRes.isUndo) {
                        replaceCurrentWord(finalText)
                        lockedRaw = true
                        continue
                    } else if (isValidVietnameseSyllable(finalText)) {
                        replaceCurrentWord(finalText)
                        transformed = true
                        if (modRes.isStandaloneW) {
                            standaloneWUsed = true
                        }
                        continue
                    }
                }
                // Handle explicit u/ư + o -> ươ (e.g. duwocj->dược, dduwocj->được, nguwoif->người, truwongf->trường)
                // while keeping standalone w + o English words (two, wo, world, sword) intact.
                if (lower == 'o' && stripped.isNotEmpty()) {
                    val lastIdx = stripped.lastIndex
                    val lastInfo = CHAR_TO_VOWEL[stripped[lastIdx]]
                    if (lastInfo?.base == BaseVowel.U_HORN) {
                        if (standaloneWUsed) {
                            replaceCurrentWord(raw.substring(wordStartRaw, i + 1))
                            lockedRaw = true
                            continue
                        }
                        val prevChar = if (lastIdx > 0) stripped[lastIdx - 1].lowercaseChar() else null
                        if (prevChar != 'q') {
                            val oHorn = vowelChar(BaseVowel.O_HORN, Tone.NONE, ch.isUpperCase())
                            val upgraded = stripped + oHorn
                            val finalText = if (existingTone != Tone.NONE) {
                                applyTone(upgraded, existingTone)
                            } else {
                                upgraded
                            }
                            if (isValidVietnameseSyllable(finalText)) {
                                replaceCurrentWord(finalText)
                                transformed = true
                                uoAutoHorned = true
                                continue
                            }
                        }
                    }
                }
            }

            // 5. Normal letter append -> reposition tone if the vowel nucleus changed (hoà + n -> hoàn)
            val existingTone = findExistingTone(current)
            val appended = if (existingTone != Tone.NONE) {
                applyTone(stripTones(current) + ch, existingTone)
            } else {
                current + ch
            }

            if (isValidVietnameseSyllable(appended)) {
                replaceCurrentWord(appended)
            } else if (transformed) {
                // Auto-restore to raw keystrokes when word stops being valid Vietnamese (e.g. server, discord)
                replaceCurrentWord(raw.substring(wordStartRaw, i + 1))
                lockedRaw = true
            } else {
                result.append(ch)
                lockedRaw = true
            }
        }
        return result.toString()
    }

    private fun tryHandleD(current: String, ch: Char): ModResult {
        if (current.isEmpty()) return ModResult(current, false)
        // Check last character first for immediate "dd" or undo "đd"
        val lastIdx = current.lastIndex
        val last = current[lastIdx]
        if (last == 'd' || last == 'D') {
            // Only convert leading 'd' (at index 0 or right after non-letter)
            if (lastIdx == 0 || !current[lastIdx - 1].isLetter()) {
                val dStroke = if (last.isUpperCase()) 'Đ' else 'đ'
                return ModResult(current.substring(0, lastIdx) + dStroke, handled = true, isUndo = false)
            }
        }
        if (last == 'đ' || last == 'Đ') {
            val plain = if (last.isUpperCase()) 'D' else 'd'
            return ModResult(current.substring(0, lastIdx) + plain + ch, handled = true, isUndo = true)
        }
        // Delayed "d" in syllable: e.g., "dinhd" -> "đinh"
        if (current[0] == 'd' || current[0] == 'D') {
            if (current.all { it.isLetter() }) {
                val dStroke = if (current[0].isUpperCase()) 'Đ' else 'đ'
                return ModResult(dStroke + current.substring(1), handled = true, isUndo = false)
            }
        }
        // Undo delayed "đ" when typing another 'd': e.g., "đinhd" -> "dinhd"
        if (current[0] == 'đ' || current[0] == 'Đ') {
            if (current.all { it.isLetter() }) {
                val plain = if (current[0].isUpperCase()) 'D' else 'd'
                return ModResult(plain + current.substring(1) + ch, handled = true, isUndo = true)
            }
        }
        return ModResult(current, false)
    }

    private fun tryHandleModifier(stripped: String, ch: Char, lower: Char): ModResult {
        if (stripped.isEmpty()) {
            // Standalone leading 'w' -> 'ư'
            if (lower == 'w') {
                val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, ch.isUpperCase())
                return ModResult(uHorn.toString(), handled = true, isStandaloneW = true)
            }
            return ModResult(stripped, false)
        }

        // Handle double 'w' undoing standalone 'ư' back to literal 'w'
        val last = stripped.last()
        val lastInfo = CHAR_TO_VOWEL[last]
        if (lower == 'w') {
            // Check if word ends in standalone 'ư' that should undo to 'w' (e.g., ww -> w, vieww -> view)
            val secondLast = if (stripped.length >= 2) stripped[stripped.length - 2] else null
            if (lastInfo?.base == BaseVowel.U_HORN && (secondLast == null || !isVowel(secondLast))) {
                // Distinguish between "uw" -> "ư" vs standalone "w" -> "ư"
                // In stripped form, both are 'ư'. If user types 'w' again right after 'ư', undo to 'w'.
                val wChar = if (lastInfo.upper) 'W' else 'w'
                return ModResult(stripped.dropLast(1) + wChar, handled = true, isUndo = true)
            }

            // Check compound 'uo' anywhere in vowel cluster -> 'ươ' (thuongw->thương, duocwj->được, uow->ươ)
            val nucleusRange = findNucleusRange(stripped)
            if (nucleusRange != null) {
                val nucleus = stripped.substring(nucleusRange)
                val lowerNuc = nucleus.lowercase()
                if (lowerNuc == "uo" || lowerNuc == "uô" || lowerNuc == "uơ" || lowerNuc == "ưo" || lowerNuc == "ươ") {
                    if (lowerNuc == "ươ") {
                        // Undo compound ươ -> uo + w
                        val u = vowelChar(BaseVowel.U, Tone.NONE, nucleus[0].isUpperCase())
                        val o = vowelChar(BaseVowel.O, Tone.NONE, nucleus[1].isUpperCase())
                        return ModResult(
                            stripped.substring(0, nucleusRange.first) + u + o + stripped.substring(nucleusRange.last + 1) + ch,
                            handled = true,
                            isUndo = true,
                        )
                    }
                    // If nucleus is "uo" right after "q" -> e.g. "quơ" not "qươ"
                    val prevChar = if (nucleusRange.first > 0) stripped[nucleusRange.first - 1].lowercaseChar() else null
                    if (prevChar == 'q' && lowerNuc == "uo") {
                        val u = nucleus[0]
                        val oHorn = vowelChar(BaseVowel.O_HORN, Tone.NONE, nucleus[1].isUpperCase())
                        return ModResult(
                            stripped.substring(0, nucleusRange.first) + u + oHorn + stripped.substring(nucleusRange.last + 1),
                            true,
                        )
                    }
                    val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, nucleus[0].isUpperCase())
                    val oHorn = vowelChar(BaseVowel.O_HORN, Tone.NONE, nucleus[1].isUpperCase())
                    return ModResult(
                        stripped.substring(0, nucleusRange.first) + uHorn + oHorn + stripped.substring(nucleusRange.last + 1),
                        true,
                    )
                }
                if (lowerNuc == "uoi" || lowerNuc == "uôi" || lowerNuc == "uou" || lowerNuc == "uôu" ||
                    lowerNuc == "ưoi" || lowerNuc == "ưou"
                ) {
                    val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, nucleus[0].isUpperCase())
                    val oHorn = vowelChar(BaseVowel.O_HORN, Tone.NONE, nucleus[1].isUpperCase())
                    return ModResult(
                        stripped.substring(0, nucleusRange.first) + uHorn + oHorn + nucleus.substring(2) + stripped.substring(nucleusRange.last + 1),
                        true,
                    )
                }
                if (lowerNuc == "ươi" || lowerNuc == "ươu") {
                    val u = vowelChar(BaseVowel.U, Tone.NONE, nucleus[0].isUpperCase())
                    val o = vowelChar(BaseVowel.O, Tone.NONE, nucleus[1].isUpperCase())
                    return ModResult(
                        stripped.substring(0, nucleusRange.first) + u + o + nucleus.substring(2) + stripped.substring(nucleusRange.last + 1) + ch,
                        handled = true,
                        isUndo = true,
                    )
                }
                val hasTrailingConsonant = nucleusRange.last < stripped.lastIndex && stripped[nucleusRange.last + 1].isLetter()
                val prevChar = if (nucleusRange.first > 0) stripped[nucleusRange.first - 1].lowercaseChar() else null
                // Handle "ua" + 'w' -> "ưa" (mưa, chưa, cửa, sữa, nữa) only in open syllables and not after 'q'
                if (!hasTrailingConsonant && prevChar != 'q' && (lowerNuc == "ua" || lowerNuc == "ưa")) {
                    if (lowerNuc == "ưa") {
                        val u = vowelChar(BaseVowel.U, Tone.NONE, nucleus[0].isUpperCase())
                        val a = nucleus[1]
                        return ModResult(
                            stripped.substring(0, nucleusRange.first) + u + a + stripped.substring(nucleusRange.last + 1) + ch,
                            handled = true,
                            isUndo = true,
                        )
                    }
                    val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, nucleus[0].isUpperCase())
                    val a = nucleus[1]
                    return ModResult(
                        stripped.substring(0, nucleusRange.first) + uHorn + a + stripped.substring(nucleusRange.last + 1),
                        true,
                    )
                }
                // Handle "uu" + 'w' -> "ưu" (lưu, cứu, hưu, mưu, sưu, bưu, tựu)
                if (lowerNuc == "uu" || lowerNuc == "ưu") {
                    if (lowerNuc == "ưu") {
                        val u = vowelChar(BaseVowel.U, Tone.NONE, nucleus[0].isUpperCase())
                        val u2 = nucleus[1]
                        return ModResult(
                            stripped.substring(0, nucleusRange.first) + u + u2 + stripped.substring(nucleusRange.last + 1) + ch,
                            handled = true,
                            isUndo = true,
                        )
                    }
                    val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, nucleus[0].isUpperCase())
                    val u2 = nucleus[1]
                    return ModResult(
                        stripped.substring(0, nucleusRange.first) + uHorn + u2 + stripped.substring(nucleusRange.last + 1),
                        true,
                    )
                }
            }

            // Convert last eligible vowel (a->ă, o->ơ, u->ư) or undo
            val targetIdx = findLastMatchingVowel(stripped) { base ->
                base == BaseVowel.A || base == BaseVowel.A_BREVE ||
                    base == BaseVowel.O || base == BaseVowel.O_HORN ||
                    base == BaseVowel.U || base == BaseVowel.U_HORN
            }
            if (targetIdx != null) {
                val info = CHAR_TO_VOWEL[stripped[targetIdx]]!!
                val newChar = when (info.base) {
                    BaseVowel.A -> vowelChar(BaseVowel.A_BREVE, Tone.NONE, info.upper)
                    BaseVowel.O -> vowelChar(BaseVowel.O_HORN, Tone.NONE, info.upper)
                    BaseVowel.U -> vowelChar(BaseVowel.U_HORN, Tone.NONE, info.upper)
                    BaseVowel.A_BREVE -> {
                        val plain = vowelChar(BaseVowel.A, Tone.NONE, info.upper)
                        return ModResult(replaceCharAt(stripped, targetIdx, plain) + ch, handled = true, isUndo = true)
                    }
                    BaseVowel.O_HORN -> {
                        val plain = vowelChar(BaseVowel.O, Tone.NONE, info.upper)
                        return ModResult(replaceCharAt(stripped, targetIdx, plain) + ch, handled = true, isUndo = true)
                    }
                    BaseVowel.U_HORN -> {
                        val plain = vowelChar(BaseVowel.U, Tone.NONE, info.upper)
                        return ModResult(replaceCharAt(stripped, targetIdx, plain) + ch, handled = true, isUndo = true)
                    }
                    else -> null
                }
                if (newChar != null) {
                    return ModResult(replaceCharAt(stripped, targetIdx, newChar), true)
                }
            }

            // Standalone 'w' -> 'ư' only after valid Vietnamese onset or "gi" (nhw -> như, tw -> tư, giw -> giư)
            val lowerStripped = stripped.lowercase()
            if (lowerStripped == "gi" || lowerStripped in VALID_ONSETS) {
                val uHorn = vowelChar(BaseVowel.U_HORN, Tone.NONE, ch.isUpperCase())
                return ModResult(stripped + uHorn, handled = true, isStandaloneW = true)
            }
            return ModResult(stripped, false)
        }

        // Handle aa->â, ee->ê, oo->ô (and undo aaa->aa, eee->ee, ooo->oo)
        val (plainBase, circBase) = when (lower) {
            'a' -> BaseVowel.A to BaseVowel.A_CIRC
            'e' -> BaseVowel.E to BaseVowel.E_CIRC
            'o' -> BaseVowel.O to BaseVowel.O_CIRC
            else -> return ModResult(stripped, false)
        }

        val targetIdx = findLastMatchingVowel(stripped) { base ->
            base == plainBase || base == circBase
        }
        if (targetIdx != null) {
            val info = CHAR_TO_VOWEL[stripped[targetIdx]]!!
            if (info.base == plainBase) {
                val replaced = vowelChar(circBase, Tone.NONE, info.upper)
                return ModResult(replaceCharAt(stripped, targetIdx, replaced), true)
            } else if (info.base == circBase) {
                // Undo circumflex and append literal key (aaa -> aa, ooo -> oo, eee -> ee)
                val reverted = vowelChar(plainBase, Tone.NONE, info.upper)
                return ModResult(replaceCharAt(stripped, targetIdx, reverted) + ch, handled = true, isUndo = true)
            }
        }

        return ModResult(stripped, false)
    }

    private fun replaceCharAt(str: String, index: Int, replacement: Char): String {
        val chars = str.toCharArray()
        chars[index] = replacement
        return String(chars)
    }

    private fun findLastMatchingVowel(word: String, predicate: (BaseVowel) -> Boolean): Int? {
        val nucleus = findNucleusRange(word) ?: return null
        for (i in nucleus.last downTo nucleus.first) {
            val info = CHAR_TO_VOWEL[word[i]] ?: continue
            if (predicate(info.base)) return i
        }
        return null
    }

    private fun findExistingTone(word: String): Tone {
        for (ch in word) {
            val info = CHAR_TO_VOWEL[ch]
            if (info != null && info.tone != Tone.NONE) return info.tone
        }
        return Tone.NONE
    }

    private fun stripTones(word: String): String {
        val sb = StringBuilder(word.length)
        for (ch in word) {
            val info = CHAR_TO_VOWEL[ch]
            if (info != null && info.tone != Tone.NONE) {
                sb.append(vowelChar(info.base, Tone.NONE, info.upper))
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun hasNucleusVowel(word: String): Boolean = findNucleusRange(word) != null

    private fun canApplyTone(word: String): Boolean {
        val range = findNucleusRange(word) ?: return false
        return range.first <= range.last
    }

    /**
     * Finds the vowel nucleus range of the Vietnamese syllable, excluding glide vowels
     * in 'qu' (when followed by another vowel) and 'gi' (when followed by another vowel).
     */
    private fun findNucleusRange(word: String): IntRange? {
        if (word.isEmpty()) return null
        var firstVowel = -1
        var lastVowel = -1
        for (i in word.indices) {
            if (isVowel(word[i])) {
                if (firstVowel == -1) firstVowel = i
                lastVowel = i
            } else if (firstVowel != -1) {
                // Stop at first trailing consonant after vowel cluster
                break
            }
        }
        if (firstVowel == -1) return null

        // Handle "qu" + vowel (u is part of onset)
        if (firstVowel > 0 && word[firstVowel - 1].lowercaseChar() == 'q') {
            val ch = word[firstVowel].lowercaseChar()
            if ((ch == 'u' || ch == 'ú' || ch == 'ù' || ch == 'ủ' || ch == 'ũ' || ch == 'ụ') &&
                firstVowel < lastVowel
            ) {
                firstVowel++
            }
        }
        // Handle "gi" + vowel (i is part of onset; keep 'i' if it's the only vowel like "gì")
        if (firstVowel > 0 && word[firstVowel - 1].lowercaseChar() == 'g') {
            val ch = word[firstVowel].lowercaseChar()
            if ((ch == 'i' || ch == 'í' || ch == 'ì' || ch == 'ỉ' || ch == 'ĩ' || ch == 'ị') &&
                firstVowel < lastVowel
            ) {
                firstVowel++
            }
        }

        return if (firstVowel <= lastVowel) firstVowel..lastVowel else null
    }

    private fun applyTone(stripped: String, tone: Tone): String {
        if (tone == Tone.NONE) return stripped
        val range = findNucleusRange(stripped) ?: return stripped
        val toneIdx = pickTonePosition(stripped, range)
        val info = CHAR_TO_VOWEL[stripped[toneIdx]] ?: return stripped
        return replaceCharAt(stripped, toneIdx, vowelChar(info.base, tone, info.upper))
    }

    /**
     * Standard Vietnamese orthography tone placement (supports both modern/old conventions cleanly):
     * 1. Single vowel -> on that vowel.
     * 2. Modified vowel (ă, â, ê, ô, ơ, ư) has priority; for compound ươ always pick ơ.
     * 3. 3-vowel cluster -> middle vowel (except if a modified vowel exists, handled by rule 2).
     * 4. 2-vowel cluster:
     *    - Closed syllable (has trailing consonant) -> 2nd vowel (hoàn, toán, huỳnh).
     *    - Open syllable:
     *      - oa, oe, uy -> 2nd vowel (hòa, khỏe, thủy).
     *      - other diphthongs (ai, ao, au, ay, eo, ia, iu, oi, ua, ui, uo, ưu...) -> 1st vowel.
     */
    private fun pickTonePosition(word: String, range: IntRange): Int {
        val len = range.last - range.first + 1
        if (len == 1) return range.first

        // Collect modified vowels in nucleus
        val modifiedIndices = mutableListOf<Int>()
        for (i in range) {
            val base = CHAR_TO_VOWEL[word[i]]?.base ?: continue
            if (base == BaseVowel.A_BREVE || base == BaseVowel.A_CIRC ||
                base == BaseVowel.E_CIRC || base == BaseVowel.O_CIRC ||
                base == BaseVowel.O_HORN || base == BaseVowel.U_HORN
            ) {
                modifiedIndices.add(i)
            }
        }
        if (modifiedIndices.isNotEmpty()) {
            // Compound ươ -> always place tone on ơ
            for (i in range.first until range.last) {
                val b1 = CHAR_TO_VOWEL[word[i]]?.base
                val b2 = CHAR_TO_VOWEL[word[i + 1]]?.base
                if (b1 == BaseVowel.U_HORN && b2 == BaseVowel.O_HORN) return i + 1
            }
            // Prefer ê/ô/ơ/â/ă if there's more than one modified vowel
            return modifiedIndices.last()
        }

        val hasTrailingConsonant = range.last < word.lastIndex && word[range.last + 1].isLetter()
        if (len >= 3) {
            return if (hasTrailingConsonant) range.first + 2 else range.first + 1
        }

        // len == 2, no modified vowels
        if (hasTrailingConsonant) return range.last

        val pair = "${word[range.first].lowercaseChar()}${word[range.last].lowercaseChar()}"
        return if (pair == "oa" || pair == "oe" || pair == "uy") {
            range.last
        } else {
            range.first
        }
    }
}

/**
 * Stateful per-word composer that tracks the raw ASCII keystrokes and emits transformed Vietnamese text.
 */
class TelexComposer {
    private val rawBuffer = StringBuilder()

    val raw: String get() = rawBuffer.toString()
    val isEmpty: Boolean get() = rawBuffer.isEmpty()

    fun currentText(telexEnabled: Boolean): String {
        val r = rawBuffer.toString()
        return if (telexEnabled) VietnameseTelexEngine.transform(r) else r
    }

    fun appendChar(ch: Char, telexEnabled: Boolean): String {
        rawBuffer.append(ch)
        return currentText(telexEnabled)
    }

    /**
     * Deletes one character. When [telexEnabled] is true, removes one visible composed character
     * and rebalances tones cleanly (e.g. "đồng" -> "đồn" -> "đồ" -> "đ" -> null).
     * Returns the updated composing text, or null if the buffer is now empty.
     */
    fun backspace(telexEnabled: Boolean): String? {
        if (rawBuffer.isEmpty()) return null
        if (!telexEnabled) {
            rawBuffer.deleteCharAt(rawBuffer.lastIndex)
            return if (rawBuffer.isEmpty()) null else rawBuffer.toString()
        }
        val visible = currentText(true)
        if (visible.length <= 1) {
            rawBuffer.clear()
            return null
        }
        val newVisible = VietnameseTelexEngine.rebalanceAfterDropLast(visible)
        rawBuffer.clear()
        rawBuffer.append(newVisible)
        return newVisible
    }

    fun commit(): String {
        val out = rawBuffer.toString()
        rawBuffer.clear()
        return out
    }

    fun reset() {
        rawBuffer.clear()
    }

    /**
     * Re-attaches an already-committed word (Vietnamese or ASCII) so typing a modifier/tone
     * or 'd'/'w'/'z' modifies it seamlessly even after space or cursor movement.
     */
    fun attachExistingWord(word: String) {
        rawBuffer.clear()
        rawBuffer.append(word)
    }
}
