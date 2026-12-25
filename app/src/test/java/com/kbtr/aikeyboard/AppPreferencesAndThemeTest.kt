package com.kbtr.aikeyboard

import com.kbtr.aikeyboard.ai.HuggingFaceModelDownloader
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.CustomThemePreset
import com.kbtr.aikeyboard.data.CustomThemeSerializer
import com.kbtr.aikeyboard.data.EmojiSizingConfig
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.InMemoryKeyValueStore
import com.kbtr.aikeyboard.data.KbtrSettingsBounds
import com.kbtr.aikeyboard.data.KeyFontStyle
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.KeyboardThemeResolver
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.data.OnlineProvider
import com.kbtr.aikeyboard.data.TypingLayoutCycler
import com.kbtr.aikeyboard.data.TypingLayoutMode
import com.kbtr.aikeyboard.ime.ToolbarCustomizationPolicy
import com.kbtr.aikeyboard.ime.ToolbarToolId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException

class AppPreferencesAndThemeTest {

    @Test
    fun clampsLongPressFontSizeEmojiLevelAndStrengthBounds() {
        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)

        prefs.setLongPressDelayMs(50)
        assertEquals(150, prefs.settings.value.longPressDelayMs)
        prefs.setLongPressDelayMs(999)
        assertEquals(500, prefs.settings.value.longPressDelayMs)
        prefs.setLongPressDelayMs(280)
        assertEquals(280, prefs.settings.value.longPressDelayMs)

        prefs.setKeyFontSizePercent(40)
        assertEquals(80, prefs.settings.value.keyFontSizePercent)
        prefs.setKeyFontSizePercent(200)
        assertEquals(130, prefs.settings.value.keyFontSizePercent)
        prefs.setKeyFontSizePercent(112)
        assertEquals(112, prefs.settings.value.keyFontSizePercent)

        prefs.setEmojiSizeLevel(-3)
        assertEquals(0, prefs.settings.value.emojiSizeLevel)
        assertEquals(10, EmojiSizingConfig.forLevel(-3).columns)
        prefs.setEmojiSizeLevel(12)
        assertEquals(4, prefs.settings.value.emojiSizeLevel)
        assertEquals(6, EmojiSizingConfig.forLevel(12).columns)
        assertEquals(8, EmojiSizingConfig.forLevel(2).columns)

        prefs.setKeypressSoundVolumePercent(-42)
        assertEquals(-1, prefs.settings.value.keypressSoundVolumePercent)
        prefs.setKeypressSoundVolumePercent(145)
        assertEquals(100, prefs.settings.value.keypressSoundVolumePercent)

        prefs.setHapticStrengthPercent(-5)
        assertEquals(-1, prefs.settings.value.hapticStrengthPercent)
        prefs.setHapticStrengthPercent(75)
        assertEquals(75, prefs.settings.value.hapticStrengthPercent)

        assertEquals(150, KbtrSettingsBounds.clampLongPressDelayMs(0))
        assertEquals(500, KbtrSettingsBounds.clampLongPressDelayMs(1000))
        assertEquals(80, KbtrSettingsBounds.clampKeyFontSizePercent(10))
        assertEquals(130, KbtrSettingsBounds.clampKeyFontSizePercent(250))
        assertEquals(0, KbtrSettingsBounds.clampEmojiSizeLevel(-1))
        assertEquals(4, KbtrSettingsBounds.clampEmojiSizeLevel(9))
    }

    @Test
    fun cyclesTypingLayoutsAndFallsBackWhenPinyinDisabled() {
        assertEquals(TypingLayoutMode.ENGLISH_US, TypingLayoutCycler.nextMode(TypingLayoutMode.VIETNAMESE_TELEX, chinesePinyinEnabled = true))
        assertEquals(TypingLayoutMode.CHINESE_PINYIN, TypingLayoutCycler.nextMode(TypingLayoutMode.ENGLISH_US, chinesePinyinEnabled = true))
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, TypingLayoutCycler.nextMode(TypingLayoutMode.CHINESE_PINYIN, chinesePinyinEnabled = true))

        assertEquals(TypingLayoutMode.ENGLISH_US, TypingLayoutCycler.nextMode(TypingLayoutMode.VIETNAMESE_TELEX, chinesePinyinEnabled = false))
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, TypingLayoutCycler.nextMode(TypingLayoutMode.ENGLISH_US, chinesePinyinEnabled = false))
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, TypingLayoutCycler.nextMode(TypingLayoutMode.CHINESE_PINYIN, chinesePinyinEnabled = false))

        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, prefs.settings.value.typingLayoutMode)
        assertTrue(prefs.settings.value.telexEnabled)

        prefs.cycleTypingLayoutMode()
        assertEquals(TypingLayoutMode.ENGLISH_US, prefs.settings.value.typingLayoutMode)
        assertFalse(prefs.settings.value.telexEnabled)

        prefs.cycleTypingLayoutMode()
        assertEquals(TypingLayoutMode.CHINESE_PINYIN, prefs.settings.value.typingLayoutMode)
        assertFalse(prefs.settings.value.telexEnabled)

        // Disabling Chinese Pinyin while active falls back cleanly out of CHINESE_PINYIN
        prefs.setChinesePinyinEnabled(false)
        assertFalse(prefs.settings.value.chinesePinyinEnabled)
        assertEquals(TypingLayoutMode.ENGLISH_US, prefs.settings.value.typingLayoutMode)

        // Trying to select CHINESE_PINYIN while disabled normalizes to fallback (telexEnabled=true -> VIETNAMESE_TELEX)
        prefs.setTelexEnabled(true)
        prefs.setTypingLayoutMode(TypingLayoutMode.CHINESE_PINYIN)
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, prefs.settings.value.typingLayoutMode)
        assertTrue(prefs.settings.value.telexEnabled)
    }

    @Test
    fun customThemeSerializerRoundtripsAndRecoversFromCorruptJson() {
        val sample = listOf(
            CustomThemePreset(
                id = "user_1",
                name = "Sunset Copy",
                bgStartColor = 0xFF112233.toInt(),
                bgEndColor = 0xFF445566.toInt(),
                keyColor = 0xFF223344.toInt(),
                keyTextColor = 0xFFFFFFFF.toInt(),
                accentColor = 0xFF00AAFF.toInt(),
                keyOpacityPercent = 85,
                keyGapDp = 3,
                keyCornerRadiusDp = 12,
                showKeyBorders = true,
                bgOverlayPercent = 25,
                wallpaperPath = "/data/user/0/com.kbtr.aikeyboard/files/kbtr_theme/custom_user_1.jpg",
                createdAtMs = 1_700_000_000_000L,
            ),
        )
        val encoded = CustomThemeSerializer.encode(sample)
        assertEquals(sample, CustomThemeSerializer.decode(encoded))

        assertTrue(CustomThemeSerializer.decode(null).isEmpty())
        assertTrue(CustomThemeSerializer.decode("   ").isEmpty())
        assertTrue(CustomThemeSerializer.decode("{corrupt json").isEmpty())
        assertTrue(CustomThemeSerializer.decode("[123, 456]").isEmpty())

        // Unknown keys in serialized payload are safely ignored
        val withExtraField = encoded.replace("\"createdAtMs\":", "\"futureField\":42,\"createdAtMs\":")
        assertEquals(sample, CustomThemeSerializer.decode(withExtraField))

        // Corrupt JSON pre-stored in preferences recovers gracefully without crashing
        val store = InMemoryKeyValueStore()
        store.edit().putString("custom_themes", "not-valid-json").apply()
        val prefs = AppPreferences.createForTesting(store)
        assertTrue(prefs.settings.value.customThemes.isEmpty())
    }

    @Test
    fun customThemesSaveApplyDeleteAndAutoSystemResolutionWork() {
        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)

        prefs.setThemeBgColors(0xFF101010.toInt(), 0xFF202020.toInt())
        prefs.setThemeKeyOpacityPercent(70)
        val saved = prefs.saveCurrentAsCustomTheme(
            name = "  My Midnight  ",
            copiedWallpaperPath = "/tmp/wp1.jpg",
        )
        assertEquals("My Midnight", saved.name)
        assertEquals(1, prefs.settings.value.customThemes.size)
        assertEquals(saved.id, prefs.settings.value.themePresetId)

        // Switching to auto_system clears wallpaper and resolves to midnight (dark) / frosted_light (light)
        prefs.applyAutoSystemTheme()
        assertEquals(KeyboardThemePresets.AUTO_SYSTEM_ID, prefs.settings.value.themePresetId)
        assertEquals("", prefs.settings.value.themeWallpaperPath)

        val darkResolved = KeyboardThemeResolver.resolve(prefs.settings.value, isSystemDark = true)
        val midnight = KeyboardThemePresets.findById("midnight")!!
        assertEquals(midnight.bgStartColor, darkResolved.bgStartColor)
        assertEquals(midnight.keyColor, darkResolved.keyColor)
        assertEquals(midnight.keyTextColor, darkResolved.keyTextColor)
        assertEquals("", darkResolved.wallpaperPath)

        val lightResolved = KeyboardThemeResolver.resolve(prefs.settings.value, isSystemDark = false)
        val frosted = KeyboardThemePresets.findById("frosted_light")!!
        assertEquals(frosted.bgStartColor, lightResolved.bgStartColor)
        assertEquals(frosted.keyColor, lightResolved.keyColor)
        assertEquals(frosted.keyTextColor, lightResolved.keyTextColor)

        // Re-applying saved custom theme restores its colors and wallpaper
        prefs.applyCustomTheme(saved)
        val customResolved = KeyboardThemeResolver.resolve(prefs.settings.value, isSystemDark = false)
        assertEquals(0xFF101010.toInt(), customResolved.bgStartColor)
        assertEquals(70, customResolved.keyOpacityPercent)
        assertEquals("/tmp/wp1.jpg", customResolved.wallpaperPath)

        // Deleting active custom theme resets themePresetId to "custom"
        prefs.deleteCustomTheme(saved.id)
        assertTrue(prefs.settings.value.customThemes.isEmpty())
        assertEquals("custom", prefs.settings.value.themePresetId)
    }

    @Test
    fun legacyTelexMigrationAndCorruptEnumsRecoverCleanly() {
        val storeOff = InMemoryKeyValueStore()
        storeOff.edit().putBoolean("telex_enabled", false).apply()
        val prefsOff = AppPreferences.createForTesting(storeOff)
        assertEquals(TypingLayoutMode.ENGLISH_US, prefsOff.settings.value.typingLayoutMode)
        assertFalse(prefsOff.settings.value.telexEnabled)

        val storeOn = InMemoryKeyValueStore()
        storeOn.edit().putBoolean("telex_enabled", true).apply()
        val prefsOn = AppPreferences.createForTesting(storeOn)
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, prefsOn.settings.value.typingLayoutMode)
        assertTrue(prefsOn.settings.value.telexEnabled)

        val corruptStore = InMemoryKeyValueStore()
        corruptStore.edit()
            .putString("engine_mode", "UNKNOWN_ENGINE")
            .putString("online_provider", "UNKNOWN_PROVIDER")
            .putString("tone", "UNKNOWN_TONE")
            .putString("typing_layout_mode", "GARBAGE_MODE")
            .putString("key_font_style", "COMIC_SANS")
            .putString("one_handed_mode", "UPSIDE_DOWN")
            .apply()
        val recovered = AppPreferences.createForTesting(corruptStore)
        assertEquals(EngineMode.HYBRID, recovered.settings.value.engineMode)
        assertEquals(OnlineProvider.GEMINI, recovered.settings.value.onlineProvider)
        assertEquals(TranslationTone.NATURAL_CHAT, recovered.settings.value.tone)
        assertEquals(TypingLayoutMode.VIETNAMESE_TELEX, recovered.settings.value.typingLayoutMode)
        assertEquals(KeyFontStyle.DEFAULT, recovered.settings.value.keyFontStyle)
        assertEquals(OneHandedMode.OFF, recovered.settings.value.oneHandedMode)
    }

    @Test
    fun customThemesEnforce12PresetCapAutoNumberingAndInactiveDeletion() {
        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)

        val first = prefs.saveCurrentAsCustomTheme(name = "   ")
        assertEquals("Giao diện #1", first.name)

        var latest = first
        for (i in 2..13) {
            latest = prefs.saveCurrentAsCustomTheme(name = if (i == 2) "" else "Theme $i")
            if (i == 2) assertEquals("Giao diện #2", latest.name)
        }
        assertEquals(12, prefs.settings.value.customThemes.size)
        assertEquals("Theme 13", prefs.settings.value.customThemes.first().name)
        assertFalse(prefs.settings.value.customThemes.any { it.id == first.id })

        // Deleting an inactive custom theme keeps active themePresetId intact
        val inactive = prefs.settings.value.customThemes.last()
        assertEquals(latest.id, prefs.settings.value.themePresetId)
        prefs.deleteCustomTheme(inactive.id)
        assertEquals(11, prefs.settings.value.customThemes.size)
        assertEquals(latest.id, prefs.settings.value.themePresetId)
    }

    @Test
    fun v17OfflineDefaultsAndThreadBoundsAreApplied() {
        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)

        val defaults = prefs.settings.value
        assertEquals(6, defaults.offlineThreads)
        assertEquals(2048, defaults.offlineContextSize)
        assertEquals(20, defaults.autoUnloadMinutes)
        assertEquals("", defaults.offlineModelTreeUri)
        assertTrue(defaults.prewarmOfflineOnStartup)
        assertTrue(defaults.offlineAutoTranslate)

        // Thread bounds clamped strictly to 2..8
        prefs.setOfflineThreads(1)
        assertEquals(2, prefs.settings.value.offlineThreads)
        prefs.setOfflineThreads(0)
        assertEquals(2, prefs.settings.value.offlineThreads)
        prefs.setOfflineThreads(16)
        assertEquals(8, prefs.settings.value.offlineThreads)
        prefs.setOfflineThreads(4)
        assertEquals(4, prefs.settings.value.offlineThreads)

        // Pre-stored out-of-bounds threads are also clamped on load
        val legacyThreadStore = InMemoryKeyValueStore()
        legacyThreadStore.edit().putInt("offline_threads", 1).apply()
        assertEquals(2, AppPreferences.createForTesting(legacyThreadStore).settings.value.offlineThreads)

        // New v1.7 setters update settings cleanly
        prefs.setOfflineModelTreeUri("  content://com.android.externalstorage.documents/tree/primary%3AKbtrModels  ")
        assertEquals("content://com.android.externalstorage.documents/tree/primary%3AKbtrModels", prefs.settings.value.offlineModelTreeUri)

        prefs.setPrewarmOfflineOnStartup(false)
        assertFalse(prefs.settings.value.prewarmOfflineOnStartup)

        prefs.setOfflineAutoTranslate(false)
        assertFalse(prefs.settings.value.offlineAutoTranslate)
    }

    @Test
    fun v17AutoUnloadMigrationConverts10To20IdempotentlyAndPreservesCustomChoices() {
        // Unmodified v1.6 install with auto_unload_min = 10 migrates to 20
        val v16Store = InMemoryKeyValueStore()
        v16Store.edit().putInt("auto_unload_min", 10).apply()
        val migratedPrefs = AppPreferences.createForTesting(v16Store)
        assertEquals(20, migratedPrefs.settings.value.autoUnloadMinutes)
        assertTrue(v16Store.getBoolean("migrated_v17_offline_defaults", false))

        // Idempotency: once migrated flag is set, explicit user changes (even to 30 or 0 or 10) are not overwritten on reload
        migratedPrefs.setAutoUnloadMinutes(30)
        assertEquals(30, AppPreferences.createForTesting(v16Store).settings.value.autoUnloadMinutes)

        migratedPrefs.setAutoUnloadMinutes(10)
        assertEquals(10, AppPreferences.createForTesting(v16Store).settings.value.autoUnloadMinutes)

        // Existing custom v1.6 choice (e.g. 30 or 0) is preserved during initial v1.7 migration
        val customStore = InMemoryKeyValueStore()
        customStore.edit().putInt("auto_unload_min", 0).apply()
        val preservedPrefs = AppPreferences.createForTesting(customStore)
        assertEquals(0, preservedPrefs.settings.value.autoUnloadMinutes)
        assertTrue(customStore.getBoolean("migrated_v17_offline_defaults", false))
    }

    @Test
    fun v18OfflineContextMigrationUpgrades512To2048Idempotently() {
        val legacyStore = InMemoryKeyValueStore()
        legacyStore.edit().putInt("offline_ctx", 512).apply()
        val migrated = AppPreferences.createForTesting(legacyStore)
        assertEquals(2048, migrated.settings.value.offlineContextSize)
        assertTrue(legacyStore.getBoolean("migrated_v18_offline_ctx_2048", false))

        // After migration, an explicit user choice of 512 or 1024 must be respected
        migrated.setOfflineContextSize(512)
        assertEquals(512, AppPreferences.createForTesting(legacyStore).settings.value.offlineContextSize)

        val customCtxStore = InMemoryKeyValueStore()
        customCtxStore.edit().putInt("offline_ctx", 4096).apply()
        assertEquals(4096, AppPreferences.createForTesting(customCtxStore).settings.value.offlineContextSize)
    }

    @Test
    fun safAppendResumeFallbackTriggersOnlyForOpenOutputStreamFailureWhenResumed() {
        assertTrue(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, UnsupportedOperationException("no wa")))
        assertTrue(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, IllegalArgumentException("bad mode")))
        assertTrue(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, IOException("null stream")))
        assertTrue(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, FileNotFoundException("no append")))
        assertTrue(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, SecurityException("denied")))

        assertFalse(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(false, IOException("write error")))
        assertFalse(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(false, UnsupportedOperationException("bad")))
        assertFalse(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, CancellationException("cancelled")))
        assertFalse(HuggingFaceModelDownloader.shouldFallbackFromAppendResume(true, IllegalStateException("other")))
    }

    @Test
    fun pinnedToolbarToolsPersistResetAndRecoverFromCorruptValues() {
        val store = InMemoryKeyValueStore()
        val prefs = AppPreferences.createForTesting(store)

        assertEquals(ToolbarCustomizationPolicy.DEFAULT_PINNED, prefs.settings.value.pinnedToolbarTools)

        val custom = listOf(
            ToolbarToolId.EMOJI,
            ToolbarToolId.ONE_HANDED,
            ToolbarToolId.RESIZE,
            ToolbarToolId.THEME,
        )
        prefs.setPinnedToolbarTools(custom)
        assertEquals(custom, prefs.settings.value.pinnedToolbarTools)
        assertEquals(custom, AppPreferences.createForTesting(store).settings.value.pinnedToolbarTools)

        // Reset restores defaults and clears stored override
        prefs.resetPinnedToolbarTools()
        assertEquals(ToolbarCustomizationPolicy.DEFAULT_PINNED, prefs.settings.value.pinnedToolbarTools)
        assertFalse(store.contains("pinned_toolbar_tools"))

        // Corrupt pre-stored string recovers to defaults
        val corruptStore = InMemoryKeyValueStore()
        corruptStore.edit().putString("pinned_toolbar_tools", "bogus_1, bogus_2").apply()
        assertEquals(
            ToolbarCustomizationPolicy.DEFAULT_PINNED,
            AppPreferences.createForTesting(corruptStore).settings.value.pinnedToolbarTools,
        )
    }

    @Test
    fun photoThemeCreationBorderToggleAndAutoPartnerMigrationWork() {
        val store = InMemoryKeyValueStore()
        store.edit().putString("target_lang", "auto_partner").apply()
        val prefs = AppPreferences.createForTesting(store)

        // Legacy auto_partner migrates cleanly to fallbackTargetLanguage ("en")
        assertEquals("en", prefs.settings.value.targetLanguage)

        // Creating a photo theme adds it to customThemes without overwriting active theme yet
        val initialPresetId = prefs.settings.value.themePresetId
        val created = prefs.createCustomPhotoTheme(
            name = "Cherry Blossom",
            wallpaperPath = "/tmp/sakura.jpg",
            showKeyBorders = true,
        )
        assertEquals(initialPresetId, prefs.settings.value.themePresetId)
        assertEquals(1, prefs.settings.value.customThemes.size)
        assertTrue(created.showKeyBorders)
        assertEquals("/tmp/sakura.jpg", created.wallpaperPath)

        // Updating borders before applying persists to customThemes
        val toggled = prefs.updateCustomThemeBorders(created.id, showKeyBorders = false)
        assertFalse(toggled!!.showKeyBorders)
        assertFalse(prefs.settings.value.customThemes.first().showKeyBorders)

        // Applying then toggling borders syncs both active setting and saved custom preset
        prefs.applyCustomTheme(toggled)
        assertEquals(created.id, prefs.settings.value.themePresetId)
        assertFalse(prefs.settings.value.themeShowKeyBorders)
        prefs.updateCustomThemeBorders(created.id, showKeyBorders = true)
        assertTrue(prefs.settings.value.themeShowKeyBorders)
        assertTrue(prefs.settings.value.customThemes.first().showKeyBorders)
    }
}
