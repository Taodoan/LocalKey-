package com.kbtr.aikeyboard.ime

/**
 * Pure Kotlin state machine for Gboard-style live two-way sync between the keyboard's Translate Box
 * and the host chat app's input field.
 *
 * Guarantees:
 * - Deleting/clearing text in the Translate Box immediately deletes the synced translation in the host app.
 * - Stale/out-of-order async translation responses are ignored so they never overwrite newer edits or deletions.
 * - Smart Enter: translates immediately if dirty, or clears the box & triggers host Send if already synced.
 */
class LiveTranslateSyncController {

    data class HostPatch(
        val deleteExpectedSuffix: String,
        val insertText: String,
    )

    enum class SyncActionType {
        NONE,
        SCHEDULE_DEBOUNCE,
        CLEAR_HOST_IMMEDIATELY,
        MARK_DIRTY_MANUAL,
    }

    enum class EnterDecision {
        TRANSLATE_NOW,
        CLEAR_BOX_AND_SEND_HOST,
        NORMAL_HOST_ENTER,
    }

    var sourceText: String = ""
        private set

    var lastSyncedTranslation: String = ""
        private set

    var lastTranslatedSource: String = ""
        private set

    var currentRequestSeq: Long = 0L
        private set

    val isSynced: Boolean
        get() {
            val trimmed = sourceText.trim()
            return trimmed.isNotEmpty() &&
                trimmed == lastTranslatedSource &&
                lastSyncedTranslation.isNotEmpty()
        }

    fun onSourceTextChanged(
        newSource: String,
        autoSyncEnabled: Boolean,
    ): Pair<SyncActionType, HostPatch?> {
        sourceText = newSource
        currentRequestSeq++

        val trimmed = newSource.trim()
        if (trimmed.isEmpty()) {
            val prev = lastSyncedTranslation
            lastSyncedTranslation = ""
            lastTranslatedSource = ""
            return if (prev.isNotEmpty()) {
                SyncActionType.CLEAR_HOST_IMMEDIATELY to HostPatch(deleteExpectedSuffix = prev, insertText = "")
            } else {
                SyncActionType.NONE to null
            }
        }

        if (trimmed == lastTranslatedSource && lastSyncedTranslation.isNotEmpty()) {
            return SyncActionType.NONE to null
        }

        return if (autoSyncEnabled) {
            SyncActionType.SCHEDULE_DEBOUNCE to null
        } else {
            SyncActionType.MARK_DIRTY_MANUAL to null
        }
    }

    fun beginTranslationRequest(): Pair<Long, String>? {
        val trimmed = sourceText.trim()
        if (trimmed.isEmpty()) return null
        val seq = ++currentRequestSeq
        return seq to trimmed
    }

    /**
     * Marks the current source dirty (e.g. when target language or tone changed) without wiping host yet.
     */
    fun markConfigChanged(autoSyncEnabled: Boolean): SyncActionType {
        currentRequestSeq++
        lastTranslatedSource = ""
        if (sourceText.trim().isEmpty()) return SyncActionType.NONE
        return if (autoSyncEnabled) {
            SyncActionType.SCHEDULE_DEBOUNCE
        } else {
            SyncActionType.MARK_DIRTY_MANUAL
        }
    }

    /**
     * Applies an incremental streaming translation preview only if it matches the latest active
     * request sequence, is not yet finalized (`!isSynced`), and still matches the live draft.
     * Updates `lastSyncedTranslation` without marking `isSynced = true` so final reconciliation
     * still runs cleanly on completion.
     */
    fun onPartialTranslation(
        requestSeq: Long,
        translatedSource: String,
        partialText: String,
    ): HostPatch? {
        if (requestSeq != currentRequestSeq) return null
        if (isSynced) return null
        if (lastTranslatedSource == translatedSource) return null
        if (sourceText.trim() != translatedSource) return null
        if (partialText.isEmpty()) return null
        if (partialText == lastSyncedTranslation) return null

        val prevSynced = lastSyncedTranslation
        lastSyncedTranslation = partialText
        lastTranslatedSource = ""
        return HostPatch(
            deleteExpectedSuffix = prevSynced,
            insertText = partialText,
        )
    }

    /**
     * Applies an async translation response only if it matches the latest request sequence AND current text.
     * Returns null if stale so it never resurrects deleted text or overwrites newer edits.
     */
    fun onTranslationSucceeded(
        requestSeq: Long,
        translatedSource: String,
        translatedText: String,
    ): HostPatch? {
        if (requestSeq != currentRequestSeq) return null
        if (sourceText.trim() != translatedSource) return null

        val patch = HostPatch(
            deleteExpectedSuffix = lastSyncedTranslation,
            insertText = translatedText,
        )
        lastSyncedTranslation = translatedText
        lastTranslatedSource = translatedSource
        return patch
    }

    fun onEnterPressed(): EnterDecision {
        val trimmed = sourceText.trim()
        if (trimmed.isEmpty()) return EnterDecision.NORMAL_HOST_ENTER
        return if (trimmed == lastTranslatedSource && lastSyncedTranslation.isNotEmpty()) {
            // Reset internal box state while leaving host chat text untouched so host app sends it!
            currentRequestSeq++
            sourceText = ""
            lastSyncedTranslation = ""
            lastTranslatedSource = ""
            EnterDecision.CLEAR_BOX_AND_SEND_HOST
        } else {
            EnterDecision.TRANSLATE_NOW
        }
    }

    fun onExternalHostCleared() {
        currentRequestSeq++
        sourceText = ""
        lastSyncedTranslation = ""
        lastTranslatedSource = ""
    }

    fun onClearAll(): HostPatch? {
        val (_, patch) = onSourceTextChanged("", autoSyncEnabled = false)
        return patch
    }
}
