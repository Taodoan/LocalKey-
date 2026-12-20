package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ime.EditableTelexBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class EditableTelexBufferTest {

    @Test
    fun reEditsPreviousWordAfterSpaceWhenCursorMovesBack() {
        val buf = EditableTelexBuffer()
        buf.insertText("Day la ung dung")

        // Move cursor to end of "ung" (index 10)
        buf.setCursor(10)
        buf.insertChar('w', telexEnabled = true)
        buf.insertChar('s', telexEnabled = true)
        assertEquals("Day la ứng dung", buf.text)
        assertEquals(10, buf.cursor)

        // Move cursor to end of "la" (index 6) and add huyền
        buf.setCursor(6)
        buf.insertChar('f', telexEnabled = true)
        assertEquals("Day là ứng dung", buf.text)
        assertEquals(6, buf.cursor)

        // Move cursor to end of "Day" (index 3) and replace with "Đâ" using existing word + 'd'/'a'
        buf.setCursor(3)
        buf.insertChar('d', telexEnabled = true)
        assertEquals("Đay là ứng dung", buf.text)
        buf.insertChar('a', telexEnabled = true)
        assertEquals("Đây là ứng dung", buf.text)
    }

    @Test
    fun insertsAndDeletesAtMidCursorSafely() {
        val buf = EditableTelexBuffer()
        buf.insertText("xin chao")
        buf.setCursor(4)
        buf.insertText("rat ")
        assertEquals("xin rat chao", buf.text)
        assertEquals(8, buf.cursor)

        buf.backspace(telexEnabled = true)
        buf.backspace(telexEnabled = true)
        buf.backspace(telexEnabled = true)
        buf.backspace(telexEnabled = true)
        assertEquals("xin chao", buf.text)
        assertEquals(4, buf.cursor)
    }

    @Test
    fun deletesEmojiSurrogatePairAsSingleTap() {
        val buf = EditableTelexBuffer()
        buf.insertText("hi 😀!")
        buf.setCursor(5) // right after 😀
        buf.backspace(telexEnabled = true)
        assertEquals("hi !", buf.text)
        assertEquals(3, buf.cursor)
    }

    @Test
    fun clearsCleanlyAndClampsCursor() {
        val buf = EditableTelexBuffer()
        buf.insertText("abc")
        buf.setCursor(999)
        assertEquals(3, buf.cursor)
        buf.setCursor(-10)
        assertEquals(0, buf.cursor)
        buf.clear()
        assertEquals("", buf.text)
        assertEquals(0, buf.cursor)
    }
}
