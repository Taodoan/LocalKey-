package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.ime.EditableTelexBuffer
import com.kbtr.aikeyboard.ime.EnterKeyPolicy
import com.kbtr.aikeyboard.ime.InputShortcutHelper
import com.kbtr.aikeyboard.ime.InternalInputTarget
import com.kbtr.aikeyboard.ime.KeyGestureLogic
import com.kbtr.aikeyboard.ime.LiveSyncVisualState
import com.kbtr.aikeyboard.ime.ShiftState
import com.kbtr.aikeyboard.ime.ToolbarAndCommaPolicy
import com.kbtr.aikeyboard.ime.ToolbarCustomizationPolicy
import com.kbtr.aikeyboard.ime.ToolbarToolId
import com.kbtr.aikeyboard.ime.WordDeletionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyGestureAndShortcutTest {

    @Test
    fun symbolHintMappingRespectsRowsAndNumberRowVisibility() {
        val topCases = listOf(
            'q' to '1', 'w' to '2', 'e' to '3', 'r' to '4', 't' to '5',
            'y' to '6', 'u' to '7', 'i' to '8', 'o' to '9', 'p' to '0',
            'Q' to '1', 'P' to '0',
        )
        for ((key, expectedHint) in topCases) {
            assertEquals("Top key '$key' without num row", expectedHint, KeyGestureLogic.symbolHintForKey(key, showSeparateNumRow = false))
            assertNull("Top key '$key' with num row", KeyGestureLogic.symbolHintForKey(key, showSeparateNumRow = true))
        }

        val midAndBotCases = listOf(
            'a' to '@', 's' to '#', 'd' to '₫', 'f' to '_', 'g' to '&',
            'h' to '-', 'j' to '+', 'k' to '(', 'l' to ')',
            'z' to '*', 'x' to '"', 'c' to '\'', 'v' to ':', 'b' to ';',
            'n' to '!', 'm' to '?',
        )
        for ((key, expectedHint) in midAndBotCases) {
            assertEquals(expectedHint, KeyGestureLogic.symbolHintForKey(key, showSeparateNumRow = false))
            assertEquals(expectedHint, KeyGestureLogic.symbolHintForKey(key, showSeparateNumRow = true))
        }

        assertNull(KeyGestureLogic.symbolHintForKey('1', showSeparateNumRow = false))
        assertNull(KeyGestureLogic.symbolHintForKey(' ', showSeparateNumRow = false))
    }

    @Test
    fun swipeDownTriggerRequiresVerticalDominanceAndThreshold() {
        assertTrue(KeyGestureLogic.isSwipeDownTriggered(dx = 0f, dy = 40f, minVerticalPx = 36f))
        assertTrue(KeyGestureLogic.isSwipeDownTriggered(dx = 15f, dy = 36f, minVerticalPx = 36f))
        assertFalse(KeyGestureLogic.isSwipeDownTriggered(dx = 0f, dy = 35.9f, minVerticalPx = 36f))
        assertFalse(KeyGestureLogic.isSwipeDownTriggered(dx = 40f, dy = 42f, minVerticalPx = 36f))
        assertFalse(KeyGestureLogic.isSwipeDownTriggered(dx = 0f, dy = -50f, minVerticalPx = 36f))
    }

    @Test
    fun wordDeletionHelperHandlesWordsSpacesPunctuationNewlinesAndEmoji() {
        val cases = listOf(
            "" to 0,
            "hello" to 5,
            "xin chao" to 4,
            "xin chao " to 5,
            "xin chao   " to 7,
            "tiếng " to 6,
            "don't" to 5,
            "it’s" to 4,
            "abc\n" to 1,
            "abc\r\n" to 2,
            "abc\r" to 1,
            "hi..." to 3,
            "what!?" to 2,
            "hi 😀" to 2,
            "😀" to 2,
            "hi ❤️" to 2,
        )
        for ((input, expectedCount) in cases) {
            assertEquals("WordDeletionHelper failed for '$input'", expectedCount, WordDeletionHelper.countCharsToDeletePreviousWord(input))
        }
    }

    @Test
    fun editableTelexBufferDeletesPreviousWordCleanlyAndSurrogateSafely() {
        val buf = EditableTelexBuffer()
        buf.insertText("xin chao 😀 bạn")
        buf.deletePreviousWord()
        assertEquals("xin chao 😀 ", buf.text)

        buf.deletePreviousWord() // deletes trailing space + 😀 (surrogate pair)
        assertEquals("xin chao ", buf.text)

        buf.deletePreviousWord() // deletes trailing space + "chao"
        assertEquals("xin ", buf.text)

        // Mid-cursor word deletion with active composing
        buf.clear()
        buf.insertText("mot hai ba")
        buf.setCursor(7) // after "mot hai"
        buf.insertChar('s', telexEnabled = true) // "hái"
        assertEquals("mot hái ba", buf.text)
        buf.deletePreviousWord()
        assertEquals("mot  ba", buf.text)
        assertEquals(4, buf.cursor)
    }

    @Test
    fun doubleSpacePeriodValidatesWindowTextAndFieldType() {
        assertTrue(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hello ",
                nowMs = 1_200L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        assertTrue(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "item2 ",
                nowMs = 1_319L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        // Expired window (>= 320ms)
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hello ",
                nowMs = 1_320L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        // Disabled or password field
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hello ",
                nowMs = 1_100L,
                lastSpaceMs = 1_000L,
                enabled = false,
                isPasswordField = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hello ",
                nowMs = 1_100L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = true,
            ),
        )
        // Double spaces or punctuation before space should not trigger
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hello  ",
                nowMs = 1_100L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "hi. ",
                nowMs = 1_100L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
    }

    @Test
    fun autoSpaceAfterPunctuationGuardsConsecutivePunctuationAndNumbers() {
        for (punct in listOf(',', '.', '!', '?', ';', ':')) {
            assertTrue(
                "Expected auto-space for '$punct' after word",
                InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                    ch = punct,
                    textBeforeCursor = "hello",
                    enabled = true,
                    isRestrictedField = false,
                    isChineseMode = false,
                ),
            )
        }

        // Consecutive punctuation guard ("...", "!?", ",.")
        assertFalse(
            InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = '.',
                textBeforeCursor = "wait..",
                enabled = true,
                isRestrictedField = false,
                isChineseMode = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = '?',
                textBeforeCursor = "what!",
                enabled = true,
                isRestrictedField = false,
                isChineseMode = false,
            ),
        )

        // Decimal / number guard for '.' and ','
        assertFalse(
            InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = '.',
                textBeforeCursor = "3",
                enabled = true,
                isRestrictedField = false,
                isChineseMode = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = ',',
                textBeforeCursor = "1",
                enabled = true,
                isRestrictedField = false,
                isChineseMode = false,
            ),
        )
        assertTrue(
            InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = '!',
                textBeforeCursor = "3",
                enabled = true,
                isRestrictedField = false,
                isChineseMode = false,
            ),
        )

        // Restricted, Chinese mode, disabled, whitespace, empty
        assertFalse(InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation('.', "hello", enabled = false, isRestrictedField = false, isChineseMode = false))
        assertFalse(InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation('.', "hello", enabled = true, isRestrictedField = true, isChineseMode = false))
        assertFalse(InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation('.', "hello", enabled = true, isRestrictedField = false, isChineseMode = true))
        assertFalse(InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation('.', "hello ", enabled = true, isRestrictedField = false, isChineseMode = false))
        assertFalse(InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation('.', "", enabled = true, isRestrictedField = false, isChineseMode = false))
    }

    @Test
    fun autoReturnAfterApostropheRequiresSymbolsLayerAndFlag() {
        assertTrue(InputShortcutHelper.shouldAutoReturnToAlphaAfterChar('\'', isSymbolsLayer = true, enabled = true))
        assertFalse(InputShortcutHelper.shouldAutoReturnToAlphaAfterChar('\'', isSymbolsLayer = false, enabled = true))
        assertFalse(InputShortcutHelper.shouldAutoReturnToAlphaAfterChar('\'', isSymbolsLayer = true, enabled = false))
        assertFalse(InputShortcutHelper.shouldAutoReturnToAlphaAfterChar(',', isSymbolsLayer = true, enabled = true))
    }

    @Test
    fun wordDeletionHelperHandlesUnicodeClustersNfdMarksFlagsAndQuotes() {
        val cases = listOf(
            "xin tie\u0302\u0301ng " to 8, // space + NFD "tieng" with combining circumflex & acute
            "a\u0301" to 2,
            "num 1\uFE0F\u20E3" to 3, // keycap 1️⃣
            "tag #\uFE0F\u20E3" to 3, // keycap #️⃣
            "fire \u2764\uFE0F\u200D\uD83D\uDD25" to 5, // ❤️‍🔥
            "dev \uD83E\uDDD1\u200D\uD83D\uDCBB" to 5, // 🧑‍💻
            "bear \uD83D\uDC3B\u200D\u2744\uFE0F" to 5, // 🐻‍❄️
            "\uD83C\uDDFB\uD83C\uDDF3\uD83C\uDDFA\uD83C\uDDF8" to 4, // 🇻🇳🇺🇸 -> deletes only 🇺🇸
            "hi\u200D" to 1, // dangling ZWJ
            "abc\n   " to 3, // trailing spaces after newline stop at newline
            "'hello'" to 1, // trailing quote treated as punctuation unit
            "can't'" to 1,
        )
        for ((input, expectedCount) in cases) {
            assertEquals("WordDeletionHelper Unicode failed for '$input'", expectedCount, WordDeletionHelper.countCharsToDeletePreviousWord(input))
        }
    }

    @Test
    fun shortcutHelpersEnforceTimingBoundariesNegativeDeltaEmojiAndNonAutoSpacePunctuation() {
        // Exact boundary 319ms vs 320ms and negative clock delta
        assertTrue(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "word ",
                nowMs = 1_319L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "word ",
                nowMs = 1_320L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "word ",
                nowMs = 999L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )
        // Emoji (surrogate pair) before space should not turn into ". "
        assertFalse(
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = "\uD83D\uDE00 ",
                nowMs = 1_100L,
                lastSpaceMs = 1_000L,
                enabled = true,
                isPasswordField = false,
            ),
        )

        // Non-auto-space punctuation should never trigger auto-space
        for (ch in listOf('-', '/', '\'', '@', '#')) {
            assertFalse(
                "Did not expect auto-space for '$ch'",
                InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                    ch = ch,
                    textBeforeCursor = "hello",
                    enabled = true,
                    isRestrictedField = false,
                    isChineseMode = false,
                ),
            )
        }
    }

    @Test
    fun commaLongPressSettingsPolicyPreservesNullSymbolHintAndIgnoresSwipeDown() {
        assertNull(KeyGestureLogic.symbolHintForKey(',', showSeparateNumRow = false))
        assertNull(KeyGestureLogic.symbolHintForKey(',', showSeparateNumRow = true))
        assertNull(KeyGestureLogic.symbolHintForKey('，', showSeparateNumRow = false))

        assertEquals(
            ToolbarAndCommaPolicy.COMMA_SETTINGS_HINT,
            ToolbarAndCommaPolicy.longPressHintForBottomKey(',', showCommaKey = true),
        )
        assertEquals(
            ToolbarAndCommaPolicy.COMMA_SETTINGS_HINT,
            ToolbarAndCommaPolicy.longPressHintForBottomKey('，', showCommaKey = true),
        )
        assertNull(ToolbarAndCommaPolicy.longPressHintForBottomKey(',', showCommaKey = false))
        assertNull(ToolbarAndCommaPolicy.longPressHintForBottomKey('.', showCommaKey = true))

        // Long press on comma opens settings; swipe-down does not; tap emits comma
        assertEquals(
            ToolbarAndCommaPolicy.CommaGestureAction.OPEN_SETTINGS,
            ToolbarAndCommaPolicy.resolveCommaGesture(',', isLongPress = true, swipeDownTriggered = false),
        )
        assertEquals(
            ToolbarAndCommaPolicy.CommaGestureAction.OPEN_SETTINGS,
            ToolbarAndCommaPolicy.resolveCommaGesture('，', isLongPress = true, swipeDownTriggered = false),
        )
        assertFalse(
            ToolbarAndCommaPolicy.shouldTriggerCommaSettingsOnLongPress(
                ch = ',',
                isLongPress = true,
                swipeDownTriggered = true,
            ),
        )
        assertEquals(
            ToolbarAndCommaPolicy.CommaGestureAction.EMIT_CHAR,
            ToolbarAndCommaPolicy.resolveCommaGesture(',', isLongPress = false, swipeDownTriggered = false),
        )
        assertEquals(
            ToolbarAndCommaPolicy.CommaGestureAction.NONE,
            ToolbarAndCommaPolicy.resolveCommaGesture('.', isLongPress = true, swipeDownTriggered = false),
        )
    }

    @Test
    fun autoSyncDebounceAndRamStatusPolicyMatchesOfflineAndOnlineModes() {
        assertTrue(
            ToolbarAndCommaPolicy.isAutoSyncEnabled(
                engineMode = EngineMode.OFFLINE,
                hasOnlineApiKey = false,
                offlineAutoTranslate = true,
                hasOfflineModel = true,
            ),
        )
        assertFalse(
            ToolbarAndCommaPolicy.isAutoSyncEnabled(
                engineMode = EngineMode.OFFLINE,
                hasOnlineApiKey = true,
                offlineAutoTranslate = false,
                hasOfflineModel = true,
            ),
        )
        assertFalse(
            ToolbarAndCommaPolicy.isAutoSyncEnabled(
                engineMode = EngineMode.OFFLINE,
                hasOnlineApiKey = false,
                offlineAutoTranslate = true,
                hasOfflineModel = false,
            ),
        )
        assertTrue(
            ToolbarAndCommaPolicy.isAutoSyncEnabled(
                engineMode = EngineMode.HYBRID,
                hasOnlineApiKey = false,
                offlineAutoTranslate = true,
                hasOfflineModel = true,
            ),
        )
        assertTrue(
            ToolbarAndCommaPolicy.isAutoSyncEnabled(
                engineMode = EngineMode.ONLINE,
                hasOnlineApiKey = true,
                offlineAutoTranslate = false,
                hasOfflineModel = false,
            ),
        )

        assertEquals(600L, ToolbarAndCommaPolicy.autoSyncDebounceMs(EngineMode.ONLINE, hasOnlineApiKey = true))
        assertEquals(600L, ToolbarAndCommaPolicy.autoSyncDebounceMs(EngineMode.HYBRID, hasOnlineApiKey = true))
        assertEquals(900L, ToolbarAndCommaPolicy.autoSyncDebounceMs(EngineMode.OFFLINE, hasOnlineApiKey = true))
        assertEquals(900L, ToolbarAndCommaPolicy.autoSyncDebounceMs(EngineMode.HYBRID, hasOnlineApiKey = false))

        assertEquals("Đã nạp RAM", ToolbarAndCommaPolicy.formatCompactRamStatus(ModelLoadState.READY, hasOfflineModel = true))
        assertEquals("Đang nạp...", ToolbarAndCommaPolicy.formatCompactRamStatus(ModelLoadState.LOADING, hasOfflineModel = true))
        assertEquals("Chưa nạp", ToolbarAndCommaPolicy.formatCompactRamStatus(ModelLoadState.UNLOADED, hasOfflineModel = true))
        assertEquals("Chưa chọn", ToolbarAndCommaPolicy.formatCompactRamStatus(ModelLoadState.UNLOADED, hasOfflineModel = false))
        assertEquals("Lỗi", ToolbarAndCommaPolicy.formatCompactRamStatus(ModelLoadState.ERROR, hasOfflineModel = true))
    }

    @Test
    fun toolbarCustomizationPolicyDefaultEncodeDecodePinAndUnpinWork() {
        val defaults = ToolbarCustomizationPolicy.DEFAULT_PINNED
        assertEquals(
            listOf(
                ToolbarToolId.TRANSLATE,
                ToolbarToolId.CLIPBOARD,
                ToolbarToolId.THEME,
                ToolbarToolId.LANGUAGE_SWITCH,
            ),
            defaults,
        )
        assertEquals(ToolbarCustomizationPolicy.MAX_PINNED_SLOTS, defaults.size)
        // AGENTS.md guardrail: SETTINGS must never be pinned adjacent to LANGUAGE_SWITCH
        assertFalse(defaults.contains(ToolbarToolId.SETTINGS))

        // Encode / decode roundtrip
        val custom = listOf(
            ToolbarToolId.ONE_HANDED,
            ToolbarToolId.RESIZE,
            ToolbarToolId.EMOJI,
            ToolbarToolId.NUMBER_ROW,
        )
        val encoded = ToolbarCustomizationPolicy.encodePinned(custom)
        assertEquals("one_handed,resize,emoji,number_row", encoded)
        assertEquals(custom, ToolbarCustomizationPolicy.decodePinned(encoded))

        // Legacy removed tool IDs (chat_ai, text_edit) are safely dropped during decode
        assertEquals(
            listOf(ToolbarToolId.TRANSLATE, ToolbarToolId.CLIPBOARD),
            ToolbarCustomizationPolicy.decodePinned("translate,chat_ai,text_edit,clipboard"),
        )

        // Corrupt, blank, duplicate, and oversized recovery
        assertEquals(defaults, ToolbarCustomizationPolicy.decodePinned(null))
        assertEquals(defaults, ToolbarCustomizationPolicy.decodePinned("   "))
        assertEquals(defaults, ToolbarCustomizationPolicy.decodePinned("unknown,invalid"))
        assertEquals(
            listOf(ToolbarToolId.TRANSLATE, ToolbarToolId.RESIZE, ToolbarToolId.EMOJI, ToolbarToolId.THEME),
            ToolbarCustomizationPolicy.decodePinned("translate, bad, translate, resize, emoji, theme, settings"),
        )

        // Grid tools & pagination exclude pinned items (11 total - 4 pinned = 7 grid tools -> pages of 6 and 1)
        val gridTools = ToolbarCustomizationPolicy.gridToolsFor(defaults)
        assertEquals(ToolbarToolId.entries.size - defaults.size, gridTools.size)
        assertEquals(7, gridTools.size)
        assertTrue(gridTools.none { it in defaults })
        assertTrue(gridTools.contains(ToolbarToolId.SETTINGS))
        val pages = ToolbarCustomizationPolicy.gridPagesFor(defaults)
        assertEquals(2, pages.size)
        assertEquals(6, pages[0].size)
        assertEquals(1, pages[1].size)
        assertEquals(gridTools, pages.flatten())

        // pinToolAt: swap existing pinned tool to another slot
        val swapped = ToolbarCustomizationPolicy.pinToolAt(defaults, ToolbarToolId.LANGUAGE_SWITCH, slotIndex = 0)
        assertEquals(
            listOf(
                ToolbarToolId.LANGUAGE_SWITCH,
                ToolbarToolId.CLIPBOARD,
                ToolbarToolId.THEME,
                ToolbarToolId.TRANSLATE,
            ),
            swapped,
        )

        // pinToolAt: replace slot with unpinned tool when at capacity
        val replaced = ToolbarCustomizationPolicy.pinToolAt(defaults, ToolbarToolId.EMOJI, slotIndex = 99)
        assertEquals(
            listOf(
                ToolbarToolId.TRANSLATE,
                ToolbarToolId.CLIPBOARD,
                ToolbarToolId.THEME,
                ToolbarToolId.EMOJI,
            ),
            replaced,
        )

        // unpinTool & re-pin below capacity
        val unpinned = ToolbarCustomizationPolicy.unpinTool(defaults, ToolbarToolId.THEME)
        assertEquals(3, unpinned.size)
        assertFalse(unpinned.contains(ToolbarToolId.THEME))
        val reinserted = ToolbarCustomizationPolicy.pinToolAt(unpinned, ToolbarToolId.RESIZE, slotIndex = 1)
        assertEquals(
            listOf(
                ToolbarToolId.TRANSLATE,
                ToolbarToolId.RESIZE,
                ToolbarToolId.CLIPBOARD,
                ToolbarToolId.LANGUAGE_SWITCH,
            ),
            reinserted,
        )
    }

    @Test
    fun periodQuickPunctuationLongPressCandidatesAndPopupCellResolutionWork() {
        assertEquals(2, KeyGestureLogic.PERIOD_QUICK_PUNCTUATION_ROWS.size)
        assertEquals(
            listOf("&", "%", "+", "\"", "-", ":", "'", "@"),
            KeyGestureLogic.PERIOD_QUICK_PUNCTUATION_ROWS[0],
        )
        assertEquals(
            listOf(";", "/", "(", ")", "#", "!", ",", "?"),
            KeyGestureLogic.PERIOD_QUICK_PUNCTUATION_ROWS[1],
        )

        // longPressCandidatesForKey respects showSeparateNumRow and places symbolHint first
        assertTrue(KeyGestureLogic.longPressCandidatesForKey('q', showSeparateNumRow = true).isEmpty())
        assertEquals("1", KeyGestureLogic.longPressCandidatesForKey('q', showSeparateNumRow = false).first())
        val dCandidates = KeyGestureLogic.longPressCandidatesForKey('d', showSeparateNumRow = true)
        assertEquals("₫", dCandidates.first())
        assertTrue(dCandidates.contains("$"))
        assertTrue(KeyGestureLogic.longPressCandidatesForKey(' ', showSeparateNumRow = false).isEmpty())

        // resolvePopupCellIndex: in-bounds, edge-clamp inside cancel margin, outside cancel margin, invalid dims
        assertEquals(
            0 to 0,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 110f, fingerY = 210f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        assertEquals(
            1 to 3,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 290f, fingerY = 290f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        // Inside cancel margin but outside rect -> clamps to nearest edge cell
        assertEquals(
            0 to 0,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 75f, fingerY = 180f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        assertEquals(
            1 to 3,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 330f, fingerY = 330f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        // Strictly outside cancel margin -> null
        assertNull(
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 69f, fingerY = 250f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        assertNull(
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 150f, fingerY = 331f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 2, colCount = 4, cancelMarginPx = 30f,
            ),
        )
        assertNull(
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 150f, fingerY = 250f,
                popupRectLeft = 100f, popupRectTop = 200f, popupRectRight = 300f, popupRectBottom = 300f,
                rowCount = 0, colCount = 4, cancelMarginPx = 30f,
            ),
        )
    }

    @Test
    fun enterKeyPolicyHandlesNoEnterActionShiftFlipAndLongPressNewline() {
        // Multi-line field with IME_FLAG_NO_ENTER_ACTION must show ↵ and insert newline on tap
        val multiLineDone = EnterKeyPolicy.ACTION_DONE or EnterKeyPolicy.FLAG_NO_ENTER_ACTION
        assertFalse(EnterKeyPolicy.hasExecutableImeAction(multiLineDone))
        assertEquals("↵", EnterKeyPolicy.resolveHostActionLabel(multiLineDone))
        val multiSpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = multiLineDone,
            shiftState = ShiftState.OFF,
            activeInternalTarget = InternalInputTarget.NONE,
            liveSyncState = LiveSyncVisualState.IDLE,
        )
        assertEquals("↵", multiSpec.primaryLabel)
        assertTrue(multiSpec.tapInsertsNewline)
        assertFalse(multiSpec.showNewlineCornerHint)
        assertFalse(multiSpec.enableLongPressNewline)

        // Normal Send action shows "Gửi" with corner ↵ hint and long-press newline enabled
        val sendSpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = EnterKeyPolicy.ACTION_SEND,
            shiftState = ShiftState.OFF,
            activeInternalTarget = InternalInputTarget.NONE,
            liveSyncState = LiveSyncVisualState.IDLE,
        )
        assertEquals("Gửi", sendSpec.primaryLabel)
        assertTrue(sendSpec.showNewlineCornerHint)
        assertTrue(sendSpec.enableLongPressNewline)
        assertFalse(sendSpec.tapInsertsNewline)
        assertFalse(sendSpec.restingUseGreen)

        // Shift + Send flips to ↵ so single tap inserts newline
        val shiftSendSpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = EnterKeyPolicy.ACTION_SEND,
            shiftState = ShiftState.ONCE,
            activeInternalTarget = InternalInputTarget.NONE,
            liveSyncState = LiveSyncVisualState.IDLE,
        )
        assertEquals("↵", shiftSendSpec.primaryLabel)
        assertTrue(shiftSendSpec.tapInsertsNewline)
        assertFalse(shiftSendSpec.showNewlineCornerHint)

        // Live Translate synced state shows green "Gửi" with corner ↵ hint
        val syncedSpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = EnterKeyPolicy.ACTION_UNSPECIFIED,
            shiftState = ShiftState.OFF,
            activeInternalTarget = InternalInputTarget.DRAFT_TRANSLATE,
            liveSyncState = LiveSyncVisualState.SYNCED,
        )
        assertEquals("Gửi", syncedSpec.primaryLabel)
        assertTrue(syncedSpec.restingUseGreen)
        assertTrue(syncedSpec.showNewlineCornerHint)
        assertTrue(syncedSpec.enableLongPressNewline)

        // Live Translate typing/dirty shows blue "Dịch" with corner ↵ hint; Shift flips to ↵
        val dirtySpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = EnterKeyPolicy.ACTION_SEND,
            shiftState = ShiftState.OFF,
            activeInternalTarget = InternalInputTarget.DRAFT_TRANSLATE,
            liveSyncState = LiveSyncVisualState.TYPING_WAIT,
        )
        assertEquals("Dịch", dirtySpec.primaryLabel)
        assertFalse(dirtySpec.restingUseGreen)
        assertTrue(dirtySpec.showNewlineCornerHint)

        // Multi-line EditableTelexBuffer newline preserves cursor cleanly
        val buf = EditableTelexBuffer()
        buf.insertText("dòng một")
        buf.insertChar('\n', telexEnabled = false)
        buf.insertText("dòng hai")
        assertEquals("dòng một\ndòng hai", buf.text)
    }

    @Test
    fun popupCellResolutionSupportsAnchorKeyBelowPopupWithoutCancelling() {
        val left = 100f
        val top = 100f
        val right = 300f
        val bottom = 144f
        val anchorFingerY = bottom + 45f
        val bottomMargin = 85f

        // Resting on anchor key 45px below popup stays resolved to the matching column
        assertEquals(
            0 to 0,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 120f, fingerY = anchorFingerY,
                popupRectLeft = left, popupRectTop = top, popupRectRight = right, popupRectBottom = bottom,
                rowCount = 1, colCount = 4, cancelMarginPx = 40f, bottomMarginPx = bottomMargin,
            ),
        )

        // Sliding horizontally along anchor key row selects columns 0..3 cleanly
        assertEquals(
            0 to 1,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 175f, fingerY = anchorFingerY,
                popupRectLeft = left, popupRectTop = top, popupRectRight = right, popupRectBottom = bottom,
                rowCount = 1, colCount = 4, cancelMarginPx = 40f, bottomMarginPx = bottomMargin,
            ),
        )
        assertEquals(
            0 to 2,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 225f, fingerY = anchorFingerY,
                popupRectLeft = left, popupRectTop = top, popupRectRight = right, popupRectBottom = bottom,
                rowCount = 1, colCount = 4, cancelMarginPx = 40f, bottomMarginPx = bottomMargin,
            ),
        )
        assertEquals(
            0 to 3,
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 275f, fingerY = anchorFingerY,
                popupRectLeft = left, popupRectTop = top, popupRectRight = right, popupRectBottom = bottom,
                rowCount = 1, colCount = 4, cancelMarginPx = 40f, bottomMarginPx = bottomMargin,
            ),
        )

        // Dragging below popupRectBottom + bottomMarginPx cancels cleanly
        assertNull(
            KeyGestureLogic.resolvePopupCellIndex(
                fingerX = 175f, fingerY = bottom + bottomMargin + 1f,
                popupRectLeft = left, popupRectTop = top, popupRectRight = right, popupRectBottom = bottom,
                rowCount = 1, colCount = 4, cancelMarginPx = 40f, bottomMarginPx = bottomMargin,
            ),
        )
    }
}
