package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.context.ChatRole
import com.kbtr.aikeyboard.context.ChatScreenExtractor
import com.kbtr.aikeyboard.context.RawScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatScreenExtractorTest {

    @Test
    fun classifiesPartnerAndMeAndFiltersNoise() {
        val w = 1080
        val h = 2400
        val nodes = listOf(
            // Header title
            RawScreenNode("Minh Japan", 160, 100, 500, 180, isEditable = false),
            // Partner bubble (left-aligned)
            RawScreenNode("明日の会議は3時でいいですか？", 40, 400, 720, 500, isEditable = false),
            // Timestamp noise
            RawScreenNode("14:32", 420, 510, 560, 550, isEditable = false),
            // Me bubble (right-aligned)
            RawScreenNode("はい、大丈夫です！", 460, 620, 1040, 720, isEditable = false),
            // Editable input box (should be ignored)
            RawScreenNode("draft text here", 40, 2100, 900, 2220, isEditable = true),
            // System noise
            RawScreenNode("Đã xem", 860, 730, 1040, 770, isEditable = false),
        )
        val snap = ChatScreenExtractor.extractSnapshot("com.example.chat", nodes, w, h)
        assertEquals("Minh Japan", snap.contactTitle)
        assertEquals(2, snap.messages.size)
        assertEquals(ChatRole.PARTNER, snap.messages[0].role)
        assertEquals("明日の会議は3時でいいですか？", snap.messages[0].text)
        assertEquals(ChatRole.ME, snap.messages[1].role)
        assertEquals("はい、大丈夫です！", snap.messages[1].text)
    }

    @Test
    fun skipsContainerNodesWithTextChildren() {
        val nodes = listOf(
            RawScreenNode("Combined parent text", 40, 400, 800, 600, isEditable = false, hasTextChildren = true),
            RawScreenNode("Actual child message", 40, 420, 680, 520, isEditable = false, hasTextChildren = false),
        )
        val snap = ChatScreenExtractor.extractSnapshot("com.example.chat", nodes, 1080, 2400)
        assertEquals(1, snap.messages.size)
        assertTrue(snap.messages[0].text == "Actual child message")
    }

    @Test
    fun filtersZaloMediaTabsAndBottomBarIconDescriptions() {
        val w = 1080
        val h = 2400
        val nodes = listOf(
            // Zalo header
            RawScreenNode("My Documents", 150, 90, 560, 170, isEditable = false),
            // Zalo top filter tabs
            RawScreenNode("Tất cả", 30, 220, 170, 300, isEditable = false),
            RawScreenNode("Ảnh", 200, 220, 310, 300, isEditable = false),
            RawScreenNode("File", 340, 220, 440, 300, isEditable = false),
            RawScreenNode("Link", 470, 220, 580, 300, isEditable = false),
            RawScreenNode("Văn bản", 610, 220, 770, 300, isEditable = false),
            RawScreenNode("Bộ sưu tập", 800, 220, 1020, 300, isEditable = false),
            // Real chat bubbles
            RawScreenNode("明天下午三点开会吗？", 40, 620, 680, 720, isEditable = false),
            RawScreenNode("好呀，没问题！", 540, 780, 1040, 880, isEditable = false),
            // Empty EditText defining inputBarTopY
            RawScreenNode("", 160, 1280, 800, 1380, isEditable = true),
            // Bottom-bar flanking icon descriptions (at/below inputBarTopY)
            RawScreenNode("Mở bàn phím biểu tượng cảm xúc", 20, 1290, 120, 1370, isEditable = false),
            RawScreenNode("Mở nơi gửi hình ảnh", 920, 1290, 1030, 1370, isEditable = false),
            // Above cutoff but still noise prefix
            RawScreenNode("Mở nơi soạn tin nhắn thoại", 820, 1180, 920, 1240, isEditable = false),
        )
        val snap = ChatScreenExtractor.extractSnapshot("com.zing.zalo", nodes, w, h)
        assertEquals(2, snap.messages.size)
        assertEquals(ChatRole.PARTNER, snap.messages[0].role)
        assertEquals("明天下午三点开会吗？", snap.messages[0].text)
        assertEquals(ChatRole.ME, snap.messages[1].role)
        assertEquals("好呀，没问题！", snap.messages[1].text)
    }
}
