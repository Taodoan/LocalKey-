package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ai.OfflineLlamaEngine
import com.kbtr.aikeyboard.ai.PromptBuilder
import com.kbtr.aikeyboard.ai.TranslationTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptAndParserTest {

    @Test
    fun cleanLlmOutputRemovesThinkBlocksAndStopTokens() {
        val raw = "<think>Let me analyze the slang...</think>\n\"Sure, I'll send the file tomorrow!\"<|im_end|>"
        val cleaned = PromptBuilder.cleanLlmOutput(raw, stripWrappingQuotes = true)
        assertEquals("Sure, I'll send the file tomorrow!", cleaned)
        assertFalse(cleaned.contains("<think>"))
    }

    @Test
    fun cleanLlmOutputRemovesUnclosedThinkTag() {
        val raw = "Hello there!<think>oops truncated"
        val cleaned = PromptBuilder.cleanLlmOutput(raw)
        assertEquals("Hello there!", cleaned)
    }

    @Test
    fun outgoingPromptIncludesNoThinkForQwen3Offline() {
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ko ranh dau",
            targetLangPrompt = "English",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "Close friend",
            isQwen3Offline = true,
        )
        assertTrue(prompt.userPrompt.contains("/no_think"))
        assertTrue(prompt.systemPrompt.contains("Close friend"))
        assertFalse(prompt.userPrompt.contains("Recent chat context"))
    }

    @Test
    fun compactOfflinePromptIsShortAndIncludesNoThink() {
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ko ranh",
            targetLangPrompt = "Simplified Chinese",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
        )
        assertTrue(prompt.systemPrompt.length < 240)
        assertTrue(prompt.systemPrompt.contains("Output ONLY the translation."))
        assertTrue(prompt.userPrompt.contains("ko ranh"))
        assertTrue(prompt.userPrompt.contains("/no_think"))
    }

    @Test
    fun compactOfflinePromptRemainsUnder240CharsEvenWithLongPersonaAndAutoPartner() {
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ok",
            targetLangPrompt = "the exact same language used by the chat partner (auto-detect from the context, or default to English)",
            tone = TranslationTone.POLITE_WORK,
            personaNote = "Very long persona note ".repeat(20),
            isQwen3Offline = true,
            isCompactOffline = true,
        )
        assertTrue(prompt.systemPrompt.length < 240)
        assertTrue(prompt.systemPrompt.contains("Output ONLY the translation."))
        assertTrue(prompt.userPrompt.contains("/no_think"))
    }

    @Test
    fun qwen3NoThinkPrefillInjectsEmptyThinkBlockSafely() {
        val raw = "<|im_start|>system\nTranslate.<|im_end|>\n<|im_start|>user\nhi<|im_end|>\n<|im_start|>assistant\n"
        val patched = OfflineLlamaEngine.applyQwen3NoThinkPrefill(raw, isQwen3 = true)
        assertTrue(patched.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        val rawNoTrailingNewline = "<|im_start|>system\nTranslate.<|im_end|>\n<|im_start|>user\nhi<|im_end|>\n<|im_start|>assistant"
        val patchedNoTrailing = OfflineLlamaEngine.applyQwen3NoThinkPrefill(rawNoTrailingNewline, isQwen3 = true)
        assertTrue(patchedNoTrailing.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        // Does not duplicate if already present
        assertEquals(patched, OfflineLlamaEngine.applyQwen3NoThinkPrefill(patched, isQwen3 = true))

        // Leaves non-Qwen3 untouched
        assertEquals(raw, OfflineLlamaEngine.applyQwen3NoThinkPrefill(raw, isQwen3 = false))
    }

    @Test
    fun vietnamesePostProcessorFixesQ40SpellingGlitchesDuringStreamingAndCleanup() {
        val cleaned = PromptBuilder.cleanLlmOutput(
            raw = "Ánh đèn lấp lóp trên phố, bát cơm dẻn thơm phứt.",
            targetLanguageCode = "vi",
        )
        assertEquals("Ánh đèn lấp lánh trên phố, bát cơm dẻo thơm phức.", cleaned)

        val throttle = com.kbtr.aikeyboard.ai.StreamingTokenThrottle(minIntervalMs = 80L)
        assertEquals(
            "Ánh đèn lấp lánh",
            throttle.onToken("Ánh đèn lấp lóp", nowMs = 100L, targetLanguageCode = "vi"),
        )
        // Does not alter unrelated Vietnamese words
        assertEquals(
            "Hôm nay trời đẹp quá",
            PromptBuilder.cleanLlmOutput("Hôm nay trời đẹp quá", targetLanguageCode = "vi"),
        )
    }

    @Test
    fun culturalGlossaryInjectsIntoUserPromptWhileKeepingCompactSystemPromptStatic() {
        val ruPrompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "buổi tối cuối đông ăn bánh cuốn nóng",
            targetLangPrompt = "Russian",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
            targetLanguageCode = "ru",
        )
        assertTrue(ruPrompt.systemPrompt.length < 240)
        assertFalse(ruPrompt.systemPrompt.contains("bánh cuốn"))
        assertTrue(ruPrompt.userPrompt.contains("Glossary:"))
        assertTrue(ruPrompt.userPrompt.contains("бань куон"))
        assertTrue(ruPrompt.userPrompt.contains("конец зимы"))

        val jaPrompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ăn bánh cuốn",
            targetLangPrompt = "Japanese",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
            targetLanguageCode = "ja",
        )
        assertTrue(jaPrompt.userPrompt.contains("バインクオン"))

        val zhPrompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "bánh cuốn",
            targetLangPrompt = "Simplified Chinese",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
            targetLanguageCode = "zh-Hans",
        )
        assertTrue(zhPrompt.userPrompt.contains("越南卷粉"))

        // Unrelated text injects no glossary
        val plainPrompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "hẹn gặp bạn ngày mai",
            targetLangPrompt = "English",
            tone = TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
            targetLanguageCode = "en",
        )
        assertFalse(plainPrompt.userPrompt.contains("Glossary:"))
    }
}
