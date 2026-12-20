package com.kbtr.aikeyboard.ime

import android.content.ClipDescription
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.kbtr.aikeyboard.MainActivity
import com.kbtr.aikeyboard.ai.AiCoordinator
import com.kbtr.aikeyboard.ai.OfflineLlamaEngine
import com.kbtr.aikeyboard.ai.SmartReplyOption
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.clipboard.ClipboardEntry
import com.kbtr.aikeyboard.clipboard.ClipboardEntryType
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryManager
import com.kbtr.aikeyboard.context.ChatContextBus
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.KeyboardThemeResolver
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.data.TypingLayoutMode
import com.kbtr.aikeyboard.pinyin.PinyinCandidate
import com.kbtr.aikeyboard.pinyin.PinyinComposer
import com.kbtr.aikeyboard.telex.TelexComposer
import com.kbtr.aikeyboard.telex.VietnameseTelexEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class KbtrInputMethodService : InputMethodService(), KeyboardActionListener {

    private lateinit var prefs: AppPreferences
    private lateinit var coordinator: AiCoordinator
    private lateinit var offlineEngine: OfflineLlamaEngine
    private lateinit var clipboardHistory: ClipboardHistoryManager
    private var keyboardView: KbtrKeyboardView? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var chatAiJob: Job? = null
    private var translateJob: Job? = null
    private var debounceJob: Job? = null
    private var clipboardPruneJob: Job? = null

    private val hostComposer = TelexComposer()
    private val pinyinComposer = PinyinComposer()
    private val draftBuffer = EditableTelexBuffer()
    private val replyIntentBuffer = EditableTelexBuffer()
    private val syncController = LiveTranslateSyncController()

    private var activeInternalTarget = InternalInputTarget.NONE
    private var lastNonClipboardPanel = AiPanelMode.NONE

    private var shiftState = ShiftState.OFF
    private var lastSpaceMs = 0L
    private var lastHostPatchMs = 0L
    private var lastPinyinComposingMs = 0L
    private var lastStartInputMs = 0L
    private var lastInternalBoxTapMs = 0L
    private var lastActivityHeartbeatMs = 0L
    private var isUpdatingHost = false
    private var lastHostComposingMs = 0L
    private var currentImeOptions = EditorInfo.IME_ACTION_UNSPECIFIED

    // Text-edit D-pad selection mode (works on host InputConnection and internal preview buffers)
    private var selectionModeActive = false
    private var internalSelectionAnchor = -1

    /**
     * Wraps every host InputConnection mutation so onUpdateSelection can tell its own echo
     * apart from a real user cursor jump (prevents Telex/English flicker and false resets).
     */
    private inline fun <T> withHostUpdate(block: () -> T): T {
        val previous = isUpdatingHost
        isUpdatingHost = true
        lastHostComposingMs = System.currentTimeMillis()
        try {
            return block()
        } finally {
            lastHostComposingMs = System.currentTimeMillis()
            isUpdatingHost = previous
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences.getInstance(this)
        coordinator = AiCoordinator.getInstance(this)
        offlineEngine = OfflineLlamaEngine.getInstance(this)
        clipboardHistory = ClipboardHistoryManager.getInstance(this)
        clipboardHistory.startMonitoring()
        coordinator.prewarmOfflineIfNeeded()

        serviceScope.launch {
            clipboardHistory.entries.collectLatest { list ->
                pushClipboardState(list)
            }
        }
        serviceScope.launch {
            combine(offlineEngine.loadState, offlineEngine.statusMessage) { state, msg ->
                state to msg
            }.collectLatest { (state, msg) ->
                keyboardView?.updateOfflineStatus(state, msg)
            }
        }
    }

    override fun onCreateInputView(): View {
        applyNavBarColor()
        val view = KbtrKeyboardView(this, this)
        keyboardView = view
        view.applySettings(prefs.settings.value)
        view.updateOfflineStatus(offlineEngine.loadState.value, offlineEngine.statusMessage.value)
        view.setImeAction(currentImeOptions)
        pushClipboardState(clipboardHistory.entries.value)

        serviceScope.launch {
            prefs.settings.collectLatest { settings ->
                if (settings.typingLayoutMode != TypingLayoutMode.CHINESE_PINYIN && !pinyinComposer.isEmpty) {
                    commitPinyinIfNonEmpty()
                }
                applyNavBarColor()
                keyboardView?.applySettings(settings)
                pushClipboardState(clipboardHistory.entries.value)
            }
        }
        return view
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyNavBarColor()
        clipboardHistory.refreshFromSystem()
        pushClipboardState(clipboardHistory.entries.value)
        clipboardPruneJob?.cancel()
        clipboardPruneJob = serviceScope.launch {
            while (isActive) {
                delay(30_000L)
                clipboardHistory.pruneExpired()
                pushClipboardState(clipboardHistory.entries.value)
            }
        }
    }

    override fun onWindowHidden() {
        clipboardPruneJob?.cancel()
        handleKeyboardHidden()
        super.onWindowHidden()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyNavBarColor()
        if (::prefs.isInitialized) {
            keyboardView?.applySettings(prefs.settings.value)
        }
        keyboardView?.onOrientationChanged()
    }

    private fun isSystemDarkMode(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    @Suppress("DEPRECATION")
    private fun applyNavBarColor() {
        val navColor = if (::prefs.isInitialized) {
            KeyboardThemeResolver.resolve(prefs.settings.value, isSystemDarkMode()).bgEndColor
        } else {
            Color.parseColor("#0F172A")
        }
        window?.window?.navigationBarColor = navColor
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastStartInputMs = System.currentTimeMillis()
        applyNavBarColor()
        hostComposer.reset()
        pinyinComposer.reset()
        selectionModeActive = false
        internalSelectionAnchor = -1
        keyboardView?.setSelectionModeActive(false)
        currentImeOptions = info?.imeOptions ?: EditorInfo.IME_ACTION_UNSPECIFIED
        clipboardHistory.refreshFromSystem()
        pushClipboardState(clipboardHistory.entries.value)
        keyboardView?.setPasswordFieldFocused(isPasswordField(info))
        keyboardView?.updatePinyinState("", emptyList())
        keyboardView?.applySettings(prefs.settings.value)
        keyboardView?.setImeAction(currentImeOptions)
        maybeAutoCapitalize()
        coordinator.prewarmOfflineIfNeeded()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        handleKeyboardHidden()
        super.onFinishInputView(finishingInput)
    }

    private fun handleKeyboardHidden() {
        commitHostComposing()
        commitPinyinIfNonEmpty()
        draftBuffer.finishComposing()
        replyIntentBuffer.finishComposing()
        debounceJob?.cancel()
        chatAiJob?.cancel()
        // Persist unsent Translate Box draft so reopening Translate restores it seamlessly
        if (::prefs.isInitialized) {
            prefs.setSavedTranslateDraft(draftBuffer.text)
        }
        // Reset panels & active internal focus back to normal keyboard state on hide
        activeInternalTarget = InternalInputTarget.NONE
        lastNonClipboardPanel = AiPanelMode.NONE
        selectionModeActive = false
        internalSelectionAnchor = -1
        keyboardView?.setSelectionModeActive(false)
        keyboardView?.updatePinyinState("", emptyList())
        keyboardView?.resetToDefaultKeyboard()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        val now = System.currentTimeMillis()

        // Detect external send (e.g. user tapped Zalo/Messenger's Send button directly)
        if (!isUpdatingHost &&
            now - lastHostPatchMs > 450L &&
            activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE &&
            syncController.lastSyncedTranslation.isNotEmpty()
        ) {
            val ic = currentInputConnection ?: return
            val before = ic.getTextBeforeCursor(10, 0)
            val after = ic.getTextAfterCursor(10, 0)
            if (before.isNullOrEmpty() && after.isNullOrEmpty()) {
                debounceJob?.cancel()
                translateJob?.cancel()
                coordinator.cancelOfflineGeneration()
                syncController.onExternalHostCleared()
                draftBuffer.clear()
                prefs.setSavedTranslateDraft("")
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Đã gửi tin nhắn!")
                return
            }
        }

        // Single-cursor focus clarity: if user taps directly in the host chat box while an internal
        // preview box is active, immediately transfer cursor/typing back to the host chat box!
        if (!isUpdatingHost &&
            activeInternalTarget != InternalInputTarget.NONE &&
            now - lastHostPatchMs > 450L &&
            now - lastStartInputMs > 350L &&
            now - lastInternalBoxTapMs > 350L &&
            (oldSelStart != newSelStart || oldSelEnd != newSelEnd)
        ) {
            commitPinyinIfNonEmpty()
            commitInternalComposing(activeInternalTarget, triggerSync = false)
            activeInternalTarget = InternalInputTarget.NONE
            keyboardView?.setActiveInternalTarget(InternalInputTarget.NONE)
            return
        }

        // Ignore transient selection echoes caused by our own composing/commit/delete calls
        val isTransientEcho = now - lastHostComposingMs < 180L &&
            newSelStart == newSelEnd &&
            !(newSelStart == 0 && oldSelStart > 1)

        // If user moved cursor outside the host composing region, reset host Telex / Pinyin buffers
        if (!isUpdatingHost && !isTransientEcho && activeInternalTarget == InternalInputTarget.NONE) {
            val hostJumped = (candidatesStart != -1 && newSelStart != candidatesEnd) ||
                newSelStart != newSelEnd ||
                (candidatesStart == -1 && abs(newSelStart - oldSelStart) > 1)
            if (!hostComposer.isEmpty && hostJumped) {
                hostComposer.reset()
            }
            val pinyinJumped = (candidatesStart != -1 && newSelStart != candidatesEnd) ||
                newSelStart != newSelEnd ||
                (candidatesStart == -1 && ((newSelStart == 0 && newSelEnd == 0 && oldSelStart > 0) ||
                    (now - lastPinyinComposingMs > 120L && abs(newSelStart - oldSelStart) > 1)))
            if (!pinyinComposer.isEmpty && pinyinJumped) {
                pinyinComposer.reset()
                keyboardView?.updatePinyinState("", emptyList())
            }
        }
    }

    override fun onDestroy() {
        clipboardPruneJob?.cancel()
        clipboardHistory.stopMonitoring()
        debounceJob?.cancel()
        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        chatAiJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---- Key handling ----

    private fun isPasswordField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    private fun isRestrictedAutoSpaceField(info: EditorInfo?): Boolean {
        if (info == null) return false
        if (isPasswordField(info)) return true
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            (cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_URI ||
                    variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                ))
    }

    private fun notifyTypingActivity() {
        val now = System.currentTimeMillis()
        if (now - lastActivityHeartbeatMs < 10_000L) return
        lastActivityHeartbeatMs = now
        coordinator.notifyUserActivity()
    }

    override fun onCharKey(ch: Char) {
        notifyTypingActivity()
        val settings = prefs.settings.value
        val isPwd = isPasswordField(currentInputEditorInfo)
        val isPinyinActive = settings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN &&
            (activeInternalTarget != InternalInputTarget.NONE || !isPwd)

        if (isPinyinActive) {
            if (shiftState != ShiftState.OFF && ch.isLetter()) {
                commitPinyinIfNonEmpty()
                val upper = ch.uppercaseChar()
                if (shiftState == ShiftState.ONCE) {
                    shiftState = ShiftState.OFF
                    keyboardView?.setShiftState(ShiftState.OFF)
                }
                if (activeInternalTarget != InternalInputTarget.NONE) {
                    handleInternalChar(activeInternalTarget, upper, telexEnabled = false)
                } else {
                    withHostUpdate { currentInputConnection?.commitText(upper.toString(), 1) }
                }
                return
            }

            val lower = ch.lowercaseChar()
            if (shiftState == ShiftState.OFF && (lower in 'a'..'z' || (ch == '\'' && !pinyinComposer.isEmpty))) {
                pinyinComposer.appendChar(lower)
                if (activeInternalTarget == InternalInputTarget.NONE) {
                    val ic = currentInputConnection
                    if (ic != null) {
                        lastPinyinComposingMs = System.currentTimeMillis()
                        withHostUpdate { ic.setComposingText(pinyinComposer.composingDisplay, 1) }
                    }
                }
                keyboardView?.updatePinyinState(pinyinComposer.composingDisplay, pinyinComposer.candidates)
                return
            }

            // Punctuation, digits, or apostrophe when composer is empty
            commitPinyinIfNonEmpty()
            if (shiftState == ShiftState.ONCE) {
                shiftState = ShiftState.OFF
                keyboardView?.setShiftState(ShiftState.OFF)
            }
            if (activeInternalTarget != InternalInputTarget.NONE) {
                handleInternalChar(activeInternalTarget, ch, telexEnabled = false)
            } else {
                withHostUpdate { currentInputConnection?.commitText(ch.toString(), 1) }
            }
            return
        }

        val outputChar = if (shiftState != ShiftState.OFF && ch.isLetter()) ch.uppercaseChar() else ch
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            keyboardView?.setShiftState(ShiftState.OFF)
        }

        if (activeInternalTarget != InternalInputTarget.NONE) {
            handleInternalChar(activeInternalTarget, outputChar, settings.telexEnabled)
            return
        }

        val ic = currentInputConnection ?: return
        if (outputChar.isLetter()) {
            // Re-attach the previous word in the host box so user can fix/add Vietnamese tones
            // even after pressing space or tapping back to an earlier word!
            if (settings.telexEnabled && hostComposer.isEmpty && !isPwd) {
                val after = ic.getTextAfterCursor(1, 0)
                val atWordEnd = after.isNullOrEmpty() || !after[0].isLetter()
                if (atWordEnd) {
                    val before = ic.getTextBeforeCursor(24, 0)?.toString().orEmpty()
                    var wordStart = before.length
                    while (wordStart > 0 && before[wordStart - 1].isLetter() && before.length - wordStart < 15) {
                        wordStart--
                    }
                    val precededByDigit = wordStart > 0 && before[wordStart - 1].isDigit()
                    if (wordStart < before.length && !precededByDigit) {
                        val prevWord = before.substring(wordStart)
                        // Only re-attach when Vietnamese Telex can actually change the word, so plain
                        // English words don't flicker via deleteSurroundingText + setComposingText.
                        if (VietnameseTelexEngine.shouldReattachExistingWord(prevWord, outputChar)) {
                            withHostUpdate {
                                ic.beginBatchEdit()
                                ic.finishComposingText()
                                ic.deleteSurroundingText(prevWord.length, 0)
                                hostComposer.attachExistingWord(prevWord)
                                val composed = hostComposer.appendChar(outputChar, true)
                                ic.setComposingText(composed, 1)
                                ic.endBatchEdit()
                            }
                            return
                        }
                    }
                }
            }
            val composed = hostComposer.appendChar(outputChar, settings.telexEnabled)
            withHostUpdate { ic.setComposingText(composed, 1) }
        } else {
            commitHostComposing()
            val before = ic.getTextBeforeCursor(4, 0)?.toString().orEmpty()
            val insertAutoSpace = InputShortcutHelper.shouldInsertAutoSpaceAfterPunctuation(
                ch = outputChar,
                textBeforeCursor = before,
                enabled = settings.autoSpaceAfterPunctuation,
                isRestrictedField = isRestrictedAutoSpaceField(currentInputEditorInfo),
                isChineseMode = false,
            )
            withHostUpdate { ic.commitText(if (insertAutoSpace) "$outputChar " else outputChar.toString(), 1) }
            if (outputChar == '.' || outputChar == '!' || outputChar == '?') {
                maybeAutoCapitalize()
            }
        }
    }

    override fun onTextInsert(text: String) {
        notifyTypingActivity()
        commitPinyinIfNonEmpty()
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.insertText(text)
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
            return
        }
        if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) {
            replyIntentBuffer.insertText(text)
            syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            return
        }
        commitHostComposing()
        withHostUpdate { currentInputConnection?.commitText(text, 1) }
    }

    override fun onBackspace() {
        notifyTypingActivity()
        if (!pinyinComposer.isEmpty) {
            pinyinComposer.backspace()
            if (activeInternalTarget == InternalInputTarget.NONE) {
                val ic = currentInputConnection
                if (ic != null) {
                    lastPinyinComposingMs = System.currentTimeMillis()
                    withHostUpdate {
                        if (pinyinComposer.isEmpty) {
                            ic.setComposingText("", 1)
                            ic.finishComposingText()
                        } else {
                            ic.setComposingText(pinyinComposer.composingDisplay, 1)
                        }
                    }
                }
            }
            keyboardView?.updatePinyinState(pinyinComposer.composingDisplay, pinyinComposer.candidates)
            return
        }

        val telex = prefs.settings.value.telexEnabled
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.backspace(telex)
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
            return
        }
        if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) {
            replyIntentBuffer.backspace(telex)
            syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            return
        }

        val ic = currentInputConnection ?: return
        if (!hostComposer.isEmpty) {
            val updated = hostComposer.backspace(telex)
            withHostUpdate {
                if (updated == null) {
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                } else {
                    ic.setComposingText(updated, 1)
                }
            }
            return
        }
        withHostUpdate {
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                ic.deleteSurroundingText(1, 0)
            }
        }
        maybeAutoCapitalize()
    }

    override fun onDeleteWord() {
        notifyTypingActivity()
        if (!pinyinComposer.isEmpty) {
            pinyinComposer.reset()
            if (activeInternalTarget == InternalInputTarget.NONE) {
                val ic = currentInputConnection
                if (ic != null) {
                    withHostUpdate {
                        ic.setComposingText("", 1)
                        ic.finishComposingText()
                    }
                }
            }
            keyboardView?.updatePinyinState("", emptyList())
            return
        }
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.deletePreviousWord()
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
            return
        }
        if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) {
            replyIntentBuffer.deletePreviousWord()
            syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            return
        }

        val ic = currentInputConnection ?: return
        if (!hostComposer.isEmpty) {
            hostComposer.reset()
            withHostUpdate {
                ic.setComposingText("", 1)
                ic.finishComposingText()
            }
            return
        }
        withHostUpdate {
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                val before = ic.getTextBeforeCursor(64, 0) ?: ""
                val count = WordDeletionHelper.countCharsToDeletePreviousWord(before)
                if (count > 0) {
                    ic.deleteSurroundingText(count, 0)
                }
            }
        }
        maybeAutoCapitalize()
    }

    override fun onSelectPinyinCandidate(candidate: PinyinCandidate) {
        val hanzi = pinyinComposer.selectCandidate(candidate)
        if (activeInternalTarget != InternalInputTarget.NONE) {
            val buffer = if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) draftBuffer else replyIntentBuffer
            buffer.insertText(hanzi)
            syncInternalDisplay(activeInternalTarget)
            if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
                onDraftSourceMutated()
            }
        } else {
            val ic = currentInputConnection
            if (ic != null) {
                lastPinyinComposingMs = System.currentTimeMillis()
                withHostUpdate {
                    ic.beginBatchEdit()
                    ic.commitText(hanzi, 1)
                    if (!pinyinComposer.isEmpty) {
                        ic.setComposingText(pinyinComposer.composingDisplay, 1)
                    } else {
                        ic.finishComposingText()
                    }
                    ic.endBatchEdit()
                }
            }
        }
        keyboardView?.updatePinyinState(pinyinComposer.composingDisplay, pinyinComposer.candidates)
    }

    override fun onSpace() {
        notifyTypingActivity()
        if (!pinyinComposer.isEmpty) {
            val committed = pinyinComposer.commitTopOrRaw()
            if (!committed.isNullOrEmpty()) {
                if (activeInternalTarget != InternalInputTarget.NONE) {
                    val buffer = if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) draftBuffer else replyIntentBuffer
                    buffer.insertText(committed)
                    syncInternalDisplay(activeInternalTarget)
                    if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
                        onDraftSourceMutated()
                    }
                } else {
                    val ic = currentInputConnection
                    if (ic != null) {
                        lastPinyinComposingMs = System.currentTimeMillis()
                        withHostUpdate {
                            ic.beginBatchEdit()
                            ic.commitText(committed, 1)
                            if (!pinyinComposer.isEmpty) {
                                ic.setComposingText(pinyinComposer.composingDisplay, 1)
                            } else {
                                ic.finishComposingText()
                            }
                            ic.endBatchEdit()
                        }
                    }
                }
            }
            keyboardView?.updatePinyinState(pinyinComposer.composingDisplay, pinyinComposer.candidates)
            return
        }

        val now = System.currentTimeMillis()
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.insertChar(' ', telexEnabled = false)
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
            return
        }
        if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) {
            replyIntentBuffer.insertChar(' ', telexEnabled = false)
            syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            return
        }

        val ic = currentInputConnection ?: return
        val wasEmptyComposer = hostComposer.isEmpty
        commitHostComposing()
        val settings = prefs.settings.value
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (wasEmptyComposer &&
            InputShortcutHelper.canApplyDoubleSpacePeriod(
                beforeCursor = before,
                nowMs = now,
                lastSpaceMs = lastSpaceMs,
                enabled = settings.doubleSpacePeriod,
                isPasswordField = isPasswordField(currentInputEditorInfo),
            )
        ) {
            withHostUpdate {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
            }
            lastSpaceMs = 0L
            maybeAutoCapitalize()
            return
        }
        withHostUpdate { ic.commitText(" ", 1) }
        lastSpaceMs = now
    }

    override fun onEnter() {
        notifyTypingActivity()
        if (!pinyinComposer.isEmpty) {
            val raw = pinyinComposer.commitRawAndClear()
            if (raw.isNotEmpty()) {
                commitTextToActiveTarget(raw, finishHostComposing = true)
            }
            keyboardView?.updatePinyinState("", emptyList())
            return
        }
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.finishComposing()
            when (syncController.onEnterPressed()) {
                LiveTranslateSyncController.EnterDecision.TRANSLATE_NOW -> {
                    debounceJob?.cancel()
                    executeLiveTranslateNow()
                }
                LiveTranslateSyncController.EnterDecision.CLEAR_BOX_AND_SEND_HOST -> {
                    debounceJob?.cancel()
                    translateJob?.cancel()
                    coordinator.cancelOfflineGeneration()
                    draftBuffer.clear()
                    prefs.setSavedTranslateDraft("")
                    syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                    keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Đã gửi!")
                    performHostEnterOrSend()
                }
                LiveTranslateSyncController.EnterDecision.NORMAL_HOST_ENTER -> {
                    performHostEnterOrSend()
                }
            }
            return
        }
        if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) {
            onGenerateSmartReplies()
            return
        }
        performHostEnterOrSend()
    }

    private fun performHostEnterOrSend() {
        commitHostComposing()
        val ic = currentInputConnection ?: return
        val action = currentImeOptions and EditorInfo.IME_MASK_ACTION
        withHostUpdate {
            if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(action)
            } else {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        }
    }

    override fun onSwitchIme() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    override fun onToggleTelex() {
        commitHostComposing()
        commitPinyinIfNonEmpty()
        commitInternalComposing(InternalInputTarget.DRAFT_TRANSLATE, triggerSync = false)
        commitInternalComposing(InternalInputTarget.REPLY_INTENT, triggerSync = false)
        prefs.setTelexEnabled(!prefs.settings.value.telexEnabled)
    }

    override fun onCycleTypingLayout() {
        commitHostComposing()
        commitPinyinIfNonEmpty()
        commitInternalComposing(InternalInputTarget.DRAFT_TRANSLATE, triggerSync = false)
        commitInternalComposing(InternalInputTarget.REPLY_INTENT, triggerSync = false)
        prefs.cycleTypingLayoutMode()
        if (prefs.settings.value.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN) {
            if (shiftState == ShiftState.ONCE) {
                shiftState = ShiftState.OFF
                keyboardView?.setShiftState(ShiftState.OFF)
            }
        } else {
            maybeAutoCapitalize()
        }
    }

    override fun onSetOneHandedMode(mode: OneHandedMode) {
        prefs.setOneHandedMode(mode)
    }

    // ---- Customizable quick toolbar, resize & theme quick callbacks ----

    override fun onSetPinnedToolbarTools(tools: List<ToolbarToolId>) {
        prefs.setPinnedToolbarTools(tools)
    }

    override fun onResetPinnedToolbarTools() {
        prefs.resetPinnedToolbarTools()
    }

    override fun onSetKeyboardHeightPercent(percent: Int) {
        prefs.setKeyboardHeightPercent(percent)
    }

    override fun onSetKeyboardBottomLiftDp(dp: Int) {
        prefs.setKeyboardBottomLiftDp(dp)
    }

    override fun onApplyThemePresetId(presetId: String) {
        if (presetId == KeyboardThemePresets.AUTO_SYSTEM_ID) {
            prefs.applyAutoSystemTheme()
            return
        }
        val builtIn = KeyboardThemePresets.findById(presetId)
        if (builtIn != null) {
            prefs.applyThemePreset(builtIn)
            return
        }
        prefs.settings.value.customThemes.firstOrNull { it.id == presetId }?.let { prefs.applyCustomTheme(it) }
    }

    // ---- Gboard-style text editing D-pad (host InputConnection + internal preview buffers) ----

    override fun onTextEditAction(action: TextEditAction) {
        notifyTypingActivity()
        commitPinyinIfNonEmpty()
        when (activeInternalTarget) {
            InternalInputTarget.DRAFT_TRANSLATE -> handleInternalTextEdit(draftBuffer, InternalInputTarget.DRAFT_TRANSLATE, action)
            InternalInputTarget.REPLY_INTENT -> handleInternalTextEdit(replyIntentBuffer, InternalInputTarget.REPLY_INTENT, action)
            InternalInputTarget.NONE -> handleHostTextEdit(action)
        }
        keyboardView?.setSelectionModeActive(selectionModeActive)
    }

    private fun internalSelectionRange(buffer: EditableTelexBuffer): Pair<Int, Int>? {
        if (!selectionModeActive || internalSelectionAnchor < 0) return null
        val anchor = internalSelectionAnchor.coerceIn(0, buffer.text.length)
        val cursor = buffer.cursor
        if (anchor == cursor) return null
        return minOf(anchor, cursor) to maxOf(anchor, cursor)
    }

    private fun deleteInternalRange(buffer: EditableTelexBuffer, start: Int, end: Int) {
        buffer.setCursor(end)
        while (buffer.cursor > start) {
            buffer.backspace(false)
        }
    }

    private fun verticalCursorTarget(text: String, cursor: Int, up: Boolean): Int {
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val col = cursor - lineStart
        if (up) {
            if (lineStart == 0) return 0
            val prevEnd = lineStart - 1
            val prevStart = text.lastIndexOf('\n', prevEnd - 1) + 1
            return prevStart + minOf(col, prevEnd - prevStart)
        }
        val lineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
        if (lineEnd >= text.length) return text.length
        val nextStart = lineEnd + 1
        val nextEnd = text.indexOf('\n', nextStart).let { if (it < 0) text.length else it }
        return nextStart + minOf(col, nextEnd - nextStart)
    }

    private fun handleInternalTextEdit(
        buffer: EditableTelexBuffer,
        target: InternalInputTarget,
        action: TextEditAction,
    ) {
        buffer.finishComposing()
        val text = buffer.text
        val telex = prefs.settings.value.telexEnabled
        var mutated = false

        fun moveTo(newPos: Int) {
            if (selectionModeActive && internalSelectionAnchor < 0) {
                internalSelectionAnchor = buffer.cursor
            }
            if (!selectionModeActive) internalSelectionAnchor = -1
            buffer.setCursor(newPos)
        }

        when (action) {
            TextEditAction.MOVE_LEFT -> moveTo(buffer.cursor - 1)
            TextEditAction.MOVE_RIGHT -> moveTo(buffer.cursor + 1)
            TextEditAction.MOVE_UP -> moveTo(verticalCursorTarget(text, buffer.cursor, up = true))
            TextEditAction.MOVE_DOWN -> moveTo(verticalCursorTarget(text, buffer.cursor, up = false))
            TextEditAction.MOVE_LINE_START -> moveTo(text.lastIndexOf('\n', buffer.cursor - 1) + 1)
            TextEditAction.MOVE_LINE_END -> {
                moveTo(text.indexOf('\n', buffer.cursor).let { if (it < 0) text.length else it })
            }
            TextEditAction.TOGGLE_SELECTION -> {
                selectionModeActive = !selectionModeActive
                internalSelectionAnchor = if (selectionModeActive) buffer.cursor else -1
            }
            TextEditAction.SELECT_ALL -> {
                selectionModeActive = true
                internalSelectionAnchor = 0
                buffer.setCursor(text.length)
            }
            TextEditAction.COPY -> {
                val range = internalSelectionRange(buffer)
                val chunk = if (range != null) text.substring(range.first, range.second) else text
                if (chunk.isNotEmpty()) clipboardHistory.copyTextToSystemClipboard(chunk)
            }
            TextEditAction.CUT -> {
                val range = internalSelectionRange(buffer)
                if (range != null) {
                    clipboardHistory.copyTextToSystemClipboard(text.substring(range.first, range.second))
                    deleteInternalRange(buffer, range.first, range.second)
                    mutated = true
                }
                selectionModeActive = false
                internalSelectionAnchor = -1
            }
            TextEditAction.PASTE -> {
                val clip = clipboardHistory.getLatestTextClip()
                if (!clip.isNullOrEmpty()) {
                    internalSelectionRange(buffer)?.let { deleteInternalRange(buffer, it.first, it.second) }
                    buffer.insertText(clip)
                    mutated = true
                }
                selectionModeActive = false
                internalSelectionAnchor = -1
            }
            TextEditAction.BACKSPACE -> {
                val range = internalSelectionRange(buffer)
                if (range != null) {
                    deleteInternalRange(buffer, range.first, range.second)
                } else {
                    buffer.backspace(telex)
                }
                selectionModeActive = false
                internalSelectionAnchor = -1
                mutated = true
            }
        }
        syncInternalDisplay(target)
        if (mutated && target == InternalInputTarget.DRAFT_TRANSLATE) {
            onDraftSourceMutated()
        }
    }

    private fun sendHostNavKey(ic: InputConnection, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val shifted = selectionModeActive
        val meta = if (shifted) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        withHostUpdate {
            if (shifted) {
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, KeyEvent.META_SHIFT_ON))
            }
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
            if (shifted) {
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
            }
        }
    }

    private fun handleHostTextEdit(action: TextEditAction) {
        commitHostComposing()
        val ic = currentInputConnection ?: return
        when (action) {
            TextEditAction.MOVE_LEFT -> sendHostNavKey(ic, KeyEvent.KEYCODE_DPAD_LEFT)
            TextEditAction.MOVE_RIGHT -> sendHostNavKey(ic, KeyEvent.KEYCODE_DPAD_RIGHT)
            TextEditAction.MOVE_UP -> sendHostNavKey(ic, KeyEvent.KEYCODE_DPAD_UP)
            TextEditAction.MOVE_DOWN -> sendHostNavKey(ic, KeyEvent.KEYCODE_DPAD_DOWN)
            TextEditAction.MOVE_LINE_START -> sendHostNavKey(ic, KeyEvent.KEYCODE_MOVE_HOME)
            TextEditAction.MOVE_LINE_END -> sendHostNavKey(ic, KeyEvent.KEYCODE_MOVE_END)
            TextEditAction.TOGGLE_SELECTION -> selectionModeActive = !selectionModeActive
            TextEditAction.SELECT_ALL -> {
                withHostUpdate { ic.performContextMenuAction(android.R.id.selectAll) }
                selectionModeActive = false
            }
            TextEditAction.COPY -> {
                val sel = ic.getSelectedText(0)?.toString().orEmpty()
                if (sel.isNotEmpty()) {
                    clipboardHistory.copyTextToSystemClipboard(sel)
                } else {
                    ic.performContextMenuAction(android.R.id.copy)
                }
                selectionModeActive = false
            }
            TextEditAction.CUT -> {
                val sel = ic.getSelectedText(0)?.toString().orEmpty()
                if (sel.isNotEmpty()) {
                    clipboardHistory.copyTextToSystemClipboard(sel)
                    withHostUpdate { ic.commitText("", 1) }
                } else {
                    withHostUpdate { ic.performContextMenuAction(android.R.id.cut) }
                }
                selectionModeActive = false
            }
            TextEditAction.PASTE -> {
                val handled = withHostUpdate { ic.performContextMenuAction(android.R.id.paste) }
                if (!handled) {
                    val clip = clipboardHistory.getLatestTextClip()
                    if (!clip.isNullOrEmpty()) {
                        withHostUpdate { ic.commitText(clip, 1) }
                    }
                }
                selectionModeActive = false
            }
            TextEditAction.BACKSPACE -> {
                selectionModeActive = false
                onBackspace()
            }
        }
    }

    override fun onSetEngineMode(mode: EngineMode) {
        prefs.setEngineMode(mode)
        if (draftBuffer.text.isNotBlank()) {
            onDraftSourceMutated()
        } else {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Chế độ AI: ${mode.labelVi}")
        }
    }

    override fun onToggleNumberRow() {
        prefs.setShowNumberRow(!prefs.settings.value.showNumberRow)
    }

    override fun onToggleOfflineAutoTranslate() {
        prefs.setOfflineAutoTranslate(!prefs.settings.value.offlineAutoTranslate)
        if (draftBuffer.text.isNotBlank()) {
            onDraftSourceMutated()
        }
    }

    override fun onShiftStateChanged(state: ShiftState) {
        shiftState = state
    }

    override fun onOpenSettings() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    override fun onOpenAppInfoForRestrictedSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    override fun onOpenAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    override fun onCycleEngineMode() {
        val next = when (prefs.settings.value.engineMode) {
            EngineMode.HYBRID -> EngineMode.ONLINE
            EngineMode.ONLINE -> EngineMode.OFFLINE
            EngineMode.OFFLINE -> EngineMode.HYBRID
        }
        prefs.setEngineMode(next)
        if (draftBuffer.text.isNotBlank()) {
            onDraftSourceMutated()
        } else {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Chế độ AI: ${next.labelVi}")
        }
    }

    override fun onAiPanelChanged(mode: AiPanelMode) {
        if (mode != AiPanelMode.CLIPBOARD &&
            mode != AiPanelMode.LANGUAGE_PICKER &&
            mode != AiPanelMode.QUICK_MENU &&
            mode != AiPanelMode.TEXT_EDIT &&
            mode != AiPanelMode.RESIZE &&
            mode != AiPanelMode.THEME_QUICK
        ) {
            lastNonClipboardPanel = mode
        }
        chatAiJob?.cancel()
        when (mode) {
            AiPanelMode.TRANSLATE_LIVE -> {
                // If user sent the translated message while keyboard was hidden, clear saved draft now
                val ic = currentInputConnection
                if (syncController.lastSyncedTranslation.isNotEmpty() && ic != null) {
                    val before = ic.getTextBeforeCursor(10, 0)
                    val after = ic.getTextAfterCursor(10, 0)
                    if (before.isNullOrEmpty() && after.isNullOrEmpty()) {
                        syncController.onExternalHostCleared()
                        draftBuffer.clear()
                        prefs.setSavedTranslateDraft("")
                    }
                } else if (draftBuffer.isEmpty) {
                    val saved = prefs.settings.value.savedTranslateDraft
                    if (saved.isNotEmpty()) {
                        draftBuffer.insertText(saved)
                        syncController.onSourceTextChanged(saved, autoSyncEnabled = false)
                    }
                }
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                when {
                    syncController.isSynced -> keyboardView?.setLiveSyncStatus(LiveSyncVisualState.SYNCED)
                    currentFullDraft().isNotBlank() && !isAutoSyncEnabled() -> keyboardView?.setLiveSyncStatus(LiveSyncVisualState.DIRTY_MANUAL)
                    else -> keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE)
                }
            }
            AiPanelMode.CHAT_ASSISTANT -> {
                onChatSubTabChanged(ChatSubTab.READ)
            }
            AiPanelMode.CLIPBOARD -> {
                clipboardHistory.refreshFromSystem()
                pushClipboardState(clipboardHistory.entries.value)
            }
            AiPanelMode.TEXT_EDIT -> {
                // Text edit panel always targets the host field; reset any stale selection state
                selectionModeActive = false
                internalSelectionAnchor = -1
                keyboardView?.setSelectionModeActive(false)
            }
            AiPanelMode.QUICK_MENU,
            AiPanelMode.LANGUAGE_PICKER,
            AiPanelMode.RESIZE,
            AiPanelMode.THEME_QUICK,
            AiPanelMode.NONE,
            -> Unit
        }
    }

    override fun onInternalCursorChanged(target: InternalInputTarget, position: Int) {
        when (target) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftBuffer.setCursor(position)
                syncInternalDisplay(target)
            }
            InternalInputTarget.REPLY_INTENT -> {
                replyIntentBuffer.setCursor(position)
                syncInternalDisplay(target)
            }
            InternalInputTarget.NONE -> Unit
        }
    }

    override fun onMoveCursorBy(delta: Int) {
        when (activeInternalTarget) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftBuffer.moveCursorBy(delta)
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            }
            InternalInputTarget.REPLY_INTENT -> {
                replyIntentBuffer.moveCursorBy(delta)
                syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            }
            InternalInputTarget.NONE -> {
                commitHostComposing()
                val ic = currentInputConnection ?: return
                val keyCode = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                withHostUpdate {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                }
            }
        }
    }

    override fun onCopyDraft() {
        draftBuffer.finishComposing()
        val text = draftBuffer.text
        if (text.isEmpty()) {
            keyboardView?.setLiveSyncStatus(liveSyncStateFromCurrent(), "Chưa có chữ để sao chép")
            return
        }
        clipboardHistory.copyTextToSystemClipboard(text)
        keyboardView?.setLiveSyncStatus(liveSyncStateFromCurrent(), "Đã sao chép nội dung hộp dịch!")
    }

    override fun onPasteToDraft() {
        val clipText = clipboardHistory.getLatestTextClip()
        if (clipText.isNullOrBlank()) {
            keyboardView?.setLiveSyncStatus(
                liveSyncStateFromCurrent(),
                "Hộp dịch chỉ dán được chữ (chưa có chữ trong bộ nhớ tạm)",
            )
            return
        }
        draftBuffer.insertText(clipText)
        syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
        onDraftSourceMutated()
    }

    override fun onClipboardPanelOpened() {
        clipboardHistory.refreshFromSystem()
        pushClipboardState(clipboardHistory.entries.value)
    }

    override fun onPasteClipboardEntry(entry: ClipboardEntry) {
        when (entry.type) {
            ClipboardEntryType.TEXT -> {
                val txt = entry.text.orEmpty()
                if (txt.isEmpty()) return
                if (lastNonClipboardPanel == AiPanelMode.TRANSLATE_LIVE) {
                    draftBuffer.insertText(txt)
                    keyboardView?.setPanelMode(AiPanelMode.TRANSLATE_LIVE)
                    syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                    onDraftSourceMutated()
                } else {
                    commitHostComposing()
                    withHostUpdate { currentInputConnection?.commitText(txt, 1) }
                }
            }
            ClipboardEntryType.IMAGE -> {
                if (lastNonClipboardPanel == AiPanelMode.TRANSLATE_LIVE) {
                    Toast.makeText(
                        this,
                        "Hộp dịch chỉ dán được chữ — đóng Dịch AI để dán ảnh vào ô chat",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return
                }
                commitImageToHost(entry)
            }
        }
    }

    private fun commitImageToHost(entry: ClipboardEntry) {
        val ic = currentInputConnection ?: return
        val editorInfo = currentInputEditorInfo ?: return
        val uri = clipboardHistory.getShareableUri(entry) ?: run {
            Toast.makeText(this, "Ảnh đã hết hạn hoặc bị xóa", Toast.LENGTH_SHORT).show()
            return
        }
        val contentInfo = InputContentInfoCompat(
            uri,
            ClipDescription(entry.sourceLabel.ifBlank { "Image" }, arrayOf(entry.mimeType)),
            null,
        )
        val ok = runCatching {
            InputConnectionCompat.commitContent(
                ic,
                editorInfo,
                contentInfo,
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null,
            )
        }.getOrDefault(false)
        if (!ok) {
            Toast.makeText(this, "Ô nhập hiện tại không hỗ trợ dán ảnh trực tiếp", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDeleteClipboardEntry(id: String) {
        clipboardHistory.deleteEntry(id)
    }

    override fun onClearClipboard() {
        clipboardHistory.clearAll()
    }

    override fun onToggleClipboardEnabled() {
        val next = !prefs.settings.value.clipboardEnabled
        prefs.setClipboardEnabled(next)
        if (!next) {
            clipboardHistory.clearAll()
        } else {
            clipboardHistory.refreshFromSystem()
        }
        pushClipboardState(clipboardHistory.entries.value)
    }

    override fun onRequestMediaPermission() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MainActivity.EXTRA_REQUEST_MEDIA_IMAGES, true)
        }
        startActivity(intent)
    }

    override fun onEmojiUsed(emoji: String) {
        prefs.recordRecentEmoji(emoji)
    }

    private fun pushClipboardState(list: List<ClipboardEntry>) {
        keyboardView?.updateClipboardEntries(
            entries = list,
            enabled = prefs.settings.value.clipboardEnabled,
            hasMediaPermission = clipboardHistory.hasMediaImagesPermission(),
        )
    }

    private fun liveSyncStateFromCurrent(): LiveSyncVisualState {
        return when {
            syncController.isSynced -> LiveSyncVisualState.SYNCED
            draftBuffer.text.isNotBlank() && !isAutoSyncEnabled() -> LiveSyncVisualState.DIRTY_MANUAL
            else -> LiveSyncVisualState.IDLE
        }
    }

    override fun onChatSubTabChanged(tab: ChatSubTab) {
        chatAiJob?.cancel()
        when (tab) {
            ChatSubTab.READ -> onRescanChat()
            ChatSubTab.REPLIES -> {
                val accessible = ChatContextBus.isAccessibilityActive.value
                val snap = ChatContextBus.requestImmediateCapture()
                if (snap != null && snap.messages.isNotEmpty()) {
                    onGenerateSmartReplies()
                } else {
                    keyboardView?.showSmartReplies(
                        replies = emptyList(),
                        metaLabel = "",
                        accessibilityEnabled = accessible,
                        errorMsg = if (accessible) "Mở 1 đoạn chat hoặc gõ ý ngắn rồi bấm \"Tạo 3 câu\"." else null,
                    )
                }
            }
        }
    }

    override fun onInternalBoxFocused(target: InternalInputTarget) {
        if (target != InternalInputTarget.NONE) {
            lastInternalBoxTapMs = System.currentTimeMillis()
        }
        if (target != activeInternalTarget) {
            commitPinyinIfNonEmpty()
            commitHostComposing()
            commitInternalComposing(activeInternalTarget, triggerSync = false)
            activeInternalTarget = target
            if (selectionModeActive) {
                selectionModeActive = false
                internalSelectionAnchor = -1
                keyboardView?.setSelectionModeActive(false)
            }
            keyboardView?.setActiveInternalTarget(target)
        }
    }

    override fun onClearInternalInput(target: InternalInputTarget) {
        when (target) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                debounceJob?.cancel()
                translateJob?.cancel()
                coordinator.cancelOfflineGeneration()
                draftBuffer.clear()
                prefs.setSavedTranslateDraft("")
                val patch = syncController.onClearAll()
                if (patch != null) {
                    applyHostPatch(patch)
                }
                syncInternalDisplay(target)
                keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "")
            }
            InternalInputTarget.REPLY_INTENT -> {
                replyIntentBuffer.clear()
                syncInternalDisplay(target)
            }
            InternalInputTarget.NONE -> Unit
        }
    }

    override fun onSelectTargetLanguage(code: String, customName: String?) {
        prefs.setTargetLanguage(code)
        if (customName != null) prefs.setCustomLanguage(customName)
        triggerConfigChangeRetranslate()
    }

    override fun onSelectTone(tone: TranslationTone) {
        prefs.setTone(tone)
        triggerConfigChangeRetranslate()
    }

    private fun triggerConfigChangeRetranslate() {
        val action = syncController.markConfigChanged(isAutoSyncEnabled())
        debounceJob?.cancel()
        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        if (action == LiveTranslateSyncController.SyncActionType.SCHEDULE_DEBOUNCE) {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.TYPING_WAIT, "Đang dịch lại...")
            debounceJob = serviceScope.launch {
                delay(250L)
                executeLiveTranslateNow()
            }
        } else if (action == LiveTranslateSyncController.SyncActionType.MARK_DIRTY_MANUAL) {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.DIRTY_MANUAL, "Đã đổi tùy chọn • bấm Enter để dịch lại")
        }
    }

    // ---- Gboard-style Live AI Translate sync ----

    private fun isAutoSyncEnabled(): Boolean {
        val s = prefs.settings.value
        return ToolbarAndCommaPolicy.isAutoSyncEnabled(
            engineMode = s.engineMode,
            hasOnlineApiKey = s.hasOnlineApiKey(),
            offlineAutoTranslate = s.offlineAutoTranslate,
            hasOfflineModel = s.hasOfflineModel(),
        )
    }

    private fun currentFullDraft(): String {
        return draftBuffer.text
    }

    private fun onDraftSourceMutated() {
        val full = currentFullDraft()
        val autoSync = isAutoSyncEnabled()
        val (action, patch) = syncController.onSourceTextChanged(full, autoSync)

        if (patch != null) {
            applyHostPatch(patch)
        }

        debounceJob?.cancel()
        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        when (action) {
            LiveTranslateSyncController.SyncActionType.NONE -> {
                if (full.trim().isEmpty()) {
                    keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "")
                } else if (syncController.isSynced) {
                    keyboardView?.setLiveSyncStatus(LiveSyncVisualState.SYNCED)
                }
            }
            LiveTranslateSyncController.SyncActionType.CLEAR_HOST_IMMEDIATELY -> {
                keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Đã xóa đồng bộ trên ô chat")
            }
            LiveTranslateSyncController.SyncActionType.SCHEDULE_DEBOUNCE -> {
                val s = prefs.settings.value
                val debounceMs = ToolbarAndCommaPolicy.autoSyncDebounceMs(
                    engineMode = s.engineMode,
                    hasOnlineApiKey = s.hasOnlineApiKey(),
                )
                keyboardView?.setLiveSyncStatus(LiveSyncVisualState.TYPING_WAIT, "Sẽ tự dịch lên ô chat...")
                debounceJob = serviceScope.launch {
                    delay(debounceMs)
                    executeLiveTranslateNow()
                }
            }
            LiveTranslateSyncController.SyncActionType.MARK_DIRTY_MANUAL -> {
                keyboardView?.setLiveSyncStatus(
                    LiveSyncVisualState.DIRTY_MANUAL,
                    "Offline: bấm Enter để dịch",
                )
            }
        }
    }

    override fun onTriggerLiveTranslateNow() {
        commitInternalComposing(InternalInputTarget.DRAFT_TRANSLATE, triggerSync = false)
        debounceJob?.cancel()
        executeLiveTranslateNow()
    }

    private fun executeLiveTranslateNow() {
        val req = syncController.beginTranslationRequest() ?: run {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "Hãy gõ nội dung cần dịch")
            return
        }
        val (seq, sourceToTranslate) = req
        val contextMsgs = ChatContextBus.requestImmediateCapture()?.messages.orEmpty()

        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        translateJob = serviceScope.launch {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.SYNCING, "Đang dịch & đồng bộ...")
            val res = coordinator.translateOutgoing(sourceToTranslate, contextMsgs) { partial ->
                serviceScope.launch(Dispatchers.Main) {
                    val partialPatch = syncController.onPartialTranslation(seq, sourceToTranslate, partial)
                    if (partialPatch != null) {
                        applyHostPatch(partialPatch)
                        keyboardView?.setLiveSyncStatus(
                            LiveSyncVisualState.SYNCING,
                            "Đang dịch: $partial",
                        )
                    }
                }
            }
            res.onSuccess { ai ->
                val patch = syncController.onTranslationSucceeded(seq, sourceToTranslate, ai.text)
                if (patch != null) {
                    applyHostPatch(patch)
                    keyboardView?.setLiveSyncStatus(
                        LiveSyncVisualState.SYNCED,
                        "Đã đồng bộ (${ai.latencyMs}ms) • bấm Gửi để gửi",
                    )
                }
            }.onFailure { err ->
                if (seq == syncController.currentRequestSeq) {
                    keyboardView?.setLiveSyncStatus(
                        LiveSyncVisualState.ERROR,
                        err.message ?: "Lỗi dịch AI",
                    )
                }
            }
        }
    }

    private fun applyHostPatch(patch: LiveTranslateSyncController.HostPatch) {
        val ic = currentInputConnection ?: return
        isUpdatingHost = true
        lastHostPatchMs = System.currentTimeMillis()
        lastHostComposingMs = lastHostPatchMs
        try {
            ic.finishComposingText()
            ic.beginBatchEdit()
            if (patch.deleteExpectedSuffix.isNotEmpty()) {
                val expected = patch.deleteExpectedSuffix
                val before = ic.getTextBeforeCursor(expected.length + 16, 0)?.toString().orEmpty()
                if (before.endsWith(expected)) {
                    ic.deleteSurroundingText(expected.length, 0)
                } else {
                    val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
                    if (extracted == expected) {
                        val beforeLen = ic.getTextBeforeCursor(5000, 0)?.length ?: 0
                        val afterLen = ic.getTextAfterCursor(5000, 0)?.length ?: 0
                        ic.deleteSurroundingText(beforeLen, afterLen)
                    } else if (before.trimEnd().endsWith(expected.trimEnd())) {
                        val deleteLen = before.length - before.lastIndexOf(expected.trimEnd())
                        if (deleteLen > 0) ic.deleteSurroundingText(deleteLen, 0)
                    }
                }
            }
            if (patch.insertText.isNotEmpty()) {
                ic.commitText(patch.insertText, 1)
            }
            ic.endBatchEdit()
        } finally {
            lastHostPatchMs = System.currentTimeMillis()
            lastHostComposingMs = lastHostPatchMs
            isUpdatingHost = false
        }
    }

    // ---- Chat Assistant workflows (Read Chat & Smart Replies) ----

    override fun onRescanChat() {
        val accessible = ChatContextBus.isAccessibilityActive.value
        if (!accessible) {
            keyboardView?.showReadChatResults(
                detectedLanguage = "Chưa bật quyền",
                items = emptyList(),
                metaLabel = "",
                accessibilityEnabled = false,
            )
            return
        }

        val snap = ChatContextBus.requestImmediateCapture()
        if (snap == null || snap.messages.isEmpty()) {
            keyboardView?.showReadChatResults(
                detectedLanguage = "Chưa có tin nhắn",
                items = emptyList(),
                metaLabel = "",
                accessibilityEnabled = true,
            )
            return
        }

        chatAiJob?.cancel()
        chatAiJob = serviceScope.launch {
            keyboardView?.setChatLoading(true, "AI đang dịch ${snap.messages.size} tin nhắn...")
            val result = coordinator.translateScreenChat(snap.messages)
            result.onSuccess { res ->
                keyboardView?.setChatLoading(false, "")
                keyboardView?.showReadChatResults(
                    detectedLanguage = res.detectedLanguage,
                    items = res.items,
                    metaLabel = "${res.engineLabel} • ${res.latencyMs}ms",
                    accessibilityEnabled = true,
                )
            }.onFailure { err ->
                keyboardView?.setChatLoading(false, err.message ?: "Lỗi dịch đoạn chat")
            }
        }
    }

    override fun onSilentScreenshotScan() {
        if (!ChatContextBus.isAccessibilityActive.value) {
            keyboardView?.showReadChatResults(
                detectedLanguage = "Chưa bật quyền",
                items = emptyList(),
                metaLabel = "",
                accessibilityEnabled = false,
            )
            return
        }
        chatAiJob?.cancel()
        chatAiJob = serviceScope.launch {
            keyboardView?.setChatLoading(true, "Đang đọc ảnh màn hình trên RAM (không lưu ảnh)...")
            val bmpRes = ChatContextBus.requestSilentScreenshotBitmap()
            val bmp = bmpRes.getOrElse { err ->
                keyboardView?.setChatLoading(false, err.message ?: "Không chụp ngầm được")
                return@launch
            }
            try {
                val res = coordinator.translateScreenBitmap(bmp)
                res.onSuccess { chatRes ->
                    keyboardView?.setChatLoading(false, "")
                    keyboardView?.showReadChatResults(
                        detectedLanguage = chatRes.detectedLanguage,
                        items = chatRes.items,
                        metaLabel = "${chatRes.engineLabel} • ${chatRes.latencyMs}ms",
                        accessibilityEnabled = true,
                    )
                }.onFailure { err ->
                    keyboardView?.setChatLoading(false, err.message ?: "Không dịch được ảnh màn hình")
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    override fun onGenerateSmartReplies() {
        replyIntentBuffer.finishComposing()
        val intentText = replyIntentBuffer.text.trim()
        val accessible = ChatContextBus.isAccessibilityActive.value
        val contextMsgs = ChatContextBus.requestImmediateCapture()?.messages.orEmpty()

        chatAiJob?.cancel()
        chatAiJob = serviceScope.launch {
            keyboardView?.setChatLoading(true, "AI đang nghĩ 3 câu trả lời tự nhiên...")
            val res = coordinator.generateSmartReplies(contextMsgs, intentText)
            res.onSuccess { out ->
                keyboardView?.setChatLoading(false, "")
                keyboardView?.showSmartReplies(
                    replies = out.replies,
                    metaLabel = "${out.engineLabel} • ${out.latencyMs}ms — Chạm để điền",
                    accessibilityEnabled = accessible,
                )
            }.onFailure { err ->
                keyboardView?.setChatLoading(false, "")
                keyboardView?.showSmartReplies(
                    replies = emptyList(),
                    metaLabel = "",
                    accessibilityEnabled = accessible,
                    errorMsg = err.message ?: "Không tạo được gợi ý",
                )
            }
        }
    }

    override fun onApplySmartReply(reply: SmartReplyOption) {
        commitPinyinIfNonEmpty()
        commitHostComposing()
        withHostUpdate { currentInputConnection?.commitText(reply.replyText, 1) }
        keyboardView?.setChatLoading(false, "Đã điền câu trả lời!")
    }

    // ---- Internal & Pinyin composer helpers ----

    private fun commitTextToActiveTarget(text: String, finishHostComposing: Boolean) {
        when (activeInternalTarget) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftBuffer.insertText(text)
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                onDraftSourceMutated()
            }
            InternalInputTarget.REPLY_INTENT -> {
                replyIntentBuffer.insertText(text)
                syncInternalDisplay(InternalInputTarget.REPLY_INTENT)
            }
            InternalInputTarget.NONE -> {
                val ic = currentInputConnection ?: return
                withHostUpdate {
                    ic.beginBatchEdit()
                    ic.commitText(text, 1)
                    if (finishHostComposing) {
                        ic.finishComposingText()
                    }
                    ic.endBatchEdit()
                }
            }
        }
    }

    private fun commitPinyinIfNonEmpty() {
        if (pinyinComposer.isEmpty) return
        val sb = StringBuilder()
        while (!pinyinComposer.isEmpty) {
            val prevLen = pinyinComposer.rawBuffer.length
            val chunk = pinyinComposer.commitTopOrRaw()
            if (chunk.isNullOrEmpty()) break
            sb.append(chunk)
            if (pinyinComposer.rawBuffer.length >= prevLen) break
        }
        pinyinComposer.reset()
        val committed = sb.toString()
        if (committed.isNotEmpty()) {
            commitTextToActiveTarget(committed, finishHostComposing = true)
        } else if (activeInternalTarget == InternalInputTarget.NONE) {
            val ic = currentInputConnection
            if (ic != null) {
                withHostUpdate {
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                }
            }
        }
        keyboardView?.updatePinyinState("", emptyList())
    }

    private fun handleInternalChar(target: InternalInputTarget, ch: Char, telexEnabled: Boolean) {
        val buffer = if (target == InternalInputTarget.DRAFT_TRANSLATE) draftBuffer else replyIntentBuffer
        buffer.insertChar(ch, telexEnabled)
        syncInternalDisplay(target)
        if (target == InternalInputTarget.DRAFT_TRANSLATE) {
            onDraftSourceMutated()
        }
    }

    private fun commitInternalComposing(target: InternalInputTarget, triggerSync: Boolean) {
        when (target) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                if (draftBuffer.hasActiveComposing) {
                    draftBuffer.finishComposing()
                    syncInternalDisplay(target)
                    if (triggerSync) onDraftSourceMutated()
                }
            }
            InternalInputTarget.REPLY_INTENT -> {
                if (replyIntentBuffer.hasActiveComposing) {
                    replyIntentBuffer.finishComposing()
                    syncInternalDisplay(target)
                }
            }
            InternalInputTarget.NONE -> Unit
        }
    }

    private fun syncInternalDisplay(target: InternalInputTarget) {
        when (target) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                keyboardView?.setInternalText(target, draftBuffer.text, draftBuffer.cursor)
            }
            InternalInputTarget.REPLY_INTENT -> {
                keyboardView?.setInternalText(target, replyIntentBuffer.text, replyIntentBuffer.cursor)
            }
            InternalInputTarget.NONE -> Unit
        }
    }

    private fun commitHostComposing() {
        val ic = currentInputConnection ?: return
        if (!hostComposer.isEmpty) {
            val text = hostComposer.currentText(prefs.settings.value.telexEnabled)
            hostComposer.reset()
            withHostUpdate { ic.commitText(text, 1) }
        }
    }

    private fun maybeAutoCapitalize() {
        val settings = prefs.settings.value
        if (settings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN) {
            if (shiftState == ShiftState.ONCE) {
                shiftState = ShiftState.OFF
                keyboardView?.setShiftState(ShiftState.OFF)
            }
            return
        }
        if (!settings.autoCapitalize) return
        if (shiftState == ShiftState.LOCK) return
        if (activeInternalTarget != InternalInputTarget.NONE) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(4, 0)?.toString().orEmpty()
        val shouldCap = before.isEmpty() || before.trimEnd().let {
            it.endsWith('.') || it.endsWith('!') || it.endsWith('?') || it.endsWith('\n')
        }
        shiftState = if (shouldCap) ShiftState.ONCE else ShiftState.OFF
        keyboardView?.setShiftState(shiftState)
    }
}
