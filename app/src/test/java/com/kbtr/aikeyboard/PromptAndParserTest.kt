package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ai.PromptBuilder
import com.kbtr.aikeyboard.context.ChatRole
import com.kbtr.aikeyboard.context.ScreenChatMessage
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
    fun parseIncomingTranslationsWithDetectedLang() {
        val originals = listOf(
            ScreenChatMessage(1, ChatRole.PARTNER, "Are you free tonight?", 200),
            ScreenChatMessage(2, ChatRole.ME, "Maybe around 8pm", 320),
        )
        val output = """
            LANG: Tiếng Anh
            [1] Tối nay bạn rảnh không?
            [2] Có thể tầm 8 giờ tối nhé
        """.trimIndent()
        val (lang, items) = PromptBuilder.parseIncomingTranslations(output, originals)
        assertEquals("Tiếng Anh", lang)
        assertEquals(2, items.size)
        assertEquals("Tối nay bạn rảnh không?", items[0].translated)
        assertEquals("Có thể tầm 8 giờ tối nhé", items[1].translated)
    }

    @Test
    fun parseSmartRepliesParsesThreeOptions() {
        val raw = """
            1. Sounds good, let's meet at 3 PM! ||| Nghe ổn đấy, gặp lúc 3h chiều nhé!
            2. Sorry, I'm busy today. How about tomorrow? ||| Xin lỗi hôm nay mình bận, mai nhé?
            3. Sure thing, I'll text you when I'm on the way. ||| Okie, lúc nào đi mình nhắn nhé.
        """.trimIndent()
        val replies = PromptBuilder.parseSmartReplies(raw)
        assertEquals(3, replies.size)
        assertEquals("Sounds good, let's meet at 3 PM!", replies[0].replyText)
        assertEquals("Nghe ổn đấy, gặp lúc 3h chiều nhé!", replies[0].meaningInReadingLang)
        assertTrue(replies[2].replyText.startsWith("Sure thing"))
    }

    @Test
    fun outgoingPromptIncludesNoThinkForQwen3Offline() {
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ko ranh dau",
            targetLangPrompt = "English",
            tone = com.kbtr.aikeyboard.ai.TranslationTone.NATURAL_CHAT,
            chatContext = listOf(ScreenChatMessage(1, ChatRole.PARTNER, "Free tonight?", 100)),
            personaNote = "Close friend",
            isQwen3Offline = true,
        )
        assertTrue(prompt.userPrompt.contains("/no_think"))
        assertTrue(prompt.userPrompt.contains("[Partner]: Free tonight?"))
        assertTrue(prompt.systemPrompt.contains("Close friend"))
    }

    @Test
    fun smartRepliesPromptEnforcesStrictTargetLanguageBeforeSeparator() {
        val prompt = PromptBuilder.buildSmartRepliesPrompt(
            messages = listOf(ScreenChatMessage(1, ChatRole.PARTNER, "你好", 200)),
            userIntent = "",
            targetLangPrompt = "Simplified Chinese",
            readingLangPrompt = "Vietnamese",
            tone = com.kbtr.aikeyboard.ai.TranslationTone.NATURAL_CHAT,
            personaNote = "",
            isQwen3Offline = false,
        )
        assertTrue(prompt.systemPrompt.contains("CRITICAL LANGUAGE RULE"))
        assertTrue(prompt.systemPrompt.contains("strictly in Simplified Chinese"))
        assertTrue(prompt.systemPrompt.contains("<reply strictly in Simplified Chinese> |||"))
    }

    @Test
    fun compactOfflinePromptIsShortAndLimitsContextToThreeMessages() {
        val ctx = (1..6).map { i ->
            ScreenChatMessage(i, if (i % 2 == 0) ChatRole.ME else ChatRole.PARTNER, "msg$i", i * 100)
        }
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ko ranh",
            targetLangPrompt = "Simplified Chinese",
            tone = com.kbtr.aikeyboard.ai.TranslationTone.NATURAL_CHAT,
            chatContext = ctx,
            personaNote = "",
            isQwen3Offline = true,
            isCompactOffline = true,
        )
        assertTrue(prompt.systemPrompt.length < 240)
        assertFalse(prompt.userPrompt.contains("msg1"))
        assertFalse(prompt.userPrompt.contains("msg3"))
        assertTrue(prompt.userPrompt.contains("msg4"))
        assertTrue(prompt.userPrompt.contains("msg6"))
        assertTrue(prompt.userPrompt.contains("/no_think"))
    }

    @Test
    fun compactOfflinePromptRemainsUnder240CharsEvenWithLongPersonaAndAutoPartner() {
        val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
            draft = "ok",
            targetLangPrompt = "the exact same language used by the chat partner (auto-detect from the context, or default to English)",
            tone = com.kbtr.aikeyboard.ai.TranslationTone.POLITE_WORK,
            chatContext = emptyList(),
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
        val patched = com.kbtr.aikeyboard.ai.OfflineLlamaEngine.applyQwen3NoThinkPrefill(raw, isQwen3 = true)
        assertTrue(patched.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        val rawNoTrailingNewline = "<|im_start|>system\nTranslate.<|im_end|>\n<|im_start|>user\nhi<|im_end|>\n<|im_start|>assistant"
        val patchedNoTrailing = com.kbtr.aikeyboard.ai.OfflineLlamaEngine.applyQwen3NoThinkPrefill(rawNoTrailingNewline, isQwen3 = true)
        assertTrue(patchedNoTrailing.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        // Does not duplicate if already present
        assertEquals(patched, com.kbtr.aikeyboard.ai.OfflineLlamaEngine.applyQwen3NoThinkPrefill(patched, isQwen3 = true))

        // Leaves non-Qwen3 untouched
        assertEquals(raw, com.kbtr.aikeyboard.ai.OfflineLlamaEngine.applyQwen3NoThinkPrefill(raw, isQwen3 = false))
    }
}
