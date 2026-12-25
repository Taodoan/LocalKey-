package com.kbtr.aikeyboard.ai

data class PromptPair(
    val systemPrompt: String,
    val userPrompt: String,
)

data class AiResponse(
    val text: String,
    val engineLabel: String,
    val latencyMs: Long,
)

object PromptBuilder {

    private val THINK_BLOCK_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
    private val UNCLOSED_THINK_REGEX = Regex("""<think>[\s\S]*$""", RegexOption.IGNORE_CASE)
    private val STOP_TOKENS = listOf(
        "</think>",
        "<|im_end|>",
        "<|im_start|>",
        "<|endoftext|>",
        "<end_of_turn>",
        "<start_of_turn>",
        "<|eot_id|>",
        "</s>",
    )

    fun buildOutgoingTranslatePrompt(
        draft: String,
        targetLangPrompt: String,
        tone: TranslationTone,
        personaNote: String,
        isQwen3Offline: Boolean,
        isCompactOffline: Boolean = false,
        targetLanguageCode: String = "",
    ): PromptPair {
        val system = if (isCompactOffline) {
            buildCompactOfflineSystemPrompt(
                targetLangPrompt = targetLangPrompt,
                tone = tone,
                personaNote = personaNote,
            )
        } else {
            buildString {
                appendLine("You are a real-time native-level chat translator built into a mobile keyboard.")
                appendLine("Tasks:")
                appendLine("1. Auto-detect the language of the user's draft message (it may contain slang, abbreviations, typos, or unaccented Vietnamese like ko, đc, mik, b, ukm, cx, ntn, r, v, k, j, vs, h, t, m).")
                appendLine("2. Translate the draft naturally into $targetLangPrompt.")
                appendLine("3. Tone instruction: ${tone.promptDirective}")
                if (personaNote.isNotBlank()) {
                    appendLine("4. Relationship / pronoun / style note from user: $personaNote")
                }
                appendLine("5. Preserve emojis, line breaks, and natural punctuation.")
                appendLine("6. Output ONLY the final translated message ready to send in chat. No explanations, no quotes, no labels, no notes.")
            }.trim()
        }

        val noThink = if (isQwen3Offline) "\n/no_think" else ""
        val glossary = OfflineTranslationPolicy.buildCulturalGlossaryHint(draft, targetLanguageCode)
        val glossaryPrefix = if (glossary.isNotEmpty()) "$glossary\n" else ""
        val user = if (isCompactOffline) {
            "${glossaryPrefix}Translate:\n$draft$noThink"
        } else {
            "${glossaryPrefix}Draft message to translate:\n$draft$noThink"
        }
        return PromptPair(system, user)
    }

    fun cleanLlmOutput(
        raw: String,
        stripWrappingQuotes: Boolean = false,
        targetLanguageCode: String = "",
    ): String {
        var text = raw
        text = THINK_BLOCK_REGEX.replace(text, "")
        text = UNCLOSED_THINK_REGEX.replace(text, "")
        for (token in STOP_TOKENS) {
            text = text.replace(token, "")
        }
        text = text.trim()
        // Strip outer markdown code fences if emitted accidentally
        if (text.startsWith("```") && text.endsWith("```") && text.length >= 6) {
            text = text.removePrefix("```").removeSuffix("```").trim()
            val firstNl = text.indexOf('\n')
            if (firstNl in 1..12 && text.substring(0, firstNl).all { it.isLetter() }) {
                text = text.substring(firstNl + 1).trim()
            }
        }
        if (stripWrappingQuotes && text.length >= 2) {
            if ((text.startsWith("\"") && text.endsWith("\"")) ||
                (text.startsWith("“") && text.endsWith("”"))
            ) {
                text = text.substring(1, text.lastIndex).trim()
            }
        }
        val trimmed = text.trim()
        return if (targetLanguageCode.isNotBlank()) {
            OfflineTranslationPolicy.postProcessTranslation(trimmed, targetLanguageCode)
        } else {
            trimmed
        }
    }

    private fun buildCompactOfflineSystemPrompt(
        targetLangPrompt: String,
        tone: TranslationTone,
        personaNote: String,
    ): String {
        val condensedTarget = if (targetLangPrompt.startsWith("the exact same language used by the chat partner", ignoreCase = true)) {
            val fallback = targetLangPrompt.substringAfter("default to ", "").removeSuffix(")").trim()
            if (fallback.isNotEmpty()) fallback else "English"
        } else {
            targetLangPrompt.trim()
        }.take(80)

        val prefix = "Translate chat into $condensedTarget. Tone: ${tone.shortLabel}. Handle Vietnamese slang."
        val suffix = " Output ONLY the translation."
        val maxNoteBudget = (238 - prefix.length - suffix.length - " Note: .".length).coerceAtLeast(0)
        val trimmedNote = personaNote.trim()
        val notePart = if (trimmedNote.isNotEmpty() && maxNoteBudget >= 6) {
            " Note: ${trimmedNote.take(maxNoteBudget)}."
        } else {
            ""
        }
        val full = "$prefix$notePart$suffix"
        return if (full.length < 240) full else full.take(239)
    }
}
