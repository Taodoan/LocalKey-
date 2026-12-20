package com.kbtr.aikeyboard.ai

import com.kbtr.aikeyboard.context.ChatRole
import com.kbtr.aikeyboard.context.ScreenChatMessage

data class PromptPair(
    val systemPrompt: String,
    val userPrompt: String,
)

data class TranslatedChatItem(
    val id: Int,
    val role: ChatRole,
    val original: String,
    val translated: String,
)

data class IncomingChatResult(
    val detectedLanguage: String,
    val items: List<TranslatedChatItem>,
    val engineLabel: String,
    val latencyMs: Long,
)

data class SmartReplyOption(
    val replyText: String,
    val meaningInReadingLang: String,
)

data class SmartRepliesResult(
    val replies: List<SmartReplyOption>,
    val engineLabel: String,
    val latencyMs: Long,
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
        chatContext: List<ScreenChatMessage>,
        personaNote: String,
        isQwen3Offline: Boolean,
        isCompactOffline: Boolean = false,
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
                appendLine("5. Use the recent chat context only to understand pronouns, honorifics, gender, tense, and nuance—do NOT repeat or translate the chat context.")
                appendLine("6. Preserve emojis and natural punctuation.")
                appendLine("7. Output ONLY the final translated message ready to send in chat. No explanations, no quotes, no labels, no notes.")
            }.trim()
        }

        val contextBlock = if (chatContext.isNotEmpty()) {
            val limit = if (isCompactOffline) 3 else 8
            val maxLen = if (isCompactOffline) 80 else 400
            val formatted = chatContext.takeLast(limit).joinToString("\n") { msg ->
                val who = when (msg.role) {
                    ChatRole.PARTNER -> "Partner"
                    ChatRole.ME -> "Me"
                    ChatRole.UNKNOWN -> "Chat"
                }
                val clean = msg.text.replace('\n', ' ').take(maxLen)
                "[$who]: $clean"
            }
            if (isCompactOffline) "Context:\n$formatted\n" else "Recent chat context:\n$formatted\n\n"
        } else {
            ""
        }

        val noThink = if (isQwen3Offline) "\n/no_think" else ""
        val user = if (isCompactOffline) {
            "${contextBlock}Translate:\n$draft$noThink"
        } else {
            "${contextBlock}Draft message to translate:\n$draft$noThink"
        }
        return PromptPair(system, user)
    }

    fun buildIncomingChatTranslatePrompt(
        messages: List<ScreenChatMessage>,
        readingLangPrompt: String,
        personaNote: String,
        isQwen3Offline: Boolean,
    ): PromptPair {
        val system = buildString {
            appendLine("You are a real-time chat translator reading messages from a phone screen.")
            appendLine("Auto-detect the primary foreign language spoken by [Partner].")
            appendLine("Translate each numbered message naturally into $readingLangPrompt, keeping human chat tone, slang meaning, and accurate pronouns.")
            if (personaNote.isNotBlank()) {
                appendLine("Relationship / pronoun note: $personaNote")
            }
            appendLine("Output format (STRICT):")
            appendLine("Line 1: LANG: <detected partner language name in Vietnamese, e.g. Tiếng Anh / Tiếng Trung / Tiếng Nhật / Tiếng Hàn>")
            appendLine("Following lines: one per input message in exact order:")
            appendLine("[1] <translated text>")
            appendLine("[2] <translated text>")
            appendLine("Do not add commentary, markdown, or extra blank explanations.")
        }.trim()

        val lines = messages.mapIndexed { idx, msg ->
            val who = when (msg.role) {
                ChatRole.PARTNER -> "Partner"
                ChatRole.ME -> "Me"
                ChatRole.UNKNOWN -> "Chat"
            }
            "[${idx + 1}] ($who) ${msg.text.replace('\n', ' ')}"
        }.joinToString("\n")

        val noThink = if (isQwen3Offline) "\n/no_think" else ""
        val user = "Messages to translate:\n$lines$noThink"
        return PromptPair(system, user)
    }

    fun buildScreenVisionTranslatePrompt(
        readingLangPrompt: String,
        personaNote: String,
    ): PromptPair {
        val system = buildString {
            appendLine("You are reading a mobile chat screenshot in RAM to help the user understand it.")
            appendLine("Identify the visible chat bubbles from top to bottom (ignore keyboard, status bar, timestamps, and input box).")
            appendLine("Auto-detect the partner's language and translate each message naturally into $readingLangPrompt.")
            if (personaNote.isNotBlank()) {
                appendLine("Pronoun / style note: $personaNote")
            }
            appendLine("Output format (STRICT):")
            appendLine("Line 1: LANG: <detected partner language name in Vietnamese>")
            appendLine("Following lines (left bubbles are Partner, right bubbles are Me):")
            appendLine("[1] (Partner) <original brief> => <natural translation>")
            appendLine("[2] (Me) <original brief> => <natural translation>")
            appendLine("Output ONLY those lines.")
        }.trim()
        return PromptPair(system, "Read and translate the chat bubbles in this screenshot.")
    }

    fun buildSmartRepliesPrompt(
        messages: List<ScreenChatMessage>,
        userIntent: String,
        targetLangPrompt: String,
        readingLangPrompt: String,
        tone: TranslationTone,
        personaNote: String,
        isQwen3Offline: Boolean,
    ): PromptPair {
        val system = buildString {
            appendLine("You are an AI chat reply assistant built into a mobile keyboard.")
            appendLine("Read the recent chat conversation and generate exactly 3 natural, distinct, human-like replies that the user (Me) can send next.")
            appendLine("CRITICAL LANGUAGE RULE: Every reply BEFORE '|||' MUST be written strictly in $targetLangPrompt using its native script (do NOT write it in $readingLangPrompt unless $targetLangPrompt is $readingLangPrompt). The short meaning AFTER '|||' MUST be written in $readingLangPrompt.")
            appendLine("Tone: ${tone.promptDirective}")
            if (personaNote.isNotBlank()) {
                appendLine("Relationship / pronoun note: $personaNote")
            }
            appendLine("Output format (STRICT — exactly 3 lines, no extra text, no markdown):")
            appendLine("<reply strictly in $targetLangPrompt> ||| <short natural meaning in $readingLangPrompt>")
        }.trim()

        val contextBlock = if (messages.isNotEmpty()) {
            messages.takeLast(10).joinToString("\n") { msg ->
                val who = when (msg.role) {
                    ChatRole.PARTNER -> "Partner"
                    ChatRole.ME -> "Me"
                    ChatRole.UNKNOWN -> "Chat"
                }
                "[$who]: ${msg.text.replace('\n', ' ')}"
            }
        } else {
            "(No screen messages captured yet)"
        }

        val intentBlock = if (userIntent.isNotBlank()) {
            "\n\nUser's intended reply idea (may be rough shorthand or Vietnamese):\n$userIntent"
        } else {
            "\n\nGenerate 3 natural follow-up replies fitting the conversation."
        }

        val noThink = if (isQwen3Offline) "\n/no_think" else ""
        val user = "Conversation:\n$contextBlock$intentBlock$noThink"
        return PromptPair(system, user)
    }

    fun cleanLlmOutput(raw: String, stripWrappingQuotes: Boolean = false): String {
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
        return text.trim()
    }

    fun parseIncomingTranslations(
        rawOutput: String,
        originals: List<ScreenChatMessage>,
    ): Pair<String, List<TranslatedChatItem>> {
        val cleaned = cleanLlmOutput(rawOutput, stripWrappingQuotes = false)
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var detectedLang = "Tự động"
        val mapByIndex = mutableMapOf<Int, String>()
        val unnumberedLines = mutableListOf<String>()

        val numberedRegex = Regex("""^\[?(\d+)]?[.):\-]?\s*(.*)$""")
        for (line in lines) {
            if (line.startsWith("LANG:", ignoreCase = true)) {
                detectedLang = line.substringAfter(':').trim().ifBlank { "Tự động" }
                continue
            }
            val match = numberedRegex.matchEntire(line)
            if (match != null) {
                val idx = match.groupValues[1].toIntOrNull()
                val text = match.groupValues[2].trim()
                if (idx != null && idx in 1..originals.size && text.isNotEmpty()) {
                    mapByIndex[idx] = cleanRolePrefix(text)
                    continue
                }
            }
            unnumberedLines.add(cleanRolePrefix(line))
        }

        val items = originals.mapIndexed { i, msg ->
            val translated = mapByIndex[i + 1]
                ?: unnumberedLines.getOrNull(i)
                ?: if (originals.size == 1) cleaned else msg.text
            TranslatedChatItem(
                id = msg.id,
                role = msg.role,
                original = msg.text,
                translated = translated,
            )
        }
        return detectedLang to items
    }

    fun parseVisionTranslations(rawOutput: String): Pair<String, List<TranslatedChatItem>> {
        val cleaned = cleanLlmOutput(rawOutput, stripWrappingQuotes = false)
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var detectedLang = "Tự động"
        val items = mutableListOf<TranslatedChatItem>()
        var nextId = 1

        for (line in lines) {
            if (line.startsWith("LANG:", ignoreCase = true)) {
                detectedLang = line.substringAfter(':').trim().ifBlank { "Tự động" }
                continue
            }
            val role = when {
                line.contains("(Partner)", ignoreCase = true) -> ChatRole.PARTNER
                line.contains("(Me)", ignoreCase = true) -> ChatRole.ME
                else -> ChatRole.UNKNOWN
            }
            val body = line
                .replace(Regex("""^\[\d+]\s*"""), "")
                .replace(Regex("""^\((Partner|Me|Chat)\)\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (body.isEmpty()) continue
            val parts = body.split("=>", limit = 2)
            if (parts.size == 2) {
                items.add(
                    TranslatedChatItem(
                        id = nextId++,
                        role = role,
                        original = parts[0].trim(),
                        translated = parts[1].trim(),
                    ),
                )
            } else {
                items.add(
                    TranslatedChatItem(
                        id = nextId++,
                        role = role,
                        original = "",
                        translated = body,
                    ),
                )
            }
        }
        return detectedLang to items
    }

    fun parseSmartReplies(rawOutput: String): List<SmartReplyOption> {
        val cleaned = cleanLlmOutput(rawOutput, stripWrappingQuotes = false)
        val lines = cleaned.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("```") }

        val parsed = mutableListOf<SmartReplyOption>()
        for (line in lines) {
            val strippedLine = line.replace(Regex("""^(\d+[.)]|[-*•])\s+"""), "").trim()
            if (strippedLine.isEmpty()) continue
            if (strippedLine.contains("|||")) {
                val parts = strippedLine.split("|||", limit = 2)
                val reply = cleanLlmOutput(parts[0], stripWrappingQuotes = true)
                val meaning = parts[1].trim()
                if (reply.isNotEmpty()) {
                    parsed.add(SmartReplyOption(reply, meaning))
                }
            } else if (strippedLine.contains(" | ")) {
                val parts = strippedLine.split(" | ", limit = 2)
                val reply = cleanLlmOutput(parts[0], stripWrappingQuotes = true)
                val meaning = parts[1].trim()
                if (reply.isNotEmpty()) {
                    parsed.add(SmartReplyOption(reply, meaning))
                }
            } else {
                val reply = cleanLlmOutput(strippedLine, stripWrappingQuotes = true)
                if (reply.isNotEmpty()) {
                    parsed.add(SmartReplyOption(reply, ""))
                }
            }
            if (parsed.size >= 3) break
        }
        return parsed
    }

    private fun buildCompactOfflineSystemPrompt(
        targetLangPrompt: String,
        tone: TranslationTone,
        personaNote: String,
    ): String {
        val condensedTarget = if (targetLangPrompt.startsWith("the exact same language used by the chat partner", ignoreCase = true)) {
            val fallback = targetLangPrompt.substringAfter("default to ", "").removeSuffix(")").trim()
            if (fallback.isNotEmpty()) "the partner's language (default $fallback)" else "the partner's language"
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

    private fun cleanRolePrefix(text: String): String {
        return text
            .replace(Regex("""^\((Partner|Me|Chat|Đối phương|Tôi)\)\s*:?\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^\[(Partner|Me|Chat|Đối phương|Tôi)]\s*:?\s*""", RegexOption.IGNORE_CASE), "")
            .trim()
    }
}
