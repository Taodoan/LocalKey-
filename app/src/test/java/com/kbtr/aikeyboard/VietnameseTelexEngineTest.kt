package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.telex.TelexComposer
import com.kbtr.aikeyboard.telex.VietnameseTelexEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseTelexEngineTest {

    @Test
    fun basicVowelsAndDStroke() {
        assertEquals("đ", VietnameseTelexEngine.transform("dd"))
        assertEquals("Đ", VietnameseTelexEngine.transform("DD"))
        assertEquals("Đ", VietnameseTelexEngine.transform("Dd"))
        assertEquals("â", VietnameseTelexEngine.transform("aa"))
        assertEquals("ă", VietnameseTelexEngine.transform("aw"))
        assertEquals("ê", VietnameseTelexEngine.transform("ee"))
        assertEquals("ô", VietnameseTelexEngine.transform("oo"))
        assertEquals("ơ", VietnameseTelexEngine.transform("ow"))
        assertEquals("ư", VietnameseTelexEngine.transform("uw"))
        assertEquals("ư", VietnameseTelexEngine.transform("w"))
    }

    @Test
    fun compoundUoHornWords() {
        assertEquals("thương", VietnameseTelexEngine.transform("thuongw"))
        assertEquals("thương", VietnameseTelexEngine.transform("thuowng"))
        assertEquals("được", VietnameseTelexEngine.transform("dduowcj"))
        assertEquals("được", VietnameseTelexEngine.transform("dduocwj"))
        assertEquals("nước", VietnameseTelexEngine.transform("nuocws"))
        assertEquals("mượn", VietnameseTelexEngine.transform("muonwj"))
        assertEquals("rượu", VietnameseTelexEngine.transform("ruouwj"))
        assertEquals("giường", VietnameseTelexEngine.transform("giuowngf"))
        assertEquals("trường", VietnameseTelexEngine.transform("truongwf"))
    }

    @Test
    fun tonesAndFreeFormPlacement() {
        assertEquals("tiếng", VietnameseTelexEngine.transform("tieengs"))
        assertEquals("tiếng", VietnameseTelexEngine.transform("tiesng".replace("s", "es")))
        assertEquals("việt", VietnameseTelexEngine.transform("vieetj"))
        assertEquals("việt", VietnameseTelexEngine.transform("vietej"))
        assertEquals("hoàn", VietnameseTelexEngine.transform("hoafn"))
        assertEquals("hoàn", VietnameseTelexEngine.transform("hoanf"))
        assertEquals("nguyễn", VietnameseTelexEngine.transform("nguyeexn"))
        assertEquals("nguyễn", VietnameseTelexEngine.transform("nguyenex"))
        assertEquals("định", VietnameseTelexEngine.transform("dinhjd"))
        assertEquals("như", VietnameseTelexEngine.transform("nhw"))
        assertEquals("từ", VietnameseTelexEngine.transform("twf"))
    }

    @Test
    fun quAndGiRules() {
        assertEquals("quá", VietnameseTelexEngine.transform("quas"))
        assertEquals("quốc", VietnameseTelexEngine.transform("quocos"))
        assertEquals("giá", VietnameseTelexEngine.transform("gias"))
        assertEquals("gì", VietnameseTelexEngine.transform("gif"))
        assertEquals("giữ", VietnameseTelexEngine.transform("giwx"))
    }

    @Test
    fun tonePositioningOpenVsClosed() {
        // Modern Vietnamese orthography (oa, oe, uy -> tone on 2nd vowel)
        assertEquals("hoà", VietnameseTelexEngine.transform("hoaf"))
        assertEquals("thuỷ", VietnameseTelexEngine.transform("thuyr"))
        assertEquals("khoẻ", VietnameseTelexEngine.transform("khoer"))
        assertEquals("toán", VietnameseTelexEngine.transform("toans"))
        assertEquals("huỳnh", VietnameseTelexEngine.transform("huynhf"))
    }

    @Test
    fun toneReplacementAndRemoval() {
        assertEquals("là", VietnameseTelexEngine.transform("lasf"))
        assertEquals("la", VietnameseTelexEngine.transform("lasz"))
        assertEquals("bạn", VietnameseTelexEngine.transform("banj"))
        assertEquals("ban", VietnameseTelexEngine.transform("banjz"))
    }

    @Test
    fun doubleKeyUndoAndEnglishWords() {
        assertEquals("tes", VietnameseTelexEngine.transform("tess"))
        assertEquals("test", VietnameseTelexEngine.transform("tesst"))
        assertEquals("aa", VietnameseTelexEngine.transform("aaa"))
        assertEquals("oo", VietnameseTelexEngine.transform("ooo"))
        assertEquals("ee", VietnameseTelexEngine.transform("eee"))
        assertEquals("dd", VietnameseTelexEngine.transform("ddd"))
        assertEquals("w", VietnameseTelexEngine.transform("ww"))
        assertEquals("VIỆT", VietnameseTelexEngine.transform("VIETEJ"))
    }

    @Test
    fun commonVietnameseChatWords() {
        assertEquals("không", VietnameseTelexEngine.transform("khoong"))
        assertEquals("anh", VietnameseTelexEngine.transform("anh"))
        assertEquals("chào", VietnameseTelexEngine.transform("chaof"))
        assertEquals("mình", VietnameseTelexEngine.transform("minhf"))
        assertEquals("cảm", VietnameseTelexEngine.transform("camr"))
        assertEquals("ơn", VietnameseTelexEngine.transform("own"))
        assertEquals("hôm", VietnameseTelexEngine.transform("hoom"))
        assertEquals("lắm", VietnameseTelexEngine.transform("lawms"))
        assertEquals("gửi", VietnameseTelexEngine.transform("guwir"))
        assertEquals("chiều", VietnameseTelexEngine.transform("chieeuf"))
    }

    @Test
    fun englishAndTechWordsStayIntact() {
        val englishWords = listOf(
            "antigravity", "android", "server", "browser", "world", "windows",
            "tool", "book", "google", "format", "firefox", "testing", "discord",
            "github", "genshin", "keyboard", "update",
            "part", "sort", "port", "art", "cart", "smart", "start", "short",
            "sport", "report", "support", "press", "stress", "script", "stream",
            "spring", "strong", "screen", "status", "system", "software",
            "hardware", "developer", "design", "main", "mail",
            "rain", "wait", "audio", "auto", "youtube", "build", "coin", "point",
            "voice", "email", "play", "bro", "wifi", "chat", "link", "file",
            "video", "model", "token", "prompt", "online",
            "minecraft", "valorant",
        )
        for (word in englishWords) {
            assertEquals("Expected English word '$word' untouched", word, VietnameseTelexEngine.transform(word))
        }
    }

    @Test
    fun abbreviationsAndExistingWordReEditing() {
        assertEquals("đc", VietnameseTelexEngine.transform("ddc"))
        assertEquals("đk", VietnameseTelexEngine.transform("ddk"))
        assertEquals("đt", VietnameseTelexEngine.transform("ddt"))

        val c = TelexComposer()
        c.attachExistingWord("Đây")
        assertEquals("Đấy", c.appendChar('s', true))

        c.attachExistingWord("la")
        assertEquals("là", c.appendChar('f', true))

        c.attachExistingWord("ung")
        assertEquals("ưng", c.appendChar('w', true))
        assertEquals("ứng", c.appendChar('s', true))

        c.attachExistingWord("ứng")
        assertEquals("ừng", c.appendChar('f', true))

        c.attachExistingWord("ứng")
        assertEquals("ưng", c.appendChar('z', true))

        c.attachExistingWord("ban")
        assertEquals("bạn", c.appendChar('j', true))

        c.attachExistingWord("viet")
        assertEquals("viêt", c.appendChar('e', true))
        assertEquals("việt", c.appendChar('j', true))

        c.attachExistingWord("antigravity")
        assertEquals("antigravitys", c.appendChar('s', true))
    }

    @Test
    fun delayedModifiersAfterFullWord() {
        val cases = listOf(
            "nuongw" to "nương",
            "nuongws" to "nướng",
            "nuongsw" to "nướng",
            "nuongwf" to "nường",
            "nuongfw" to "nường",
            "duongwfd" to "đường",
            "duongdwf" to "đường",
            "muaw" to "mưa",
            "chuaw" to "chưa",
            "cuawr" to "cửa",
            "suawx" to "sữa",
            "nuawx" to "nữa",
            "tuanaf" to "tuần",
            "xuana" to "xuân",
            "chuanar" to "chuẩn",
            "thuanaj" to "thuận",
            "luataj" to "luật",
            "xuatas" to "xuất",
            "thuee" to "thuê",
            "hueej" to "huệ",
            "keue" to "kêu",
            "neues" to "nếu",
            "deuedf" to "đều",
            "luuw" to "lưu",
            "cuuws" to "cứu",
            "buonof" to "buồn",
            "nguoiwf" to "người",
            "nguoifw" to "người",
            "nghienge" to "nghiêng",
            "chuyenej" to "chuyện",
            "tienges" to "tiếng",
            "khongo" to "không",
            "quanw" to "quăn",
            "hoacwj" to "hoặc",
        )
        for ((input, expected) in cases) {
            assertEquals("Delayed modifier failed for '$input'", expected, VietnameseTelexEngine.transform(input))
        }
    }

    @Test
    fun singleAndDoubleWUoHornParityAndEnglishWo() {
        val cases = listOf(
            "duwocj" to "dược",
            "dduwocj" to "được",
            "dduwowcj" to "được",
            "nguwoif" to "người",
            "truwongf" to "trường",
            "truowngf" to "trường",
            "truwowngf" to "trường",
            "huwou" to "hươu",
            "muwonj" to "mượn",
            "uwow" to "ươ",
            "uwoww" to "uow",
            "thuowng" to "thương",
            "thuongw" to "thương",
            "two" to "two",
            "world" to "world",
            "network" to "network",
            "sword" to "sword",
            "wo" to "wo",
        )
        for ((input, expected) in cases) {
            assertEquals("Expected '$input' -> '$expected'", expected, VietnameseTelexEngine.transform(input))
        }
    }

    @Test
    fun shouldReattachExistingWordChecks() {
        assertFalse(VietnameseTelexEngine.shouldReattachExistingWord("", 's'))
        assertFalse(VietnameseTelexEngine.shouldReattachExistingWord("abc1", 's'))
        assertTrue(VietnameseTelexEngine.shouldReattachExistingWord("đồng", 's'))
        assertTrue(VietnameseTelexEngine.shouldReattachExistingWord("la", 'f'))
        assertTrue(VietnameseTelexEngine.shouldReattachExistingWord("truowng", 'f'))
        assertTrue(VietnameseTelexEngine.shouldReattachExistingWord("ung", 'w'))
        assertFalse(VietnameseTelexEngine.shouldReattachExistingWord("antigravity", 's'))
        assertFalse(VietnameseTelexEngine.shouldReattachExistingWord("world", 's'))
        assertFalse(VietnameseTelexEngine.shouldReattachExistingWord("server", 's'))
    }

    @Test
    fun rebalanceAfterDropLastCases() {
        assertEquals("đồn", VietnameseTelexEngine.rebalanceAfterDropLast("đồng"))
        assertEquals("đồ", VietnameseTelexEngine.rebalanceAfterDropLast("đồn"))
        assertEquals("đ", VietnameseTelexEngine.rebalanceAfterDropLast("đồ"))
        assertEquals("", VietnameseTelexEngine.rebalanceAfterDropLast("đ"))
        assertEquals("toá", VietnameseTelexEngine.rebalanceAfterDropLast("toán"))
        assertEquals("hoà", VietnameseTelexEngine.rebalanceAfterDropLast("hoàn"))
        assertEquals("đôn", VietnameseTelexEngine.rebalanceAfterDropLast("đônh"))
        assertEquals("thu", VietnameseTelexEngine.rebalanceAfterDropLast("thuê"))
    }

    @Test
    fun telexComposerBackspaceDeletesVisibleChar() {
        val c = TelexComposer()
        for (ch in "ddoongf") c.appendChar(ch, true)
        assertEquals("đồng", c.currentText(true))
        assertEquals("đồn", c.backspace(true))
        assertEquals("đồ", c.backspace(true))
        assertEquals("đ", c.backspace(true))
        assertNull(c.backspace(true))
        assertTrue(c.isEmpty)

        for (ch in "ddoonh") c.appendChar(ch, true)
        assertEquals("đônh", c.currentText(true))
        assertEquals("đôn", c.backspace(true))
        assertEquals("đông", c.appendChar('g', true))
        assertEquals("đồng", c.appendChar('f', true))

        c.reset()
        for (ch in "thuee") c.appendChar(ch, true)
        assertEquals("thuê", c.currentText(true))
        assertEquals("thu", c.backspace(true))

        // Non-Telex mode keeps raw 1-char deletion
        c.reset()
        for (ch in "abc") c.appendChar(ch, false)
        assertEquals("ab", c.backspace(false))
        assertEquals("a", c.backspace(false))
        assertNull(c.backspace(false))
    }

    @Test
    fun doubleTapToneUndoMatchesStandardTelex() {
        val cases = listOf(
            "Neff" to "Nef",
            "Neffer" to "Nefer",
            "neff" to "nef",
            "neffer" to "nefer",
            "neffr" to "nefr",
            "neffrr" to "nefrr",
            "caff" to "caf",
            "caffe" to "cafe",
            "herro" to "hero",
            "sorra" to "sora",
            "vissa" to "visa",
            "tess" to "tes",
            "tesst" to "test",
            "cofffee" to "coffee",
            "offfer" to "offer",
            "offfline" to "offline",
            "passsword" to "password",
            "errror" to "error",
        )
        for ((input, expected) in cases) {
            assertEquals("Standard Telex undo failed for '$input'", expected, VietnameseTelexEngine.transform(input))
        }
    }
}
