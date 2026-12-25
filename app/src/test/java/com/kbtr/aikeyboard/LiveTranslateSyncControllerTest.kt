package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ime.LiveTranslateSyncController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTranslateSyncControllerTest {

    @Test
    fun onlineTypingSchedulesDebounceAndSyncs() {
        val c = LiveTranslateSyncController()
        val (action1, patch1) = c.onSourceTextChanged("chào bạn", autoSyncEnabled = true)
        assertEquals(LiveTranslateSyncController.SyncActionType.SCHEDULE_DEBOUNCE, action1)
        assertNull(patch1)
        assertFalse(c.isSynced)

        val req = c.beginTranslationRequest()
        assertNotNull(req)
        val (seq, src) = req!!
        assertEquals("chào bạn", src)

        val patch2 = c.onTranslationSucceeded(seq, src, "Hello!")
        assertNotNull(patch2)
        assertEquals("", patch2!!.deleteExpectedSuffix)
        assertEquals("Hello!", patch2.insertText)
        assertTrue(c.isSynced)
    }

    @Test
    fun offlineTypingMarksManualDirtyWithoutAutoDebounce() {
        val c = LiveTranslateSyncController()
        val (action, patch) = c.onSourceTextChanged("mai gặp nhé", autoSyncEnabled = false)
        assertEquals(LiveTranslateSyncController.SyncActionType.MARK_DIRTY_MANUAL, action)
        assertNull(patch)
    }

    @Test
    fun editingReplacesPreviousSyncedTranslationCleanly() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("tôi bận", autoSyncEnabled = true)
        val (seq1, src1) = c.beginTranslationRequest()!!
        c.onTranslationSucceeded(seq1, src1, "I'm busy")

        c.onSourceTextChanged("tôi bận lắm", autoSyncEnabled = true)
        val (seq2, src2) = c.beginTranslationRequest()!!
        val replacePatch = c.onTranslationSucceeded(seq2, src2, "I'm super busy")

        assertNotNull(replacePatch)
        assertEquals("I'm busy", replacePatch!!.deleteExpectedSuffix)
        assertEquals("I'm super busy", replacePatch.insertText)
    }

    @Test
    fun clearingBoxImmediatelyDeletesHostTranslation() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("xin chào", autoSyncEnabled = true)
        val (seq, src) = c.beginTranslationRequest()!!
        c.onTranslationSucceeded(seq, src, "Hi there")

        val (action, patch) = c.onSourceTextChanged("", autoSyncEnabled = true)
        assertEquals(LiveTranslateSyncController.SyncActionType.CLEAR_HOST_IMMEDIATELY, action)
        assertNotNull(patch)
        assertEquals("Hi there", patch!!.deleteExpectedSuffix)
        assertEquals("", patch.insertText)
        assertFalse(c.isSynced)
    }

    @Test
    fun staleResponseIsIgnoredAfterUserDeletesOrEdits() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("cũ", autoSyncEnabled = true)
        val (staleSeq, staleSrc) = c.beginTranslationRequest()!!

        // User deletes before API returns
        c.onSourceTextChanged("", autoSyncEnabled = true)

        val stalePatch = c.onTranslationSucceeded(staleSeq, staleSrc, "old text")
        assertNull(stalePatch)
        assertEquals("", c.lastSyncedTranslation)
    }

    @Test
    fun smartEnterTranslatesFirstThenClearsAndSends() {
        val c = LiveTranslateSyncController()
        assertEquals(LiveTranslateSyncController.EnterDecision.NORMAL_HOST_ENTER, c.onEnterPressed())

        c.onSourceTextChanged("gặp lúc 3h", autoSyncEnabled = false)
        assertEquals(LiveTranslateSyncController.EnterDecision.TRANSLATE_NOW, c.onEnterPressed())

        val (seq, src) = c.beginTranslationRequest()!!
        c.onTranslationSucceeded(seq, src, "See you at 3 PM")

        // Already synced -> clears box & sends host text!
        assertEquals(LiveTranslateSyncController.EnterDecision.CLEAR_BOX_AND_SEND_HOST, c.onEnterPressed())
        assertEquals("", c.sourceText)
        assertEquals("", c.lastSyncedTranslation)
    }

    @Test
    fun externalHostClearResetsInternalBox() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("ok", autoSyncEnabled = true)
        val (seq, src) = c.beginTranslationRequest()!!
        c.onTranslationSucceeded(seq, src, "Sounds good")

        c.onExternalHostCleared()
        assertEquals("", c.sourceText)
        assertEquals("", c.lastSyncedTranslation)
        assertFalse(c.isSynced)
    }

    @Test
    fun partialTranslationStreamsIncrementallyAndReconcilesOnCompletion() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("xin chào bạn", autoSyncEnabled = true)
        val (seq, src) = c.beginTranslationRequest()!!

        val p1 = c.onPartialTranslation(seq, src, "Hello")
        assertNotNull(p1)
        assertEquals("", p1!!.deleteExpectedSuffix)
        assertEquals("Hello", p1.insertText)
        assertEquals("Hello", c.lastSyncedTranslation)
        assertFalse(c.isSynced)

        val p2 = c.onPartialTranslation(seq, src, "Hello my")
        assertNotNull(p2)
        assertEquals("Hello", p2!!.deleteExpectedSuffix)
        assertEquals("Hello my", p2.insertText)
        assertFalse(c.isSynced)

        val finalPatch = c.onTranslationSucceeded(seq, src, "Hello my friend!")
        assertNotNull(finalPatch)
        assertEquals("Hello my", finalPatch!!.deleteExpectedSuffix)
        assertEquals("Hello my friend!", finalPatch.insertText)
        assertTrue(c.isSynced)

        // Late queued partial emission after finalization must be rejected
        assertNull(c.onPartialTranslation(seq, src, "Hello my friend"))
        assertEquals("Hello my friend!", c.lastSyncedTranslation)
        assertTrue(c.isSynced)
    }

    @Test
    fun partialTranslationRejectsStaleSeqEmptyTextAndPostEditDeletions() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("tôi đi", autoSyncEnabled = true)
        val (seq1, src1) = c.beginTranslationRequest()!!
        val seqAfterBegin = c.currentRequestSeq

        // Empty partial is ignored
        assertNull(c.onPartialTranslation(seq1, src1, ""))

        // Valid partial streams into host
        val p1 = c.onPartialTranslation(seq1, src1, "I'm going")
        assertNotNull(p1)
        assertFalse(c.isSynced)

        // User edits text -> currentRequestSeq increments immediately
        c.onSourceTextChanged("tôi đi làm", autoSyncEnabled = true)
        assertTrue(c.currentRequestSeq > seqAfterBegin)

        // Stale partial for old seq/source is rejected
        assertNull(c.onPartialTranslation(seq1, src1, "I'm going now"))
        assertEquals("I'm going", c.lastSyncedTranslation)

        // User deletes everything -> partial text is cleared immediately from host
        val seqBeforeDelete = c.currentRequestSeq
        val (action, clearPatch) = c.onSourceTextChanged("", autoSyncEnabled = true)
        assertTrue(c.currentRequestSeq > seqBeforeDelete)
        assertEquals(LiveTranslateSyncController.SyncActionType.CLEAR_HOST_IMMEDIATELY, action)
        assertNotNull(clearPatch)
        assertEquals("I'm going", clearPatch!!.deleteExpectedSuffix)
        assertEquals("", clearPatch.insertText)
        assertNull(c.onPartialTranslation(seq1, src1, "I'm going"))
    }

    @Test
    fun detachedSegmentStartsFreshWithoutDeletingPreviousHostText() {
        val c = LiveTranslateSyncController()
        c.onSourceTextChanged("hallo", autoSyncEnabled = true)
        val (seq1, src1) = c.beginTranslationRequest()!!
        val firstPatch = c.onTranslationSucceeded(seq1, src1, "哈喽")
        assertNotNull(firstPatch)
        assertEquals("哈喽", c.lastSyncedTranslation)

        // User taps directly in host chat box -> detach completed segment
        c.onExternalHostCleared()
        assertEquals("", c.sourceText)
        assertEquals("", c.lastSyncedTranslation)
        assertFalse(c.isSynced)

        // Returning to Translate bar and typing a new draft inserts fresh text without deleting "哈喽"
        c.onSourceTextChanged("tốt", autoSyncEnabled = true)
        val (seq2, src2) = c.beginTranslationRequest()!!
        val nextPatch = c.onTranslationSucceeded(seq2, src2, "好")
        assertNotNull(nextPatch)
        assertEquals("", nextPatch!!.deleteExpectedSuffix)
        assertEquals("好", nextPatch.insertText)
    }
}
