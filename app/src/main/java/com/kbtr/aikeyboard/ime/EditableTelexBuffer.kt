package com.kbtr.aikeyboard.ime

import com.kbtr.aikeyboard.telex.TelexComposer

/**
 * Pure Kotlin cursor-aware editable text buffer with built-in Telex composing &
 * existing-word re-attachment (zero Android dependencies for unit testing).
 *
 * Allows tapping anywhere in a preview box, moving the cursor left/right,
 * pasting text at the cursor, and adding/fixing Vietnamese tones on any
 * previously committed word after spaces.
 */
class EditableTelexBuffer {
    private val buf = StringBuilder()
    private val composer = TelexComposer()

    private var composingStart = -1
    private var composingEnd = -1

    var cursor: Int = 0
        private set

    val text: String get() = buf.toString()
    val isEmpty: Boolean get() = buf.isEmpty()
    val hasActiveComposing: Boolean get() = composingStart != -1 && composingEnd >= composingStart && !composer.isEmpty

    fun setCursor(pos: Int) {
        finishComposing()
        cursor = pos.coerceIn(0, buf.length)
    }

    fun moveCursorBy(delta: Int) {
        setCursor(cursor + delta)
    }

    fun insertChar(ch: Char, telexEnabled: Boolean) {
        if (ch.isLetter() && telexEnabled) {
            if (!hasActiveComposing) {
                val atWordEnd = cursor == buf.length || !buf[cursor].isLetter()
                if (atWordEnd) {
                    var wordStart = cursor
                    while (wordStart > 0 && buf[wordStart - 1].isLetter() && cursor - wordStart < 16) {
                        wordStart--
                    }
                    val precededByDigit = wordStart > 0 && buf[wordStart - 1].isDigit()
                    if (wordStart < cursor && !precededByDigit) {
                        val existing = buf.substring(wordStart, cursor)
                        composer.attachExistingWord(existing)
                        composingStart = wordStart
                        composingEnd = cursor
                    } else {
                        composingStart = cursor
                        composingEnd = cursor
                    }
                } else {
                    composingStart = cursor
                    composingEnd = cursor
                }
            }
            val composed = composer.appendChar(ch, telexEnabled = true)
            buf.replace(composingStart, composingEnd, composed)
            composingEnd = composingStart + composed.length
            cursor = composingEnd
        } else {
            finishComposing()
            buf.insert(cursor, ch)
            cursor++
        }
    }

    fun insertText(str: String) {
        if (str.isEmpty()) return
        finishComposing()
        buf.insert(cursor, str)
        cursor += str.length
    }

    fun backspace(telexEnabled: Boolean) {
        if (hasActiveComposing && cursor == composingEnd) {
            val updated = composer.backspace(telexEnabled)
            if (updated == null) {
                buf.delete(composingStart, composingEnd)
                cursor = composingStart
                finishComposing()
            } else {
                buf.replace(composingStart, composingEnd, updated)
                composingEnd = composingStart + updated.length
                cursor = composingEnd
            }
            return
        }
        if (cursor <= 0) return
        finishComposing()
        val deleteCount = if (cursor >= 2 && Character.isLowSurrogate(buf[cursor - 1]) && Character.isHighSurrogate(buf[cursor - 2])) {
            2
        } else {
            1
        }
        buf.delete(cursor - deleteCount, cursor)
        cursor -= deleteCount
    }

    fun deletePreviousWord() {
        finishComposing()
        if (cursor <= 0) return
        val count = WordDeletionHelper.countCharsToDeletePreviousWord(buf.subSequence(0, cursor))
        if (count > 0) {
            buf.delete(cursor - count, cursor)
            cursor -= count
        }
    }

    fun finishComposing() {
        composer.reset()
        composingStart = -1
        composingEnd = -1
    }

    fun clear() {
        finishComposing()
        buf.clear()
        cursor = 0
    }
}
