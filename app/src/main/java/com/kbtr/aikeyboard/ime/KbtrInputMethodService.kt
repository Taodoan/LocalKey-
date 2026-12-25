package com.kbtr.aikeyboard.ime

import android.content.ClipDescription
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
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
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.clipboard.ClipboardEntry
import com.kbtr.aikeyboard.clipboard.ClipboardEntryType
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryManager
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
    private var translateJob: Job? = null
    private var debounceJob: Job? = null
    private var clipboardPruneJob: Job? = null

    private val hostComposer = TelexComposer()
    private val pinyinComposer = PinyinComposer()
    private val draftBuffer = EditableTelexBuffer()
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
    private var currentInputType = InputType.TYPE_CLASS_TEXT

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
        currentImeOptions = info?.imeOptions ?: EditorInfo.IME_ACTION_UNSPECIFIED
        currentInputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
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
        debounceJob?.cancel()
        // Persist unsent Translate Box draft so reopening Translate restores it seamlessly
        if (::prefs.isInitialized) {
            prefs.setSavedTranslateDraft(draftBuffer.text)
        }
        // Reset panels & active internal focus back to normal keyboard state on hide
        activeInternalTarget = InternalInputTarget.NONE
        lastNonClipboardPanel = AiPanelMode.NONE
        keyboardView?.updatePinyinState("", emptyList())
        keyboardView?.resetToDefaultKeyboard()
    }

    private fun detachFinishedTranslateSegment() {
        debounceJob?.cancel()
        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        syncController.onExternalHostCleared()
        if (!draftBuffer.isEmpty) {
            draftBuffer.clear()
        }
        if (::prefs.isInitialized && prefs.settings.value.savedTranslateDraft.isNotEmpty()) {
            prefs.setSavedTranslateDraft("")
        }
        syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
        keyboardView?.setLiveSyncStatus(LiveSyncVisualState.IDLE, "")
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
        // preview box is active, immediately transfer cursor/typing back to the host chat box
        // and detach the finished translate segment so it clears cleanly without overwriting host text.
        if (!isUpdatingHost &&
            activeInternalTarget != InternalInputTarget.NONE &&
            now - lastHostPatchMs > 450L &&
            now - lastStartInputMs > 350L &&
            now - lastInternalBoxTapMs > 350L &&
            (oldSelStart != newSelStart || oldSelEnd != newSelEnd)
        ) {
            val prevTarget = activeInternalTarget
            commitPinyinIfNonEmpty()
            commitInternalComposing(prevTarget, triggerSync = false)
            if (prevTarget == InternalInputTarget.DRAFT_TRANSLATE) {
                detachFinishedTranslateSegment()
            }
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
        keyboardView?.dismissQuickClipboardChip()
        if (activeInternalTarget == InternalInputTarget.NONE &&
            (syncController.lastSyncedTranslation.isNotEmpty() || !draftBuffer.isEmpty)
        ) {
            detachFinishedTranslateSegment()
        }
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
        commitHostComposing()
        withHostUpdate { currentInputConnection?.commitText(text, 1) }
    }

    override fun onBackspace() {
        notifyTypingActivity()
        keyboardView?.dismissQuickClipboardChip()
        if (activeInternalTarget == InternalInputTarget.NONE &&
            (syncController.lastSyncedTranslation.isNotEmpty() || !draftBuffer.isEmpty)
        ) {
            detachFinishedTranslateSegment()
        }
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
        if (activeInternalTarget == InternalInputTarget.NONE &&
            (syncController.lastSyncedTranslation.isNotEmpty() || !draftBuffer.isEmpty)
        ) {
            detachFinishedTranslateSegment()
        }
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
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.insertText(hanzi)
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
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
        keyboardView?.dismissQuickClipboardChip()
        if (activeInternalTarget == InternalInputTarget.NONE &&
            (syncController.lastSyncedTranslation.isNotEmpty() || !draftBuffer.isEmpty)
        ) {
            detachFinishedTranslateSegment()
        }
        if (!pinyinComposer.isEmpty) {
            val committed = pinyinComposer.commitTopOrRaw()
            if (!committed.isNullOrEmpty()) {
                if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
                    draftBuffer.insertText(committed)
                    syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                    onDraftSourceMutated()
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
        val visualSpec = EnterKeyPolicy.resolveVisualSpec(
            imeOptions = currentImeOptions,
            shiftState = shiftState,
            activeInternalTarget = activeInternalTarget,
            liveSyncState = liveSyncStateFromCurrent(),
        )
        if (shiftState != ShiftState.OFF && visualSpec.tapInsertsNewline) {
            onInsertNewline()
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
                    if (EnterKeyPolicy.hasExecutableImeAction(currentImeOptions)) {
                        performHostEnterOrSend()
                    }
                }
                LiveTranslateSyncController.EnterDecision.NORMAL_HOST_ENTER -> {
                    performHostEnterOrSend()
                }
            }
            return
        }
        performHostEnterOrSend()
    }

    override fun onInsertNewline() {
        notifyTypingActivity()
        if (!pinyinComposer.isEmpty) {
            commitPinyinIfNonEmpty()
        }
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            keyboardView?.setShiftState(ShiftState.OFF)
        }
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.finishComposing()
            draftBuffer.insertChar('\n', telexEnabled = false)
            syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
            onDraftSourceMutated()
            return
        }
        commitHostComposing()
        val ic = currentInputConnection ?: return
        withHostUpdate {
            if ((currentInputType and InputType.TYPE_MASK_CLASS) == 0) {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            } else {
                ic.commitText("\n", 1)
            }
        }
        maybeAutoCapitalize()
    }

    private fun performHostEnterOrSend() {
        commitHostComposing()
        val ic = currentInputConnection ?: return
        withHostUpdate {
            if (EnterKeyPolicy.hasExecutableImeAction(currentImeOptions)) {
                val action = currentImeOptions and EditorInfo.IME_MASK_ACTION
                ic.performEditorAction(action)
            } else if ((currentInputType and InputType.TYPE_MASK_CLASS) == 0) {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            } else {
                ic.commitText("\n", 1)
            }
        }
        if (!EnterKeyPolicy.hasExecutableImeAction(currentImeOptions) &&
            (currentInputType and InputType.TYPE_MASK_CLASS) != 0
        ) {
            maybeAutoCapitalize()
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
        prefs.setTelexEnabled(!prefs.settings.value.telexEnabled)
    }

    override fun onCycleTypingLayout() {
        commitHostComposing()
        commitPinyinIfNonEmpty()
        commitInternalComposing(InternalInputTarget.DRAFT_TRANSLATE, triggerSync = false)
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

    override fun onCycleOfflineModelProfile() {
        serviceScope.launch {
            val switched = coordinator.cycleOfflineProfile()
            if (switched != null) {
                val (profile, model) = switched
                Toast.makeText(
                    this@KbtrInputMethodService,
                    "${profile.labelVi}: ${model.name}",
                    Toast.LENGTH_SHORT,
                ).show()
                if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
                    keyboardView?.setLiveSyncStatus(
                        liveSyncStateFromCurrent(),
                        "${profile.labelVi} • ${model.name}",
                    )
                }
            } else {
                Toast.makeText(
                    this@KbtrInputMethodService,
                    "Cần tải ít nhất 2 model GGUF (vd: 4B & 1.7B) để chuyển Profile nhanh",
                    Toast.LENGTH_SHORT,
                ).show()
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
            mode != AiPanelMode.RESIZE &&
            mode != AiPanelMode.THEME_QUICK
        ) {
            lastNonClipboardPanel = mode
        }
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
            AiPanelMode.CLIPBOARD -> {
                clipboardHistory.refreshFromSystem()
                pushClipboardState(clipboardHistory.entries.value)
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
        if (target == InternalInputTarget.DRAFT_TRANSLATE) {
            draftBuffer.setCursor(position)
            syncInternalDisplay(target)
        }
    }

    override fun onMoveCursorBy(delta: Int) {
        when (activeInternalTarget) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftBuffer.moveCursorBy(delta)
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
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
                if (lastNonClipboardPanel == AiPanelMode.TRANSLATE_LIVE ||
                    activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE
                ) {
                    draftBuffer.insertText(txt)
                    keyboardView?.setPanelMode(AiPanelMode.TRANSLATE_LIVE)
                    syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                    onDraftSourceMutated()
                } else {
                    commitHostComposing()
                    withHostUpdate { currentInputConnection?.commitText(txt, 1) }
                    lastNonClipboardPanel = AiPanelMode.NONE
                    keyboardView?.setPanelMode(AiPanelMode.NONE)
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
                if (commitImageToHost(entry)) {
                    lastNonClipboardPanel = AiPanelMode.NONE
                    keyboardView?.setPanelMode(AiPanelMode.NONE)
                }
            }
        }
    }

    private fun commitImageToHost(entry: ClipboardEntry): Boolean {
        val ic = currentInputConnection ?: return false
        val editorInfo = currentInputEditorInfo ?: return false
        val uri = clipboardHistory.getShareableUri(entry) ?: run {
            Toast.makeText(this, "Ảnh đã hết hạn hoặc bị xóa", Toast.LENGTH_SHORT).show()
            return false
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
        return ok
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

    override fun onInternalBoxFocused(target: InternalInputTarget) {
        if (target != InternalInputTarget.NONE) {
            lastInternalBoxTapMs = System.currentTimeMillis()
        }
        if (target != activeInternalTarget) {
            commitPinyinIfNonEmpty()
            commitHostComposing()
            commitInternalComposing(activeInternalTarget, triggerSync = false)
            activeInternalTarget = target
            keyboardView?.setActiveInternalTarget(target)
        }
    }

    override fun onClearInternalInput(target: InternalInputTarget) {
        if (target == InternalInputTarget.DRAFT_TRANSLATE) {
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

        translateJob?.cancel()
        coordinator.cancelOfflineGeneration()
        translateJob = serviceScope.launch {
            keyboardView?.setLiveSyncStatus(LiveSyncVisualState.SYNCING, "Đang dịch & đồng bộ...")
            val res = coordinator.translateOutgoing(sourceToTranslate) { partial ->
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

    // ---- Internal & Pinyin composer helpers ----

    private fun commitTextToActiveTarget(text: String, finishHostComposing: Boolean) {
        when (activeInternalTarget) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftBuffer.insertText(text)
                syncInternalDisplay(InternalInputTarget.DRAFT_TRANSLATE)
                onDraftSourceMutated()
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
        if (target != InternalInputTarget.DRAFT_TRANSLATE) return
        draftBuffer.insertChar(ch, telexEnabled)
        syncInternalDisplay(target)
        onDraftSourceMutated()
    }

    private fun commitInternalComposing(target: InternalInputTarget, triggerSync: Boolean) {
        if (target == InternalInputTarget.DRAFT_TRANSLATE && draftBuffer.hasActiveComposing) {
            draftBuffer.finishComposing()
            syncInternalDisplay(target)
            if (triggerSync) onDraftSourceMutated()
        }
    }

    private fun syncInternalDisplay(target: InternalInputTarget) {
        if (target == InternalInputTarget.DRAFT_TRANSLATE) {
            keyboardView?.setInternalText(target, draftBuffer.text, draftBuffer.cursor)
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
