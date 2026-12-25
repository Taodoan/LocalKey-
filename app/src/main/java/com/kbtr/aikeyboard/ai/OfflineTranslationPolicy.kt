package com.kbtr.aikeyboard.ai

import java.text.Normalizer

data class OfflineSamplingConfig(
    val temperature: Double,
    val topK: Int? = null,
    val topP: Double? = null,
    val minP: Double? = null,
    val repeatPenalty: Double? = null,
)

enum class OfflineModelProfile(val labelVi: String) {
    QUALITY_CHAT("💬 Chat chuẩn (4B)"),
    GAMING_LOW_RAM("🎮 Chơi game nhẹ RAM (1.7B)"),
}

object OfflineTranslationPolicy {
    const val DEFAULT_OFFLINE_CONTEXT_SIZE = 2048

    private const val HUNDRED_MB = 100L * 1024L * 1024L
    private const val GAMING_MAX_BYTES = (1.75 * 1024 * 1024 * 1024).toLong()

    private data class GlossaryEntry(
        val term: String,
        val wholeWord: Boolean = false,
        val translations: Map<String, String>,
        val fallback: String,
    )

    private val VIETNAMESE_TYPO_RULES: List<Pair<Regex, String>> = listOf(
        wordRegex("lấp lóp") to "lấp lánh",
        wordRegex("cơm dẻn") to "cơm dẻo",
        wordRegex("dẻn") to "dẻo",
        wordRegex("nhộn nhịn") to "nhộn nhịp",
        wordRegex("ngào ngạc") to "ngào ngạt",
        wordRegex("ấm ấp") to "ấm áp",
        wordRegex("thơm phứt") to "thơm phức",
        wordRegex("vội vả") to "vội vã",
        wordRegex("lặng lẻ") to "lặng lẽ",
        wordRegex("nhẹ nhàn") to "nhẹ nhàng",
        wordRegex("dịu dàn") to "dịu dàng",
        wordRegex("rộn ràn") to "rộn ràng",
    )

    private val CULTURAL_GLOSSARY: List<GlossaryEntry> = listOf(
        GlossaryEntry(
            term = "bánh cuốn",
            translations = mapOf(
                "zh-Hans" to "越南卷粉",
                "zh-Hant" to "越南捲粉",
                "ja" to "バインクオン(ベトナムの蒸し米粉ロール)",
                "ru" to "бань куон (вьетнамские паровые рисовые рулетики)",
                "ko" to "반꾸온(베트남 찐 쌀 전병)",
                "en" to "banh cuon (Vietnamese steamed rice rolls)",
            ),
            fallback = "banh cuon (Vietnamese steamed rice rolls)",
        ),
        GlossaryEntry(
            term = "bún bò huế",
            translations = mapOf(
                "zh-Hans" to "顺化牛肉粉",
                "zh-Hant" to "順化牛肉粉",
                "ja" to "ブンボーフエ",
                "ru" to "бун бо хуэ (острый вьетнамский суп с лапшой и говядиной)",
                "ko" to "분보후에",
                "en" to "bun bo Hue",
            ),
            fallback = "bun bo Hue",
        ),
        GlossaryEntry(
            term = "bún chả",
            translations = mapOf(
                "zh-Hans" to "烤肉米粉",
                "zh-Hant" to "烤肉米粉",
                "ja" to "ブンチャー",
                "ru" to "бун ча (вьетнамская рисовая лапша с мясом на гриле)",
                "ko" to "분짜",
                "en" to "bun cha (Vietnamese grilled pork with vermicelli)",
            ),
            fallback = "bun cha",
        ),
        GlossaryEntry(
            term = "bánh xèo",
            translations = mapOf(
                "zh-Hans" to "越南煎饼",
                "zh-Hant" to "越南煎餅",
                "ja" to "バインセオ",
                "ru" to "бань сео (хрустящий вьетнамский блинчик)",
                "ko" to "반쎄오",
                "en" to "banh xeo (Vietnamese crispy crepe)",
            ),
            fallback = "banh xeo",
        ),
        GlossaryEntry(
            term = "bánh chưng",
            translations = mapOf(
                "zh-Hans" to "越南方粽",
                "zh-Hant" to "越南方粽",
                "ja" to "バインチュン",
                "ru" to "бань чунг (квадратный вьетнамский рисовый пирог)",
                "ko" to "반쯩",
                "en" to "banh chung (square glutinous rice cake)",
            ),
            fallback = "banh chung",
        ),
        GlossaryEntry(
            term = "gỏi cuốn",
            translations = mapOf(
                "zh-Hans" to "越南春卷",
                "zh-Hant" to "越南春捲",
                "ja" to "生春巻き",
                "ru" to "свежие спринг-роллы гой куон",
                "ko" to "고이꾸온(월남쌈)",
                "en" to "fresh spring rolls (goi cuon)",
            ),
            fallback = "goi cuon (fresh spring rolls)",
        ),
        GlossaryEntry(
            term = "cà phê sữa đá",
            translations = mapOf(
                "zh-Hans" to "越南冰奶咖啡",
                "zh-Hant" to "越南冰奶咖啡",
                "ja" to "ベトナム風アイスミルクコーヒー",
                "ru" to "вьетнамский кофе со сгущёнкой и льдом",
                "ko" to "카페 쓰어다(베트남 연유 아이스커피)",
                "en" to "Vietnamese iced coffee with condensed milk",
            ),
            fallback = "ca phe sua da (Vietnamese iced milk coffee)",
        ),
        GlossaryEntry(
            term = "bánh mì",
            translations = mapOf(
                "zh-Hans" to "越南法棍",
                "zh-Hant" to "越南法棍",
                "ja" to "バインミー",
                "ru" to "бань ми (вьетнамский сэндвич)",
                "ko" to "반미",
                "en" to "banh mi",
            ),
            fallback = "banh mi",
        ),
        GlossaryEntry(
            term = "phở",
            wholeWord = true,
            translations = mapOf(
                "zh-Hans" to "越南河粉",
                "zh-Hant" to "越南河粉",
                "ja" to "フォー",
                "ru" to "фо (вьетнамский суп с рисовой лапшой)",
                "ko" to "쌀국수(퍼)",
                "en" to "pho",
            ),
            fallback = "pho",
        ),
        GlossaryEntry(
            term = "cốm",
            wholeWord = true,
            translations = mapOf(
                "zh-Hans" to "嫩扁米(越南绿米)",
                "zh-Hant" to "嫩扁米(越南綠米)",
                "ja" to "コム(青いもち米)",
                "ru" to "ком (молодой зелёный клейкий рис)",
                "ko" to "꼼(풋쌀)",
                "en" to "com (young green sticky rice)",
            ),
            fallback = "com (young green sticky rice)",
        ),
        GlossaryEntry(
            term = "cuối đông",
            translations = mapOf(
                "zh-Hans" to "冬末",
                "zh-Hant" to "冬末",
                "ja" to "冬の終わり",
                "ru" to "конец зимы",
                "ko" to "늦겨울",
                "en" to "late winter",
            ),
            fallback = "late winter",
        ),
        GlossaryEntry(
            term = "đầu đông",
            translations = mapOf(
                "zh-Hans" to "初冬",
                "zh-Hant" to "初冬",
                "ja" to "初冬",
                "ru" to "начало зимы",
                "ko" to "초겨울",
                "en" to "early winter",
            ),
            fallback = "early winter",
        ),
        GlossaryEntry(
            term = "cuối thu",
            translations = mapOf(
                "zh-Hans" to "深秋",
                "zh-Hant" to "深秋",
                "ja" to "晩秋",
                "ru" to "поздняя осень",
                "ko" to "늦가을",
                "en" to "late autumn",
            ),
            fallback = "late autumn",
        ),
        GlossaryEntry(
            term = "đầu thu",
            translations = mapOf(
                "zh-Hans" to "初秋",
                "zh-Hant" to "初秋",
                "ja" to "初秋",
                "ru" to "начало осени",
                "ko" to "초가을",
                "en" to "early autumn",
            ),
            fallback = "early autumn",
        ),
        GlossaryEntry(
            term = "cuối xuân",
            translations = mapOf(
                "zh-Hans" to "暮春",
                "zh-Hant" to "暮春",
                "ja" to "晩春",
                "ru" to "поздняя весна",
                "ko" to "늦봄",
                "en" to "late spring",
            ),
            fallback = "late spring",
        ),
        GlossaryEntry(
            term = "cuối hạ",
            translations = mapOf(
                "zh-Hans" to "夏末",
                "zh-Hant" to "夏末",
                "ja" to "晩夏",
                "ru" to "конец лета",
                "ko" to "늦여름",
                "en" to "late summer",
            ),
            fallback = "late summer",
        ),
        GlossaryEntry(
            term = "cuối hè",
            translations = mapOf(
                "zh-Hans" to "夏末",
                "zh-Hant" to "夏末",
                "ja" to "晩夏",
                "ru" to "конец лета",
                "ko" to "늦여름",
                "en" to "late summer",
            ),
            fallback = "late summer",
        ),
    )

    private val GLOSSARY_REGEXES: Map<String, Regex> = CULTURAL_GLOSSARY
        .filter { it.wholeWord }
        .associate { it.term to wordRegex(it.term) }

    private fun wordRegex(phrase: String): Regex {
        return Regex("""(?<![\p{L}])${Regex.escape(phrase)}(?![\p{L}])""", RegexOption.IGNORE_CASE)
    }

    fun computeRequiredContextSize(draft: String, configuredContextSize: Int): Int {
        val base = configuredContextSize.coerceAtLeast(512)
        return if (draft.trim().length > 160 && base < DEFAULT_OFFLINE_CONTEXT_SIZE) {
            DEFAULT_OFFLINE_CONTEXT_SIZE
        } else {
            base
        }
    }

    fun computeMaxPredictTokens(draft: String, contextSize: Int): Int {
        val effectiveCtx = contextSize.coerceAtLeast(512)
        val inputReserve = 144 + (draft.length * 3) / 4
        val headroom = (effectiveCtx - inputReserve).coerceAtLeast(192)
        val minFloor = if (effectiveCtx >= DEFAULT_OFFLINE_CONTEXT_SIZE) 512 else 256
        val desired = maxOf(minFloor, draft.length * 3 + 128)
        return minOf(desired, headroom).coerceIn(minOf(minFloor, headroom), 1536)
    }

    fun isTiny06BModel(modelNameOrPath: String): Boolean {
        val lower = modelNameOrPath.lowercase()
        return lower.contains("0.6b") || lower.contains("0_6b")
    }

    fun countSemanticUnits(draft: String): Int {
        val trimmed = draft.trim()
        if (trimmed.isEmpty()) return 0
        var cjkCount = 0
        val nonCjk = StringBuilder(trimmed.length)
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (isCjkOrKanaCodePoint(cp)) {
                cjkCount++
                nonCjk.append(' ')
            } else {
                nonCjk.appendCodePoint(cp)
            }
            i += charCount
        }
        val words = nonCjk.toString()
            .trim()
            .split(Regex("""\s+"""))
            .count { it.isNotEmpty() }
        return words + cjkCount
    }

    private fun isCjkOrKanaCodePoint(cp: Int): Boolean {
        return cp in 0x3040..0x9FFF || cp in 0xAC00..0xD7AF
    }

    fun isLongDraftForTinyModel(draft: String): Boolean {
        val trimmed = draft.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.contains('\n') || trimmed.length > 75 || countSemanticUnits(trimmed) > 12
    }

    fun selectBestLargerFallbackModel(
        availableModels: List<StoredGgufModel>,
        currentPath: String,
    ): StoredGgufModel? {
        return availableModels
            .filter { model ->
                !isTiny06BModel(model.name) &&
                    !model.uriString.equals(currentPath, ignoreCase = true) &&
                    !matchesLoosePath(model.uriString, currentPath)
            }
            .maxByOrNull { scoreFallbackCandidate(it) }
    }

    private fun matchesLoosePath(candidateUri: String, currentPath: String): Boolean {
        if (currentPath.isBlank()) return false
        return candidateUri.substringAfterLast('/') == currentPath.substringAfterLast('/') &&
            candidateUri.substringAfterLast('/').endsWith(".gguf", ignoreCase = true) &&
            candidateUri == currentPath
    }

    private fun scoreFallbackCandidate(model: StoredGgufModel): Int {
        val lower = model.name.lowercase()
        var score = 0
        when {
            lower.contains("4b") -> score += 1000
            lower.contains("3b") -> score += 800
            lower.contains("1.7b") || lower.contains("1.5b") -> score += 600
        }
        if (lower.contains("qwen3") || lower.contains("qwen-3")) score += 150
        if (lower.contains("q4_0")) score += 80
        score += (model.sizeBytes / HUNDRED_MB).toInt().coerceIn(0, 50)
        return score
    }

    fun selectModelForProfile(
        availableModels: List<StoredGgufModel>,
        profile: OfflineModelProfile,
    ): StoredGgufModel? {
        if (availableModels.isEmpty()) return null
        return when (profile) {
            OfflineModelProfile.QUALITY_CHAT -> {
                val nonTiny = availableModels.filterNot { isTiny06BModel(it.name) }
                val pool = nonTiny.ifEmpty { return null }
                pool.maxByOrNull { scoreQualityProfile(it) }
            }
            OfflineModelProfile.GAMING_LOW_RAM -> {
                val tiered = availableModels.mapNotNull { model ->
                    val tierScore = scoreGamingProfile(model)
                    if (tierScore > 0) model to tierScore else null
                }
                tiered.maxByOrNull { it.second }?.first
            }
        }
    }

    private fun scoreQualityProfile(model: StoredGgufModel): Int {
        val lower = model.name.lowercase()
        var score = 0
        when {
            lower.contains("4b") -> score += 1000
            lower.contains("3b") -> score += 700
            lower.contains("1.7b") -> score += 400
            lower.contains("1.5b") -> score += 300
        }
        if (lower.contains("qwen3") || lower.contains("qwen-3")) score += 150
        if (lower.contains("q4_0")) score += 80
        score += (model.sizeBytes / HUNDRED_MB).toInt().coerceIn(0, 50)
        return score
    }

    private fun scoreGamingProfile(model: StoredGgufModel): Int {
        val lower = model.name.lowercase()
        var score = when {
            lower.contains("1.7b") -> 1000
            lower.contains("1.5b") -> 800
            isTiny06BModel(lower) -> 500
            model.sizeBytes in 1L..GAMING_MAX_BYTES -> 300
            else -> 0
        }
        if (score > 0) {
            if (lower.contains("q4_0")) score += 100
            if (lower.contains("qwen3") || lower.contains("qwen-3")) score += 50
            if (score < 500) {
                score += ((GAMING_MAX_BYTES - model.sizeBytes) / HUNDRED_MB).toInt().coerceIn(0, 40)
            }
        }
        return score
    }

    fun detectActiveProfile(modelName: String): OfflineModelProfile? {
        val lower = modelName.lowercase()
        return when {
            lower.isBlank() -> null
            lower.contains("4b") || lower.contains("3b") -> OfflineModelProfile.QUALITY_CHAT
            lower.contains("1.7b") || lower.contains("1.5b") || isTiny06BModel(lower) -> OfflineModelProfile.GAMING_LOW_RAM
            else -> null
        }
    }

    fun resolveOfflineSampling(targetLanguageCode: String): OfflineSamplingConfig {
        return if (targetLanguageCode.equals("vi", ignoreCase = true)) {
            OfflineSamplingConfig(
                temperature = 0.25,
                topK = 16,
                topP = 0.85,
                minP = 0.12,
                repeatPenalty = 1.05,
            )
        } else {
            OfflineSamplingConfig(temperature = 0.0)
        }
    }

    fun resolveOnlineTemperature(targetLanguageCode: String): Double {
        return if (targetLanguageCode.equals("vi", ignoreCase = true)) 0.2 else 0.3
    }

    fun postProcessTranslation(text: String, targetLanguageCode: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        if (!targetLanguageCode.equals("vi", ignoreCase = true)) return normalized
        var result = normalized
        for ((regex, replacement) in VIETNAMESE_TYPO_RULES) {
            result = regex.replace(result) { match ->
                preserveCase(match.value, replacement)
            }
        }
        return result
    }

    private fun preserveCase(matched: String, replacement: String): String {
        if (matched.isEmpty()) return replacement
        val allUpper = matched.any { it.isLetter() } && matched.all { !it.isLetter() || it.isUpperCase() }
        if (allUpper) {
            return replacement.uppercase()
        }
        if (matched.first().isUpperCase()) {
            return replacement.replaceFirstChar { it.uppercaseChar() }
        }
        return replacement
    }

    fun buildCulturalGlossaryHint(draft: String, targetLanguageCode: String): String {
        if (draft.isBlank()) return ""
        val normalizedDraft = Normalizer.normalize(draft, Normalizer.Form.NFC).lowercase()
        val matched = ArrayList<String>(4)
        for (entry in CULTURAL_GLOSSARY) {
            val found = if (entry.wholeWord) {
                GLOSSARY_REGEXES[entry.term]?.containsMatchIn(normalizedDraft) == true
            } else {
                normalizedDraft.contains(entry.term)
            }
            if (!found) continue
            val translated = entry.translations.entries
                .firstOrNull { it.key.equals(targetLanguageCode, ignoreCase = true) }
                ?.value
                ?: entry.fallback
            matched.add("${entry.term} = $translated")
            if (matched.size >= 4) break
        }
        return if (matched.isEmpty()) "" else "Glossary: ${matched.joinToString("; ")}."
    }
}
