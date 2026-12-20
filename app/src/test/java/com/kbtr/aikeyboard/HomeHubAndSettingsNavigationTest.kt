package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ai.LanguageCatalog
import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.data.CustomThemePreset
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.data.OnlineProvider
import com.kbtr.aikeyboard.data.TypingLayoutMode
import com.kbtr.aikeyboard.ui.HomeHubSummaryFormatter
import com.kbtr.aikeyboard.ui.isKbtrReady
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHubAndSettingsNavigationTest {

    @Test
    fun settingsDestinationsContainHomePlusSixSubScreens() {
        val entries = SettingsDestination.entries
        assertEquals(7, entries.size)
        assertEquals(SettingsDestination.HOME, entries.first())
        assertEquals(
            listOf(
                SettingsDestination.LANGUAGES,
                SettingsDestination.ONLINE_AI,
                SettingsDestination.OFFLINE_MODEL,
                SettingsDestination.THEME,
                SettingsDestination.LAYOUT_AND_UTILITIES,
                SettingsDestination.PLAYGROUND,
            ),
            entries.drop(1),
        )
        entries.forEach { dest ->
            assertTrue("titleVi must not be blank for $dest", dest.titleVi.isNotBlank())
        }
    }

    @Test
    fun setupBannerReadinessRequiresAllThreePermissions() {
        assertTrue(isKbtrReady(imeEnabled = true, imeSelected = true, a11yEnabled = true))
        assertFalse(isKbtrReady(imeEnabled = false, imeSelected = true, a11yEnabled = true))
        assertFalse(isKbtrReady(imeEnabled = true, imeSelected = false, a11yEnabled = true))
        assertFalse(isKbtrReady(imeEnabled = true, imeSelected = true, a11yEnabled = false))
        assertFalse(isKbtrReady(imeEnabled = false, imeSelected = false, a11yEnabled = true))
        assertFalse(isKbtrReady(imeEnabled = false, imeSelected = true, a11yEnabled = false))
        assertFalse(isKbtrReady(imeEnabled = true, imeSelected = false, a11yEnabled = false))
        assertFalse(isKbtrReady(imeEnabled = false, imeSelected = false, a11yEnabled = false))
    }

    @Test
    fun homeHubFormatterOutputsAllSixCategorizedRows() {
        val rows = HomeHubSummaryFormatter.formatAll(KbtrSettings(), ModelLoadState.UNLOADED)
        assertEquals(6, rows.size)
        assertEquals(
            listOf(
                SettingsDestination.LANGUAGES,
                SettingsDestination.ONLINE_AI,
                SettingsDestination.OFFLINE_MODEL,
                SettingsDestination.THEME,
                SettingsDestination.LAYOUT_AND_UTILITIES,
                SettingsDestination.PLAYGROUND,
            ),
            rows.map { it.destination },
        )
        rows.forEach { row ->
            assertTrue(row.title.isNotBlank())
            assertTrue(row.subtitle.isNotBlank())
        }
    }

    @Test
    fun formatsLanguagesSummaryAcrossLayoutsAndTargets() {
        val viDefault = KbtrSettings()
        val s1 = HomeHubSummaryFormatter.formatLanguagesSummary(viDefault)
        assertTrue(s1.contains("VI Telex"))
        assertTrue(s1.contains("Theo đối phương"))
        assertTrue(s1.contains(TranslationTone.NATURAL_CHAT.shortLabel))

        val enPolite = KbtrSettings(
            typingLayoutMode = TypingLayoutMode.ENGLISH_US,
            targetLanguage = "ja",
            tone = TranslationTone.POLITE_WORK,
        )
        val s2 = HomeHubSummaryFormatter.formatLanguagesSummary(enPolite)
        assertTrue(s2.contains("EN"))
        assertTrue(s2.contains("Tiếng Nhật"))
        assertTrue(s2.contains(TranslationTone.POLITE_WORK.shortLabel))

        val zhCustom = KbtrSettings(
            typingLayoutMode = TypingLayoutMode.CHINESE_PINYIN,
            targetLanguage = LanguageCatalog.CUSTOM_CODE,
            customLanguage = "Tiếng Quảng Đông",
            tone = TranslationTone.CLOSE_FRIEND,
        )
        val s3 = HomeHubSummaryFormatter.formatLanguagesSummary(zhCustom)
        assertTrue(s3.contains("简体中文 Pinyin"))
        assertTrue(s3.contains("Tiếng Quảng Đông"))
        assertTrue(s3.contains(TranslationTone.CLOSE_FRIEND.shortLabel))
    }

    @Test
    fun formatsOnlineAiSummaryWithKeyPresence() {
        val noKey = KbtrSettings(
            engineMode = EngineMode.HYBRID,
            onlineProvider = OnlineProvider.GEMINI,
            geminiApiKey = "",
        )
        val s1 = HomeHubSummaryFormatter.formatOnlineAiSummary(noKey)
        assertTrue(s1.contains(EngineMode.HYBRID.labelVi))
        assertTrue(s1.contains(OnlineProvider.GEMINI.label))
        assertTrue(s1.contains("Chưa có Key"))

        val withKey = KbtrSettings(
            engineMode = EngineMode.ONLINE,
            onlineProvider = OnlineProvider.GROQ,
            groqApiKey = "gsk_test_123",
        )
        val s2 = HomeHubSummaryFormatter.formatOnlineAiSummary(withKey)
        assertTrue(s2.contains(EngineMode.ONLINE.labelVi))
        assertTrue(s2.contains(OnlineProvider.GROQ.label))
        assertTrue(s2.contains("Đã có Key"))
    }

    @Test
    fun formatsOfflineModelSummaryAcrossLoadStatesAndIdleUnload() {
        val unloaded = KbtrSettings()
        val s1 = HomeHubSummaryFormatter.formatOfflineModelSummary(unloaded, ModelLoadState.UNLOADED)
        assertTrue(s1.contains("Chưa chọn model"))
        assertTrue(s1.contains("Chưa nạp"))
        assertTrue(s1.contains("20p"))

        val ready = KbtrSettings(
            activeOfflineModelName = "Qwen3-1.7B-Q4_0.gguf",
            autoUnloadMinutes = 30,
        )
        val s2 = HomeHubSummaryFormatter.formatOfflineModelSummary(ready, ModelLoadState.READY)
        assertTrue(s2.contains("Qwen3-1.7B-Q4_0.gguf"))
        assertTrue(s2.contains("Đã nạp RAM"))
        assertTrue(s2.contains("30p"))

        val loadingNoUnload = ready.copy(autoUnloadMinutes = 0)
        val s3 = HomeHubSummaryFormatter.formatOfflineModelSummary(loadingNoUnload, ModelLoadState.LOADING)
        assertTrue(s3.contains("Đang nạp..."))
        assertTrue(s3.contains("Không tắt"))

        val errorState = HomeHubSummaryFormatter.formatOfflineModelSummary(ready, ModelLoadState.ERROR)
        assertTrue(errorState.contains("Lỗi nạp"))
    }

    @Test
    fun formatsThemeSummaryForAutoBuiltInCustomAndWallpaper() {
        val autoTheme = KbtrSettings(themePresetId = KeyboardThemePresets.AUTO_SYSTEM_ID)
        assertEquals("Theo hệ thống", HomeHubSummaryFormatter.formatThemeSummary(autoTheme))

        val builtIn = KbtrSettings(themePresetId = "sakura")
        assertEquals("Hoa Anh Đào", HomeHubSummaryFormatter.formatThemeSummary(builtIn))

        val customPreset = CustomThemePreset(
            id = "user_1",
            name = "My Neon",
            bgStartColor = 0,
            bgEndColor = 0,
            keyColor = 0,
            keyTextColor = 0,
            accentColor = 0,
            keyOpacityPercent = 90,
            keyGapDp = 2,
            keyCornerRadiusDp = 8,
            showKeyBorders = false,
            bgOverlayPercent = 30,
        )
        val userTheme = KbtrSettings(
            themePresetId = "user_1",
            customThemes = listOf(customPreset),
            themeWallpaperPath = "/data/user/0/com.kbtr.aikeyboard/files/kbtr_theme/wallpaper.jpg",
        )
        assertEquals("My Neon • Ảnh nền", HomeHubSummaryFormatter.formatThemeSummary(userTheme))

        val adHoc = KbtrSettings(themePresetId = "custom", themeWallpaperPath = "")
        assertEquals("Tùy chỉnh", HomeHubSummaryFormatter.formatThemeSummary(adHoc))
    }

    @Test
    fun formatsLayoutAndUtilitiesAndPlaygroundSummaries() {
        val defaultLayout = KbtrSettings(
            keyboardHeightPercent = 112,
            oneHandedMode = OneHandedMode.OFF,
            clipboardEnabled = true,
        )
        assertEquals(
            "Cao 112% • Một tay: Tắt • Clipboard: Bật",
            HomeHubSummaryFormatter.formatLayoutAndUtilitiesSummary(defaultLayout),
        )

        val leftOff = KbtrSettings(
            keyboardHeightPercent = 100,
            oneHandedMode = OneHandedMode.LEFT,
            clipboardEnabled = false,
        )
        assertEquals(
            "Cao 100% • Một tay: Trái • Clipboard: Tắt",
            HomeHubSummaryFormatter.formatLayoutAndUtilitiesSummary(leftOff),
        )

        val rightOn = KbtrSettings(
            keyboardHeightPercent = 120,
            oneHandedMode = OneHandedMode.RIGHT,
            clipboardEnabled = true,
        )
        assertEquals(
            "Cao 120% • Một tay: Phải • Clipboard: Bật",
            HomeHubSummaryFormatter.formatLayoutAndUtilitiesSummary(rightOn),
        )

        assertTrue(HomeHubSummaryFormatter.formatPlaygroundSummary().isNotBlank())
    }
}
