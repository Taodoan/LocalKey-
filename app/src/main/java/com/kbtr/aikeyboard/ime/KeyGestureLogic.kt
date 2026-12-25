package com.kbtr.aikeyboard.ime

import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.data.EngineMode
import kotlin.math.abs

enum class ToolbarToolId(val id: String, val titleVi: String) {
    TRANSLATE("translate", "Dịch AI"),
    CLIPBOARD("clipboard", "Nhớ tạm"),
    LANGUAGE_SWITCH("language", "Ngôn ngữ"),
    ONE_HANDED("one_handed", "Một tay"),
    RESIZE("resize", "Đổi cỡ phím"),
    EMOJI("emoji", "Cảm xúc"),
    THEME("theme", "Giao diện"),
    NUMBER_ROW("number_row", "Hàng phím số"),
    AI_MODE("ai_mode", "Chế độ AI"),
    OFFLINE_AUTO("offline_auto", "Tự dịch Offline"),
    SETTINGS("settings", "Cài đặt"),
    ;

    companion object {
        fun fromId(id: String): ToolbarToolId? = entries.firstOrNull { it.id == id }
    }
}

enum class CommaPopupOption {
    OPEN_SETTINGS,
    TOGGLE_ONE_HANDED,
}

object ToolbarCustomizationPolicy {
    const val MAX_PINNED_SLOTS: Int = 4
    const val GRID_PAGE_SIZE: Int = 6

    val DEFAULT_PINNED: List<ToolbarToolId> = listOf(
        ToolbarToolId.TRANSLATE,
        ToolbarToolId.CLIPBOARD,
        ToolbarToolId.THEME,
        ToolbarToolId.LANGUAGE_SWITCH,
    )

    val ALL_TOOLS: List<ToolbarToolId> = ToolbarToolId.entries

    fun encodePinned(tools: List<ToolbarToolId>): String {
        return tools.distinct().take(MAX_PINNED_SLOTS).joinToString(",") { it.id }
    }

    fun decodePinned(raw: String?): List<ToolbarToolId> {
        if (raw.isNullOrBlank()) return DEFAULT_PINNED
        val decoded = raw.split(",")
            .mapNotNull { token -> ToolbarToolId.fromId(token.trim()) }
            .distinct()
            .take(MAX_PINNED_SLOTS)
        return decoded.ifEmpty { DEFAULT_PINNED }
    }

    fun gridToolsFor(pinned: List<ToolbarToolId>): List<ToolbarToolId> {
        val pinnedSet = pinned.toSet()
        return ALL_TOOLS.filterNot { it in pinnedSet }
    }

    fun gridPagesFor(pinned: List<ToolbarToolId>): List<List<ToolbarToolId>> {
        return gridToolsFor(pinned).chunked(GRID_PAGE_SIZE)
    }

    fun pinToolAt(
        currentPinned: List<ToolbarToolId>,
        tool: ToolbarToolId,
        slotIndex: Int,
    ): List<ToolbarToolId> {
        val base = currentPinned.distinct().take(MAX_PINNED_SLOTS).toMutableList()
        val existingIdx = base.indexOf(tool)
        if (existingIdx >= 0) {
            val targetIdx = slotIndex.coerceIn(0, base.lastIndex)
            if (targetIdx == existingIdx) return base
            val displaced = base[targetIdx]
            base[targetIdx] = tool
            base[existingIdx] = displaced
            return base
        }
        if (base.size < MAX_PINNED_SLOTS) {
            val targetIdx = slotIndex.coerceIn(0, base.size)
            base.add(targetIdx, tool)
        } else {
            val targetIdx = slotIndex.coerceIn(0, MAX_PINNED_SLOTS - 1)
            base[targetIdx] = tool
        }
        return base
    }

    fun unpinTool(currentPinned: List<ToolbarToolId>, tool: ToolbarToolId): List<ToolbarToolId> {
        return currentPinned.distinct().filterNot { it == tool }.take(MAX_PINNED_SLOTS)
    }
}

object ToolbarAndCommaPolicy {
    const val COMMA_SETTINGS_HINT: Char = '⚙'
    const val ONLINE_DEBOUNCE_MS: Long = 600L
    const val OFFLINE_DEBOUNCE_MS: Long = 900L

    enum class CommaGestureAction {
        EMIT_CHAR,
        OPEN_SETTINGS,
        NONE,
    }

    fun isCommaSettingsKey(ch: Char): Boolean = ch == ',' || ch == '，'

    fun longPressHintForBottomKey(ch: Char, showCommaKey: Boolean): Char? {
        return if (showCommaKey && isCommaSettingsKey(ch)) COMMA_SETTINGS_HINT else null
    }

    fun resolveCommaGesture(
        ch: Char,
        isLongPress: Boolean,
        swipeDownTriggered: Boolean,
    ): CommaGestureAction {
        if (isLongPress) {
            return if (isCommaSettingsKey(ch) && !swipeDownTriggered) {
                CommaGestureAction.OPEN_SETTINGS
            } else {
                CommaGestureAction.NONE
            }
        }
        return CommaGestureAction.EMIT_CHAR
    }

    fun shouldTriggerCommaSettingsOnLongPress(
        ch: Char,
        isLongPress: Boolean,
        swipeDownTriggered: Boolean,
    ): Boolean {
        return resolveCommaGesture(ch, isLongPress, swipeDownTriggered) == CommaGestureAction.OPEN_SETTINGS
    }

    fun isAutoSyncEnabled(
        engineMode: EngineMode,
        hasOnlineApiKey: Boolean,
        offlineAutoTranslate: Boolean,
        hasOfflineModel: Boolean,
    ): Boolean {
        return when (engineMode) {
            EngineMode.ONLINE -> hasOnlineApiKey
            EngineMode.OFFLINE -> offlineAutoTranslate && hasOfflineModel
            EngineMode.HYBRID -> hasOnlineApiKey || (offlineAutoTranslate && hasOfflineModel)
        }
    }

    fun autoSyncDebounceMs(
        engineMode: EngineMode,
        hasOnlineApiKey: Boolean,
    ): Long {
        val onlineIsPrimary = engineMode == EngineMode.ONLINE ||
            (engineMode == EngineMode.HYBRID && hasOnlineApiKey)
        return if (onlineIsPrimary) ONLINE_DEBOUNCE_MS else OFFLINE_DEBOUNCE_MS
    }

    fun formatCompactRamStatus(
        loadState: ModelLoadState,
        hasOfflineModel: Boolean,
    ): String {
        return when (loadState) {
            ModelLoadState.READY -> "Đã nạp RAM"
            ModelLoadState.LOADING -> "Đang nạp..."
            ModelLoadState.ERROR -> if (hasOfflineModel) "Lỗi" else "Chưa chọn"
            ModelLoadState.UNLOADED -> if (hasOfflineModel) "Chưa nạp" else "Chưa chọn"
        }
    }
}

object KeyGestureLogic {
    private const val TOP_ROW = "qwertyuiop"
    private const val TOP_HINTS = "1234567890"
    private const val MID_ROW = "asdfghjkl"
    private const val MID_HINTS = "@#₫_&-+()"
    private const val BOT_ROW = "zxcvbnm"
    private const val BOT_HINTS = "*\"':;!?"

    val PERIOD_QUICK_PUNCTUATION_ROWS: List<List<String>> = listOf(
        listOf("&", "%", "+", "\"", "-", ":", "'", "@"),
        listOf(";", "/", "(", ")", "#", "!", ",", "?"),
    )

    fun symbolHintForKey(baseChar: Char, showSeparateNumRow: Boolean): Char? {
        val c = baseChar.lowercaseChar()
        val topIdx = TOP_ROW.indexOf(c)
        if (topIdx >= 0) {
            return if (showSeparateNumRow) null else TOP_HINTS[topIdx]
        }
        val midIdx = MID_ROW.indexOf(c)
        if (midIdx >= 0) return MID_HINTS[midIdx]

        val botIdx = BOT_ROW.indexOf(c)
        if (botIdx >= 0) return BOT_HINTS[botIdx]

        return null
    }

    fun longPressCandidatesForKey(baseChar: Char, showSeparateNumRow: Boolean): List<String> {
        val primary = symbolHintForKey(baseChar, showSeparateNumRow) ?: return emptyList()
        return when (baseChar.lowercaseChar()) {
            'd' -> listOf(primary.toString(), "$", "€", "£", "¥")
            'g' -> listOf(primary.toString(), "%", "^")
            's' -> listOf(primary.toString(), "~", "`")
            'h' -> listOf(primary.toString(), "–", "—", "•")
            'j' -> listOf(primary.toString(), "±", "=")
            'k' -> listOf(primary.toString(), "[", "{")
            'l' -> listOf(primary.toString(), "]", "}")
            'z' -> listOf(primary.toString(), "×", "÷")
            'x' -> listOf(primary.toString(), "“", "”")
            'c' -> listOf(primary.toString(), "‘", "’")
            'v' -> listOf(primary.toString(), "…")
            'b' -> listOf(primary.toString(), "/")
            else -> listOf(primary.toString())
        }
    }

    fun resolvePopupCellIndex(
        fingerX: Float,
        fingerY: Float,
        popupRectLeft: Float,
        popupRectTop: Float,
        popupRectRight: Float,
        popupRectBottom: Float,
        rowCount: Int,
        colCount: Int,
        cancelMarginPx: Float,
        bottomMarginPx: Float = cancelMarginPx,
    ): Pair<Int, Int>? {
        if (rowCount <= 0 || colCount <= 0) return null
        val width = popupRectRight - popupRectLeft
        val height = popupRectBottom - popupRectTop
        if (width <= 0f || height <= 0f) return null
        val margin = cancelMarginPx.coerceAtLeast(0f)
        val bottomMargin = bottomMarginPx.coerceAtLeast(margin)
        if (fingerX < popupRectLeft - margin ||
            fingerX > popupRectRight + margin ||
            fingerY < popupRectTop - margin ||
            fingerY > popupRectBottom + bottomMargin
        ) {
            return null
        }
        val col = (((fingerX - popupRectLeft) / width) * colCount).toInt().coerceIn(0, colCount - 1)
        val row = (((fingerY - popupRectTop) / height) * rowCount).toInt().coerceIn(0, rowCount - 1)
        return row to col
    }

    fun isSwipeDownTriggered(dx: Float, dy: Float, minVerticalPx: Float): Boolean {
        return dy >= minVerticalPx && dy > abs(dx) * 1.15f
    }
}

object WordDeletionHelper {
    private fun isVariationSelector(cp: Int): Boolean =
        cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF

    private fun isSkinToneModifier(cp: Int): Boolean =
        cp in 0x1F3FB..0x1F3FF

    private fun isEmojiClusterTrailingCodePoint(cp: Int): Boolean =
        isVariationSelector(cp) || isSkinToneModifier(cp) || cp == 0x20E3

    private fun isEmojiOrSymbol(cp: Int): Boolean =
        cp > 0xFFFF || Character.getType(cp) == Character.OTHER_SYMBOL.toInt()

    private fun isWordCodePoint(cp: Int): Boolean {
        if (Character.isLetterOrDigit(cp)) return true
        if (isVariationSelector(cp) || cp == 0x20E3) return false
        return when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }

    private fun isHorizontalSpace(ch: Char): Boolean = ch == ' ' || ch == '\t'

    private fun consumeSingleEmojiBaseAndModifiers(before: CharSequence, startPos: Int): Int {
        var p = startPos
        while (p > 0) {
            val modCp = Character.codePointBefore(before, p)
            if (!isEmojiClusterTrailingCodePoint(modCp)) break
            p -= Character.charCount(modCp)
        }
        if (p > 0) {
            val baseCp = Character.codePointBefore(before, p)
            p -= Character.charCount(baseCp)
            if (baseCp in 0x1F1E6..0x1F1FF && p > 0) {
                val prevFlag = Character.codePointBefore(before, p)
                if (prevFlag in 0x1F1E6..0x1F1FF) {
                    p -= Character.charCount(prevFlag)
                }
            }
        }
        return p
    }

    fun countCharsToDeletePreviousWord(before: CharSequence): Int {
        val len = before.length
        if (len == 0) return 0

        if (before[len - 1] == '\n') {
            return if (len >= 2 && before[len - 2] == '\r') 2 else 1
        }
        if (before[len - 1] == '\r') {
            return 1
        }

        var pos = len
        // Consume trailing horizontal whitespace first (e.g. "xin chao " -> deletes space + "chao")
        while (pos > 0 && isHorizontalSpace(before[pos - 1])) {
            pos--
        }
        if (pos == 0 || before[pos - 1] == '\n' || before[pos - 1] == '\r') {
            return len - pos
        }

        val firstCp = Character.codePointBefore(before, pos)

        // Emoji clusters (VS-16 U+FE00..U+FE0F, skin tones, keycap U+20E3, ZWJ U+200D, surrogate symbols)
        if (isEmojiClusterTrailingCodePoint(firstCp) || isEmojiOrSymbol(firstCp)) {
            pos = consumeSingleEmojiBaseAndModifiers(before, pos)
            while (pos > 0 && Character.codePointBefore(before, pos) == 0x200D) {
                pos -= 1
                pos = consumeSingleEmojiBaseAndModifiers(before, pos)
            }
            return len - pos
        }

        if (isWordCodePoint(firstCp)) {
            while (pos > 0) {
                val cp = Character.codePointBefore(before, pos)
                if (isWordCodePoint(cp)) {
                    pos -= Character.charCount(cp)
                } else if ((cp == '\''.code || cp == '\u2019'.code) && pos - 1 > 0) {
                    val beforeQuote = Character.codePointBefore(before, pos - 1)
                    if (isWordCodePoint(beforeQuote)) {
                        pos -= 1
                    } else {
                        break
                    }
                } else {
                    break
                }
            }
            return len - pos
        }

        // Contiguous non-whitespace, non-word punctuation (e.g. "...", "!?")
        while (pos > 0) {
            val cp = Character.codePointBefore(before, pos)
            if (cp == '\n'.code ||
                cp == '\r'.code ||
                Character.isWhitespace(cp) ||
                isWordCodePoint(cp) ||
                isEmojiOrSymbol(cp) ||
                isEmojiClusterTrailingCodePoint(cp)
            ) {
                break
            }
            pos -= Character.charCount(cp)
        }
        return len - pos
    }
}

object InputShortcutHelper {
    private val AUTO_SPACE_PUNCT = setOf(',', '.', '!', '?', ';', ':')
    private const val DOUBLE_SPACE_WINDOW_MS = 320L

    fun canApplyDoubleSpacePeriod(
        beforeCursor: CharSequence,
        nowMs: Long,
        lastSpaceMs: Long,
        enabled: Boolean,
        isPasswordField: Boolean,
    ): Boolean {
        if (!enabled || isPasswordField) return false
        if (nowMs - lastSpaceMs !in 0 until DOUBLE_SPACE_WINDOW_MS) return false
        if (beforeCursor.length < 2 || !beforeCursor.endsWith(" ")) return false
        return beforeCursor[beforeCursor.length - 2].isLetterOrDigit()
    }

    fun shouldInsertAutoSpaceAfterPunctuation(
        ch: Char,
        textBeforeCursor: CharSequence,
        enabled: Boolean,
        isRestrictedField: Boolean,
        isChineseMode: Boolean,
    ): Boolean {
        if (!enabled || isRestrictedField || isChineseMode || ch !in AUTO_SPACE_PUNCT) return false
        if (textBeforeCursor.isEmpty()) return false
        val last = textBeforeCursor.last()
        if (last.isWhitespace() || last in AUTO_SPACE_PUNCT) return false
        if ((ch == '.' || ch == ',') && last.isDigit()) return false
        return true
    }

    fun shouldAutoReturnToAlphaAfterChar(
        ch: Char,
        isSymbolsLayer: Boolean,
        enabled: Boolean,
    ): Boolean {
        return enabled && isSymbolsLayer && ch == '\''
    }
}

object EnterKeyPolicy {
    // Matches Android EditorInfo constants directly so policy stays 100% pure-Kotlin JVM-testable.
    const val FLAG_NO_ENTER_ACTION = 0x40000000
    const val IME_MASK_ACTION = 0x000000FF
    const val ACTION_UNSPECIFIED = 0
    const val ACTION_NONE = 1
    const val ACTION_GO = 2
    const val ACTION_SEARCH = 3
    const val ACTION_SEND = 4
    const val ACTION_NEXT = 5
    const val ACTION_DONE = 6
    const val ACTION_PREVIOUS = 7

    data class EnterKeyVisualSpec(
        val primaryLabel: String,
        val restingUseGreen: Boolean,
        val showNewlineCornerHint: Boolean,
        val enableLongPressNewline: Boolean,
        val tapInsertsNewline: Boolean,
    )

    fun hasExecutableImeAction(imeOptions: Int): Boolean {
        if ((imeOptions and FLAG_NO_ENTER_ACTION) != 0) return false
        val action = imeOptions and IME_MASK_ACTION
        return action in ACTION_GO..ACTION_PREVIOUS
    }

    fun resolveHostActionLabel(imeOptions: Int): String {
        if (!hasExecutableImeAction(imeOptions)) return "↵"
        return when (imeOptions and IME_MASK_ACTION) {
            ACTION_SEND -> "Gửi"
            ACTION_SEARCH -> "Tìm"
            ACTION_DONE -> "Xong"
            ACTION_GO -> "Đi"
            ACTION_NEXT -> "Tiếp"
            ACTION_PREVIOUS -> "Trước"
            else -> "↵"
        }
    }

    fun resolveVisualSpec(
        imeOptions: Int,
        shiftState: ShiftState,
        activeInternalTarget: InternalInputTarget,
        liveSyncState: LiveSyncVisualState,
    ): EnterKeyVisualSpec {
        val (baseLabel, baseGreen) = if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            when (liveSyncState) {
                LiveSyncVisualState.TYPING_WAIT,
                LiveSyncVisualState.DIRTY_MANUAL,
                LiveSyncVisualState.ERROR,
                -> "Dịch" to false
                LiveSyncVisualState.SYNCED -> "Gửi" to true
                else -> resolveHostActionLabel(imeOptions) to false
            }
        } else {
            resolveHostActionLabel(imeOptions) to false
        }

        if (baseLabel == "↵" || shiftState != ShiftState.OFF) {
            return EnterKeyVisualSpec(
                primaryLabel = "↵",
                restingUseGreen = false,
                showNewlineCornerHint = false,
                enableLongPressNewline = false,
                tapInsertsNewline = true,
            )
        }

        return EnterKeyVisualSpec(
            primaryLabel = baseLabel,
            restingUseGreen = baseGreen,
            showNewlineCornerHint = true,
            enableLongPressNewline = true,
            tapInsertsNewline = false,
        )
    }
}
