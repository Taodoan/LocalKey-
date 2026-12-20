package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.clipboard.ClipboardEntry
import com.kbtr.aikeyboard.clipboard.ClipboardEntryType
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryStore
import org.junit.Assert.assertEquals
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
}
