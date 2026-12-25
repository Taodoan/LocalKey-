package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.clipboard.ClipboardEntry
import com.kbtr.aikeyboard.clipboard.ClipboardEntryType
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryStore
import com.kbtr.aikeyboard.clipboard.QuickClipboardChipPolicy
import com.kbtr.aikeyboard.clipboard.isScreenshotMedia
import com.kbtr.aikeyboard.clipboard.normalizeMediaTimestampMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPolicyTest {

    @Test
    fun enforcesMaxTenItemsAndEvictsOldest() {
        val store = ClipboardHistoryStore(maxItems = 10, ttlMs = 600_000L)
        val base = 1_000_000L
        var evictedCount = 0
        for (i in 1..13) {
            val removed = store.addOrBump(
                ClipboardEntry(
                    id = "id_$i",
                    type = ClipboardEntryType.TEXT,
                    text = "clip $i",
                    createdAtMs = base + i * 1_000L,
                ),
                nowMs = base + i * 1_000L,
            )
            evictedCount += removed.size
        }
        val snap = store.snapshot(nowMs = base + 20_000L)
        assertEquals(10, snap.size)
        assertEquals(3, evictedCount)
        assertEquals("clip 13", snap.first().text)
        assertEquals("clip 4", snap.last().text)
    }

    @Test
    fun expiresEntriesAfterTenMinutes() {
        val store = ClipboardHistoryStore(maxItems = 10, ttlMs = 10 * 60 * 1000L)
        val t0 = 5_000_000L
        store.addOrBump(
            ClipboardEntry(id = "old", type = ClipboardEntryType.TEXT, text = "old clip", createdAtMs = t0),
            nowMs = t0,
        )
        store.addOrBump(
            ClipboardEntry(
                id = "fresh",
                type = ClipboardEntryType.IMAGE,
                imageFilePath = "/tmp/ss.jpg",
                mimeType = "image/jpeg",
                createdAtMs = t0 + 9 * 60 * 1000L,
            ),
            nowMs = t0 + 9 * 60 * 1000L,
        )
        val expired = store.pruneExpired(nowMs = t0 + 10 * 60 * 1000L + 1L)
        assertEquals(1, expired.size)
        assertEquals("old", expired.first().id)

        val snap = store.snapshot(nowMs = t0 + 10 * 60 * 1000L + 1L)
        assertEquals(1, snap.size)
        assertEquals("fresh", snap.first().id)
    }

    @Test
    fun deduplicatesAndSupportsDeleteAndClear() {
        val store = ClipboardHistoryStore(maxItems = 10, ttlMs = 600_000L)
        val t = 1_000_000L
        store.addOrBump(ClipboardEntry(id = "1", type = ClipboardEntryType.TEXT, text = "hello", createdAtMs = t), t)
        store.addOrBump(ClipboardEntry(id = "2", type = ClipboardEntryType.TEXT, text = "world", createdAtMs = t + 100), t + 100)
        store.addOrBump(ClipboardEntry(id = "3", type = ClipboardEntryType.TEXT, text = "hello", createdAtMs = t + 200), t + 200)

        val snap = store.snapshot(t + 300)
        assertEquals(2, snap.size)
        assertEquals("hello", snap.first().text)

        store.deleteById("3")
        assertEquals(1, store.snapshot(t + 400).size)

        val cleared = store.clearAll()
        assertEquals(1, cleared.size)
        assertTrue(store.snapshot(t + 500).isEmpty())
    }

    @Test
    fun deletedAndClearedEntriesStayDismissedUntilExplicitlyRecopied() {
        val store = ClipboardHistoryStore(maxItems = 10, ttlMs = 600_000L)
        val t = 10_000_000L
        store.addOrBump(
            ClipboardEntry(
                id = "a",
                type = ClipboardEntryType.TEXT,
                text = "secret",
                createdAtMs = t,
                dedupeKey = "t:secret",
                sourceFingerprint = "t:secret@1000",
            ),
            nowMs = t,
        )
        store.addOrBump(
            ClipboardEntry(
                id = "b",
                type = ClipboardEntryType.IMAGE,
                imageFilePath = "/tmp/ss_1.jpg",
                mimeType = "image/jpeg",
                createdAtMs = t + 100,
                dedupeKey = "ss:1",
                sourceFingerprint = "ss:1",
            ),
            nowMs = t + 100,
        )

        store.deleteById("a")
        assertTrue(store.isDismissed("t:secret@1000"))
        assertFalse(store.isDismissed("t:secret@2000"))

        store.clearDismissedByPrefix("t:secret")
        assertFalse(store.isDismissed("t:secret@1000"))

        store.clearAll()
        assertTrue(store.isDismissed("ss:1"))
    }

    @Test
    fun isScreenshotMediaMatchesEnglishVietnameseChineseOemPaths() {
        assertTrue(isScreenshotMedia("IMG_001.png", "Pictures/Screenshots/", "Screenshots"))
        assertTrue(isScreenshotMedia("Screen_Shot_2026.jpg", "", ""))
        assertTrue(isScreenshotMedia("capture.png", "DCIM/Chụp màn hình/", "Ảnh chụp"))
        assertTrue(isScreenshotMedia("IMG_2026.png", "DCIM/截屏/", ""))
        assertTrue(isScreenshotMedia("file.png", "Pictures/スクリーンショット/", ""))
        assertFalse(isScreenshotMedia("IMG_20261224.jpg", "DCIM/Camera/", "Camera"))

        assertEquals(1_700_000_050_000L, normalizeMediaTimestampMs(1_700_000_000L, 1_700_000_050L, 1L))
        assertEquals(1_700_000_050_000L, normalizeMediaTimestampMs(1_700_000_050_000L, 1_700_000_000L, 1L))
        assertEquals(999L, normalizeMediaTimestampMs(0L, 0L, 999L))
    }

    @Test
    fun quickClipboardChipPolicySelectsFreshEntryAndRespectsGuards() {
        val now = 20_000_000L
        val img = ClipboardEntry(
            id = "img1",
            type = ClipboardEntryType.IMAGE,
            imageFilePath = "/tmp/ss.jpg",
            mimeType = "image/jpeg",
            createdAtMs = now - 30_000L,
            sourceLabel = "Ảnh chụp màn hình",
        )
        val txt = ClipboardEntry(
            id = "txt1",
            type = ClipboardEntryType.TEXT,
            text = "  Câu lạc bộ\n  Bóng đá   MU  ",
            createdAtMs = now - 60_000L,
        )
        val stale = ClipboardEntry(
            id = "old",
            type = ClipboardEntryType.TEXT,
            text = "stale text",
            createdAtMs = now - QuickClipboardChipPolicy.MAX_AGE_MS - 1_000L,
        )
        val list = listOf(img, txt, stale)

        assertEquals("img1", QuickClipboardChipPolicy.selectCandidate(list, true, false, true, false, null, now)?.id)
        assertEquals("txt1", QuickClipboardChipPolicy.selectCandidate(list, true, false, false, false, null, now)?.id)
        assertEquals("txt1", QuickClipboardChipPolicy.selectCandidate(list, true, false, true, false, "img1", now)?.id)
        assertNull(QuickClipboardChipPolicy.selectCandidate(list, false, false, true, false, null, now))
        assertNull(QuickClipboardChipPolicy.selectCandidate(list, true, true, true, false, null, now))
        assertNull(QuickClipboardChipPolicy.selectCandidate(list, true, false, true, true, null, now))
        assertNull(QuickClipboardChipPolicy.selectCandidate(listOf(stale), true, false, true, false, null, now))

        assertNotNull(txt.text)
        assertEquals("Câu lạc bộ Bóng đá MU", QuickClipboardChipPolicy.formatChipLabel(txt))
        assertEquals("Ảnh chụp màn hình", QuickClipboardChipPolicy.formatChipLabel(img))
    }
}
