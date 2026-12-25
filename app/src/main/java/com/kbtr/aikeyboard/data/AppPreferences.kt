package com.kbtr.aikeyboard.data

import android.content.Context
import android.content.SharedPreferences
import com.kbtr.aikeyboard.ai.LanguageCatalog
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.ime.ToolbarCustomizationPolicy
import com.kbtr.aikeyboard.ime.ToolbarToolId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class EngineMode(val labelVi: String, val descVi: String) {
    HYBRID("Hybrid tự động", "Ưu tiên Online siêu nhanh, mất mạng tự chuyển sang Offline GGUF"),
    ONLINE("Chỉ Online AI", "Dùng Gemini / Groq / OpenAI / DeepSeek (nhanh & chuẩn nhất)"),
    OFFLINE("Chỉ Offline GGUF", "Chạy model llama.cpp ngay trên máy, không cần internet"),
}

enum class OnlineProvider(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val presetModels: List<String>,
    val keyHint: String,
) {
    GEMINI(
        label = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-2.5-flash",
        presetModels = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash"),
        keyHint = "Lấy Free Key tại aistudio.google.com",
    ),
    GROQ(
        label = "Groq (Siêu nhanh)",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        presetModels = listOf("llama-3.3-70b-versatile", "qwen/qwen3-32b", "llama-3.1-8b-instant"),
        keyHint = "Lấy Free Key tại console.groq.com",
    ),
    OPENAI(
        label = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4.1-mini",
        presetModels = listOf("gpt-4.1-mini", "gpt-4o-mini", "gpt-4.1-nano"),
        keyHint = "API Key bắt đầu bằng sk-...",
    ),
    DEEPSEEK(
        label = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        presetModels = listOf("deepseek-chat"),
        keyHint = "Lấy API Key tại platform.deepseek.com",
    ),
    CUSTOM(
        label = "Custom OpenAI URL",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "google/gemini-2.0-flash-001",
        presetModels = listOf("google/gemini-2.0-flash-001", "deepseek/deepseek-chat-v3-0324"),
        keyHint = "Tương thích mọi endpoint /v1/chat/completions",
    ),
}

object KbtrSettingsBounds {
    const val LONG_PRESS_DELAY_MIN_MS = 150
    const val LONG_PRESS_DELAY_MAX_MS = 500
    const val LONG_PRESS_DELAY_DEFAULT_MS = 240

    const val KEY_FONT_SIZE_MIN_PCT = 80
    const val KEY_FONT_SIZE_MAX_PCT = 130
    const val KEY_FONT_SIZE_DEFAULT_PCT = 100

    const val EMOJI_SIZE_LEVEL_MIN = 0
    const val EMOJI_SIZE_LEVEL_MAX = 4
    const val EMOJI_SIZE_LEVEL_DEFAULT = 2

    fun clampLongPressDelayMs(ms: Int): Int =
        ms.coerceIn(LONG_PRESS_DELAY_MIN_MS, LONG_PRESS_DELAY_MAX_MS)

    fun clampKeyFontSizePercent(pct: Int): Int =
        pct.coerceIn(KEY_FONT_SIZE_MIN_PCT, KEY_FONT_SIZE_MAX_PCT)

    fun clampEmojiSizeLevel(level: Int): Int =
        level.coerceIn(EMOJI_SIZE_LEVEL_MIN, EMOJI_SIZE_LEVEL_MAX)

    fun clampVolumeOrStrengthPercent(pct: Int): Int =
        if (pct < 0) -1 else pct.coerceIn(0, 100)
}

data class KbtrSettings(
    val engineMode: EngineMode = EngineMode.HYBRID,
    val onlineProvider: OnlineProvider = OnlineProvider.GEMINI,
    val geminiApiKey: String = "",
    val geminiModel: String = OnlineProvider.GEMINI.defaultModel,
    val groqApiKey: String = "",
    val groqModel: String = OnlineProvider.GROQ.defaultModel,
    val openAiApiKey: String = "",
    val openAiModel: String = OnlineProvider.OPENAI.defaultModel,
    val deepSeekApiKey: String = "",
    val deepSeekModel: String = OnlineProvider.DEEPSEEK.defaultModel,
    val customApiKey: String = "",
    val customBaseUrl: String = OnlineProvider.CUSTOM.defaultBaseUrl,
    val customModel: String = OnlineProvider.CUSTOM.defaultModel,
    val activeOfflineModelPath: String = "",
    val activeOfflineModelName: String = "",
    val offlineThreads: Int = 6,
    val offlineContextSize: Int = 2048,
    val autoUnloadMinutes: Int = 20,
    val targetLanguage: String = "en",
    val fallbackTargetLanguage: String = "en",
    val readingLanguage: String = "vi",
    val customLanguage: String = "",
    val favoriteLanguages: List<String> = LanguageCatalog.DEFAULT_FAVORITES,
    val tone: TranslationTone = TranslationTone.NATURAL_CHAT,
    val personaNote: String = "",
    val telexEnabled: Boolean = true,
    val hapticEnabled: Boolean = true,
    val showNumberRow: Boolean = false,
    val autoCapitalize: Boolean = true,
    val keyboardHeightPercent: Int = 112,
    val keyboardBottomLiftDp: Int = 24,
    val clipboardEnabled: Boolean = true,
    val recentEmojis: List<String> = emptyList(),
    val themePresetId: String = "midnight",
    val themeBgStartColor: Int = 0xFF0F172A.toInt(),
    val themeBgEndColor: Int = 0xFF1E1B4B.toInt(),
    val themeKeyColor: Int = 0xFF1E293B.toInt(),
    val themeKeyTextColor: Int = 0xFFF8FAFC.toInt(),
    val themeAccentColor: Int = 0xFF2563EB.toInt(),
    val themeKeyOpacityPercent: Int = 92,
    val themeKeyGapDp: Int = 2,
    val themeKeyCornerRadiusDp: Int = 8,
    val themeShowKeyBorders: Boolean = false,
    val themeBgOverlayPercent: Int = 30,
    val themeWallpaperPath: String = "",
    val themeWallpaperVersion: Long = 0L,
    val savedTranslateDraft: String = "",
    // v1.6 M1 additions
    val swipeDownForSymbols: Boolean = true,
    val longPressForSymbols: Boolean = true,
    val longPressDelayMs: Int = KbtrSettingsBounds.LONG_PRESS_DELAY_DEFAULT_MS,
    val keyPopupEnabled: Boolean = true,
    val swipeBackspaceDeleteWord: Boolean = true,
    val spacebarCursorControl: Boolean = true,
    val numberRowForPassword: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val autoSpaceAfterPunctuation: Boolean = false,
    val autoReturnAfterApostrophe: Boolean = true,
    val showCommaKey: Boolean = true,
    val showPeriodKey: Boolean = true,
    val keypressSoundEnabled: Boolean = false,
    val keypressSoundVolumePercent: Int = -1,
    val hapticStrengthPercent: Int = -1,
    val keyFontStyle: KeyFontStyle = KeyFontStyle.DEFAULT,
    val keyFontSizePercent: Int = KbtrSettingsBounds.KEY_FONT_SIZE_DEFAULT_PCT,
    val emojiSizeLevel: Int = KbtrSettingsBounds.EMOJI_SIZE_LEVEL_DEFAULT,
    val oneHandedMode: OneHandedMode = OneHandedMode.OFF,
    val chinesePinyinEnabled: Boolean = true,
    val typingLayoutMode: TypingLayoutMode = TypingLayoutMode.VIETNAMESE_TELEX,
    val customThemes: List<CustomThemePreset> = emptyList(),
    // v1.7 M1 additions
    val offlineModelTreeUri: String = "",
    val prewarmOfflineOnStartup: Boolean = true,
    val offlineAutoTranslate: Boolean = true,
    val pinnedToolbarTools: List<ToolbarToolId> = ToolbarCustomizationPolicy.DEFAULT_PINNED,
) {
    fun apiKeyFor(provider: OnlineProvider): String = when (provider) {
        OnlineProvider.GEMINI -> geminiApiKey
        OnlineProvider.GROQ -> groqApiKey
        OnlineProvider.OPENAI -> openAiApiKey
        OnlineProvider.DEEPSEEK -> deepSeekApiKey
        OnlineProvider.CUSTOM -> customApiKey
    }

    fun modelFor(provider: OnlineProvider): String = when (provider) {
        OnlineProvider.GEMINI -> geminiModel.ifBlank { provider.defaultModel }
        OnlineProvider.GROQ -> groqModel.ifBlank { provider.defaultModel }
        OnlineProvider.OPENAI -> openAiModel.ifBlank { provider.defaultModel }
        OnlineProvider.DEEPSEEK -> deepSeekModel.ifBlank { provider.defaultModel }
        OnlineProvider.CUSTOM -> customModel.ifBlank { provider.defaultModel }
    }

    fun hasOnlineApiKey(): Boolean = apiKeyFor(onlineProvider).isNotBlank()

    fun hasOfflineModel(): Boolean = activeOfflineModelPath.isNotBlank()
}

internal interface KeyValueStore {
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun apply()
    }

    fun contains(key: String): Boolean
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun edit(): Editor
    fun registerChangeListener(listener: () -> Unit)
}

internal class SharedPreferencesStore(
    private val prefs: SharedPreferences,
) : KeyValueStore {

    private var changeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun getString(key: String, defValue: String?): String? =
        prefs.getString(key, defValue)

    override fun getInt(key: String, defValue: Int): Int =
        prefs.getInt(key, defValue)

    override fun getLong(key: String, defValue: Long): Long =
        prefs.getLong(key, defValue)

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        prefs.getBoolean(key, defValue)

    override fun edit(): KeyValueStore.Editor {
        val ed = prefs.edit()
        return object : KeyValueStore.Editor {
            override fun putString(key: String, value: String?): KeyValueStore.Editor {
                ed.putString(key, value)
                return this
            }

            override fun putInt(key: String, value: Int): KeyValueStore.Editor {
                ed.putInt(key, value)
                return this
            }

            override fun putLong(key: String, value: Long): KeyValueStore.Editor {
                ed.putLong(key, value)
                return this
            }

            override fun putBoolean(key: String, value: Boolean): KeyValueStore.Editor {
                ed.putBoolean(key, value)
                return this
            }

            override fun remove(key: String): KeyValueStore.Editor {
                ed.remove(key)
                return this
            }

            override fun apply() {
                ed.apply()
            }
        }
    }

    override fun registerChangeListener(listener: () -> Unit) {
        val spListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            listener()
        }
        changeListener = spListener
        prefs.registerOnSharedPreferenceChangeListener(spListener)
    }
}

internal class InMemoryKeyValueStore : KeyValueStore {
    private val data = LinkedHashMap<String, Any?>()
    private val listeners = mutableListOf<() -> Unit>()

    override fun contains(key: String): Boolean = data.containsKey(key)

    override fun getString(key: String, defValue: String?): String? =
        (data[key] as? String) ?: defValue

    override fun getInt(key: String, defValue: Int): Int =
        (data[key] as? Int) ?: defValue

    override fun getLong(key: String, defValue: Long): Long =
        (data[key] as? Long) ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        (data[key] as? Boolean) ?: defValue

    override fun edit(): KeyValueStore.Editor {
        val pending = LinkedHashMap<String, Any?>()
        val removals = LinkedHashSet<String>()
        return object : KeyValueStore.Editor {
            override fun putString(key: String, value: String?): KeyValueStore.Editor {
                removals.remove(key)
                pending[key] = value
                return this
            }

            override fun putInt(key: String, value: Int): KeyValueStore.Editor {
                removals.remove(key)
                pending[key] = value
                return this
            }

            override fun putLong(key: String, value: Long): KeyValueStore.Editor {
                removals.remove(key)
                pending[key] = value
                return this
            }

            override fun putBoolean(key: String, value: Boolean): KeyValueStore.Editor {
                removals.remove(key)
                pending[key] = value
                return this
            }

            override fun remove(key: String): KeyValueStore.Editor {
                pending.remove(key)
                removals.add(key)
                return this
            }

            override fun apply() {
                for (key in removals) data.remove(key)
                data.putAll(pending)
                listeners.forEach { it() }
            }
        }
    }

    override fun registerChangeListener(listener: () -> Unit) {
        listeners.add(listener)
    }
}

class AppPreferences private constructor(
    private val store: KeyValueStore,
) {

    init {
        migrateV17DefaultsIfNeeded()
        migrateV18OfflineContextIfNeeded()
    }

    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<KbtrSettings> = _settings.asStateFlow()

    init {
        store.registerChangeListener {
            _settings.value = loadFromPrefs()
        }
    }

    private fun migrateV17DefaultsIfNeeded() {
        if (store.getBoolean(K_MIGRATED_V17_OFFLINE_DEFAULTS, false)) return
        store.edit().apply {
            if (store.contains(K_AUTO_UNLOAD) && store.getInt(K_AUTO_UNLOAD, 20) == 10) {
                putInt(K_AUTO_UNLOAD, 20)
            }
            putBoolean(K_MIGRATED_V17_OFFLINE_DEFAULTS, true)
        }.apply()
    }

    private fun migrateV18OfflineContextIfNeeded() {
        if (store.getBoolean(K_MIGRATED_V18_CTX_2048, false)) return
        store.edit().apply {
            if (store.contains(K_OFFLINE_CTX) && store.getInt(K_OFFLINE_CTX, 2048) == 512) {
                putInt(K_OFFLINE_CTX, 2048)
            }
            putBoolean(K_MIGRATED_V18_CTX_2048, true)
        }.apply()
    }

    private fun loadFromPrefs(): KbtrSettings {
        val engineMode = runCatching {
            EngineMode.valueOf(store.getString(K_ENGINE_MODE, EngineMode.HYBRID.name)!!)
        }.getOrDefault(EngineMode.HYBRID)

        val provider = runCatching {
            OnlineProvider.valueOf(store.getString(K_ONLINE_PROVIDER, OnlineProvider.GEMINI.name)!!)
        }.getOrDefault(OnlineProvider.GEMINI)

        val tone = runCatching {
            TranslationTone.valueOf(store.getString(K_TONE, TranslationTone.NATURAL_CHAT.name)!!)
        }.getOrDefault(TranslationTone.NATURAL_CHAT)

        val favoritesRaw = store.getString(K_FAVORITES, null)
        val favorites = if (favoritesRaw.isNullOrBlank()) {
            LanguageCatalog.DEFAULT_FAVORITES
        } else {
            favoritesRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }

        val telexEnabled = store.getBoolean(K_TELEX, true)
        val chinesePinyinEnabled = store.getBoolean(K_CHINESE_PINYIN_ENABLED, true)

        val rawLayoutMode = store.getString(K_TYPING_LAYOUT_MODE, null)
        val parsedLayoutMode = if (!store.contains(K_TYPING_LAYOUT_MODE) || rawLayoutMode.isNullOrBlank()) {
            if (telexEnabled) TypingLayoutMode.VIETNAMESE_TELEX else TypingLayoutMode.ENGLISH_US
        } else {
            runCatching { TypingLayoutMode.valueOf(rawLayoutMode) }
                .getOrDefault(if (telexEnabled) TypingLayoutMode.VIETNAMESE_TELEX else TypingLayoutMode.ENGLISH_US)
        }
        val effectiveLayoutMode = TypingLayoutCycler.normalizeMode(
            mode = parsedLayoutMode,
            telexFallback = telexEnabled,
            chinesePinyinEnabled = chinesePinyinEnabled,
        )

        val keyFontStyle = runCatching {
            KeyFontStyle.valueOf(store.getString(K_KEY_FONT_STYLE, KeyFontStyle.DEFAULT.name)!!)
        }.getOrDefault(KeyFontStyle.DEFAULT)

        val oneHandedMode = runCatching {
            OneHandedMode.valueOf(store.getString(K_ONE_HANDED_MODE, OneHandedMode.OFF.name)!!)
        }.getOrDefault(OneHandedMode.OFF)

        val customThemes = CustomThemeSerializer.decode(store.getString(K_CUSTOM_THEMES, null))

        return KbtrSettings(
            engineMode = engineMode,
            onlineProvider = provider,
            geminiApiKey = store.getString(K_GEMINI_KEY, "") ?: "",
            geminiModel = store.getString(K_GEMINI_MODEL, OnlineProvider.GEMINI.defaultModel) ?: OnlineProvider.GEMINI.defaultModel,
            groqApiKey = store.getString(K_GROQ_KEY, "") ?: "",
            groqModel = store.getString(K_GROQ_MODEL, OnlineProvider.GROQ.defaultModel) ?: OnlineProvider.GROQ.defaultModel,
            openAiApiKey = store.getString(K_OPENAI_KEY, "") ?: "",
            openAiModel = store.getString(K_OPENAI_MODEL, OnlineProvider.OPENAI.defaultModel) ?: OnlineProvider.OPENAI.defaultModel,
            deepSeekApiKey = store.getString(K_DEEPSEEK_KEY, "") ?: "",
            deepSeekModel = store.getString(K_DEEPSEEK_MODEL, OnlineProvider.DEEPSEEK.defaultModel) ?: OnlineProvider.DEEPSEEK.defaultModel,
            customApiKey = store.getString(K_CUSTOM_KEY, "") ?: "",
            customBaseUrl = store.getString(K_CUSTOM_URL, OnlineProvider.CUSTOM.defaultBaseUrl) ?: OnlineProvider.CUSTOM.defaultBaseUrl,
            customModel = store.getString(K_CUSTOM_MODEL, OnlineProvider.CUSTOM.defaultModel) ?: OnlineProvider.CUSTOM.defaultModel,
            activeOfflineModelPath = store.getString(K_OFFLINE_PATH, "") ?: "",
            activeOfflineModelName = store.getString(K_OFFLINE_NAME, "") ?: "",
            offlineThreads = store.getInt(K_OFFLINE_THREADS, 6).coerceIn(2, 8),
            offlineContextSize = store.getInt(K_OFFLINE_CTX, 2048),
            autoUnloadMinutes = store.getInt(K_AUTO_UNLOAD, 20),
            fallbackTargetLanguage = store.getString(K_FALLBACK_LANG, "en") ?: "en",
            targetLanguage = run {
                val fallback = store.getString(K_FALLBACK_LANG, "en") ?: "en"
                val stored = store.getString(K_TARGET_LANG, fallback) ?: fallback
                if (stored.isBlank() || stored == LanguageCatalog.AUTO_PARTNER_CODE) fallback else stored
            },
            readingLanguage = store.getString(K_READING_LANG, "vi") ?: "vi",
            customLanguage = store.getString(K_CUSTOM_LANG, "") ?: "",
            favoriteLanguages = favorites,
            tone = tone,
            personaNote = store.getString(K_PERSONA_NOTE, "") ?: "",
            telexEnabled = telexEnabled,
            hapticEnabled = store.getBoolean(K_HAPTIC, true),
            showNumberRow = store.getBoolean(K_NUM_ROW, false),
            autoCapitalize = store.getBoolean(K_AUTO_CAP, true),
            keyboardHeightPercent = store.getInt(K_KB_HEIGHT_PCT, 112).coerceIn(85, 135),
            keyboardBottomLiftDp = store.getInt(K_KB_BOTTOM_LIFT, 24).coerceIn(0, 56),
            clipboardEnabled = store.getBoolean(K_CLIPBOARD_ENABLED, true),
            recentEmojis = store.getString(K_RECENT_EMOJIS, "")
                .orEmpty()
                .split("\u001F")
                .filter { it.isNotEmpty() },
            themePresetId = store.getString(K_THEME_PRESET_ID, "midnight") ?: "midnight",
            themeBgStartColor = store.getInt(K_THEME_BG_START, 0xFF0F172A.toInt()),
            themeBgEndColor = store.getInt(K_THEME_BG_END, 0xFF1E1B4B.toInt()),
            themeKeyColor = store.getInt(K_THEME_KEY_COLOR, 0xFF1E293B.toInt()),
            themeKeyTextColor = store.getInt(K_THEME_KEY_TEXT, 0xFFF8FAFC.toInt()),
            themeAccentColor = store.getInt(K_THEME_ACCENT, 0xFF2563EB.toInt()),
            themeKeyOpacityPercent = store.getInt(K_THEME_KEY_OPACITY, 92).coerceIn(0, 100),
            themeKeyGapDp = store.getInt(K_THEME_KEY_GAP, 2).coerceIn(0, 6),
            themeKeyCornerRadiusDp = store.getInt(K_THEME_KEY_RADIUS, 8).coerceIn(0, 16),
            themeShowKeyBorders = store.getBoolean(K_THEME_KEY_BORDER, false),
            themeBgOverlayPercent = store.getInt(K_THEME_BG_OVERLAY, 30).coerceIn(0, 80),
            themeWallpaperPath = store.getString(K_THEME_WALLPAPER_PATH, "") ?: "",
            themeWallpaperVersion = store.getLong(K_THEME_WALLPAPER_VER, 0L),
            savedTranslateDraft = store.getString(K_SAVED_DRAFT, "") ?: "",
            swipeDownForSymbols = store.getBoolean(K_SWIPE_DOWN_SYMBOLS, true),
            longPressForSymbols = store.getBoolean(K_LONG_PRESS_SYMBOLS, true),
            longPressDelayMs = KbtrSettingsBounds.clampLongPressDelayMs(
                store.getInt(K_LONG_PRESS_DELAY_MS, KbtrSettingsBounds.LONG_PRESS_DELAY_DEFAULT_MS),
            ),
            keyPopupEnabled = store.getBoolean(K_KEY_POPUP_ENABLED, true),
            swipeBackspaceDeleteWord = store.getBoolean(K_SWIPE_BACKSPACE_WORD, true),
            spacebarCursorControl = store.getBoolean(K_SPACEBAR_CURSOR, true),
            numberRowForPassword = store.getBoolean(K_NUMBER_ROW_PASSWORD, true),
            doubleSpacePeriod = store.getBoolean(K_DOUBLE_SPACE_PERIOD, true),
            autoSpaceAfterPunctuation = store.getBoolean(K_AUTO_SPACE_PUNCT, false),
            autoReturnAfterApostrophe = store.getBoolean(K_AUTO_RETURN_APOSTROPHE, true),
            showCommaKey = store.getBoolean(K_SHOW_COMMA, true),
            showPeriodKey = store.getBoolean(K_SHOW_PERIOD, true),
            keypressSoundEnabled = store.getBoolean(K_SOUND_ENABLED, false),
            keypressSoundVolumePercent = KbtrSettingsBounds.clampVolumeOrStrengthPercent(
                store.getInt(K_SOUND_VOLUME_PCT, -1),
            ),
            hapticStrengthPercent = KbtrSettingsBounds.clampVolumeOrStrengthPercent(
                store.getInt(K_HAPTIC_STRENGTH_PCT, -1),
            ),
            keyFontStyle = keyFontStyle,
            keyFontSizePercent = KbtrSettingsBounds.clampKeyFontSizePercent(
                store.getInt(K_KEY_FONT_SIZE_PCT, KbtrSettingsBounds.KEY_FONT_SIZE_DEFAULT_PCT),
            ),
            emojiSizeLevel = KbtrSettingsBounds.clampEmojiSizeLevel(
                store.getInt(K_EMOJI_SIZE_LEVEL, KbtrSettingsBounds.EMOJI_SIZE_LEVEL_DEFAULT),
            ),
            oneHandedMode = oneHandedMode,
            chinesePinyinEnabled = chinesePinyinEnabled,
            typingLayoutMode = effectiveLayoutMode,
            customThemes = customThemes,
            offlineModelTreeUri = store.getString(K_OFFLINE_MODEL_TREE_URI, "") ?: "",
            prewarmOfflineOnStartup = store.getBoolean(K_PREWARM_OFFLINE_STARTUP, true),
            offlineAutoTranslate = store.getBoolean(K_OFFLINE_AUTO_TRANSLATE, true),
            pinnedToolbarTools = ToolbarCustomizationPolicy.decodePinned(
                store.getString(K_PINNED_TOOLBAR_TOOLS, null),
            ),
        )
    }

    private fun update(block: KeyValueStore.Editor.() -> Unit) {
        store.edit().apply(block).apply()
        _settings.value = loadFromPrefs()
    }

    fun setEngineMode(mode: EngineMode) = update { putString(K_ENGINE_MODE, mode.name) }
    fun setOnlineProvider(provider: OnlineProvider) = update { putString(K_ONLINE_PROVIDER, provider.name) }

    fun setApiKey(provider: OnlineProvider, key: String) = update {
        when (provider) {
            OnlineProvider.GEMINI -> putString(K_GEMINI_KEY, key.trim())
            OnlineProvider.GROQ -> putString(K_GROQ_KEY, key.trim())
            OnlineProvider.OPENAI -> putString(K_OPENAI_KEY, key.trim())
            OnlineProvider.DEEPSEEK -> putString(K_DEEPSEEK_KEY, key.trim())
            OnlineProvider.CUSTOM -> putString(K_CUSTOM_KEY, key.trim())
        }
    }

    fun setModel(provider: OnlineProvider, model: String) = update {
        when (provider) {
            OnlineProvider.GEMINI -> putString(K_GEMINI_MODEL, model.trim())
            OnlineProvider.GROQ -> putString(K_GROQ_MODEL, model.trim())
            OnlineProvider.OPENAI -> putString(K_OPENAI_MODEL, model.trim())
            OnlineProvider.DEEPSEEK -> putString(K_DEEPSEEK_MODEL, model.trim())
            OnlineProvider.CUSTOM -> putString(K_CUSTOM_MODEL, model.trim())
        }
    }

    fun setCustomBaseUrl(url: String) = update { putString(K_CUSTOM_URL, url.trim()) }

    fun setActiveOfflineModel(path: String, name: String) = update {
        putString(K_OFFLINE_PATH, path)
        putString(K_OFFLINE_NAME, name)
    }

    fun setOfflineThreads(threads: Int) = update { putInt(K_OFFLINE_THREADS, threads.coerceIn(2, 8)) }
    fun setOfflineContextSize(ctx: Int) = update { putInt(K_OFFLINE_CTX, ctx) }
    fun setAutoUnloadMinutes(minutes: Int) = update { putInt(K_AUTO_UNLOAD, minutes) }
    fun setOfflineModelTreeUri(uriString: String) = update { putString(K_OFFLINE_MODEL_TREE_URI, uriString.trim()) }
    fun setPrewarmOfflineOnStartup(enabled: Boolean) = update { putBoolean(K_PREWARM_OFFLINE_STARTUP, enabled) }
    fun setOfflineAutoTranslate(enabled: Boolean) = update { putBoolean(K_OFFLINE_AUTO_TRANSLATE, enabled) }
    fun setPinnedToolbarTools(tools: List<ToolbarToolId>) = update {
        putString(K_PINNED_TOOLBAR_TOOLS, ToolbarCustomizationPolicy.encodePinned(tools))
    }
    fun resetPinnedToolbarTools() = update { remove(K_PINNED_TOOLBAR_TOOLS) }

    fun setTargetLanguage(code: String) = update { putString(K_TARGET_LANG, code) }
    fun setFallbackTargetLanguage(code: String) = update { putString(K_FALLBACK_LANG, code) }
    fun setReadingLanguage(code: String) = update { putString(K_READING_LANG, code) }
    fun setCustomLanguage(name: String) = update { putString(K_CUSTOM_LANG, name.trim()) }

    fun toggleFavoriteLanguage(code: String) = update {
        val current = _settings.value.favoriteLanguages.toMutableList()
        if (current.contains(code)) current.remove(code) else current.add(code)
        putString(K_FAVORITES, current.joinToString(","))
    }

    fun setTone(tone: TranslationTone) = update { putString(K_TONE, tone.name) }
    fun setPersonaNote(note: String) = update { putString(K_PERSONA_NOTE, note) }

    fun setTelexEnabled(enabled: Boolean) = update {
        putBoolean(K_TELEX, enabled)
        val layout = if (enabled) TypingLayoutMode.VIETNAMESE_TELEX else TypingLayoutMode.ENGLISH_US
        putString(K_TYPING_LAYOUT_MODE, layout.name)
    }

    fun setTypingLayoutMode(mode: TypingLayoutMode) = update {
        val current = _settings.value
        val effective = TypingLayoutCycler.normalizeMode(
            mode = mode,
            telexFallback = current.telexEnabled,
            chinesePinyinEnabled = current.chinesePinyinEnabled,
        )
        putBoolean(K_TELEX, effective == TypingLayoutMode.VIETNAMESE_TELEX)
        putString(K_TYPING_LAYOUT_MODE, effective.name)
    }

    fun cycleTypingLayoutMode() {
        val current = _settings.value
        val next = TypingLayoutCycler.nextMode(current.typingLayoutMode, current.chinesePinyinEnabled)
        setTypingLayoutMode(next)
    }

    fun setChinesePinyinEnabled(enabled: Boolean) = update {
        putBoolean(K_CHINESE_PINYIN_ENABLED, enabled)
        val current = _settings.value
        if (!enabled && current.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN) {
            val fallback = if (current.telexEnabled) {
                TypingLayoutMode.VIETNAMESE_TELEX
            } else {
                TypingLayoutMode.ENGLISH_US
            }
            putBoolean(K_TELEX, fallback == TypingLayoutMode.VIETNAMESE_TELEX)
            putString(K_TYPING_LAYOUT_MODE, fallback.name)
        }
    }

    fun setHapticEnabled(enabled: Boolean) = update { putBoolean(K_HAPTIC, enabled) }
    fun setShowNumberRow(enabled: Boolean) = update { putBoolean(K_NUM_ROW, enabled) }
    fun setAutoCapitalize(enabled: Boolean) = update { putBoolean(K_AUTO_CAP, enabled) }
    fun setKeyboardHeightPercent(percent: Int) = update { putInt(K_KB_HEIGHT_PCT, percent.coerceIn(85, 135)) }
    fun setKeyboardBottomLiftDp(dp: Int) = update { putInt(K_KB_BOTTOM_LIFT, dp.coerceIn(0, 56)) }
    fun setClipboardEnabled(enabled: Boolean) = update { putBoolean(K_CLIPBOARD_ENABLED, enabled) }

    fun setSwipeDownForSymbols(enabled: Boolean) = update { putBoolean(K_SWIPE_DOWN_SYMBOLS, enabled) }
    fun setLongPressForSymbols(enabled: Boolean) = update { putBoolean(K_LONG_PRESS_SYMBOLS, enabled) }
    fun setLongPressDelayMs(ms: Int) = update {
        putInt(K_LONG_PRESS_DELAY_MS, KbtrSettingsBounds.clampLongPressDelayMs(ms))
    }
    fun setKeyPopupEnabled(enabled: Boolean) = update { putBoolean(K_KEY_POPUP_ENABLED, enabled) }
    fun setSwipeBackspaceDeleteWord(enabled: Boolean) = update { putBoolean(K_SWIPE_BACKSPACE_WORD, enabled) }
    fun setSpacebarCursorControl(enabled: Boolean) = update { putBoolean(K_SPACEBAR_CURSOR, enabled) }
    fun setNumberRowForPassword(enabled: Boolean) = update { putBoolean(K_NUMBER_ROW_PASSWORD, enabled) }
    fun setDoubleSpacePeriod(enabled: Boolean) = update { putBoolean(K_DOUBLE_SPACE_PERIOD, enabled) }
    fun setAutoSpaceAfterPunctuation(enabled: Boolean) = update { putBoolean(K_AUTO_SPACE_PUNCT, enabled) }
    fun setAutoReturnAfterApostrophe(enabled: Boolean) = update { putBoolean(K_AUTO_RETURN_APOSTROPHE, enabled) }
    fun setShowCommaKey(enabled: Boolean) = update { putBoolean(K_SHOW_COMMA, enabled) }
    fun setShowPeriodKey(enabled: Boolean) = update { putBoolean(K_SHOW_PERIOD, enabled) }
    fun setKeypressSoundEnabled(enabled: Boolean) = update { putBoolean(K_SOUND_ENABLED, enabled) }
    fun setKeypressSoundVolumePercent(percent: Int) = update {
        putInt(K_SOUND_VOLUME_PCT, KbtrSettingsBounds.clampVolumeOrStrengthPercent(percent))
    }
    fun setHapticStrengthPercent(percent: Int) = update {
        putInt(K_HAPTIC_STRENGTH_PCT, KbtrSettingsBounds.clampVolumeOrStrengthPercent(percent))
    }
    fun setKeyFontStyle(style: KeyFontStyle) = update { putString(K_KEY_FONT_STYLE, style.name) }
    fun setKeyFontSizePercent(percent: Int) = update {
        putInt(K_KEY_FONT_SIZE_PCT, KbtrSettingsBounds.clampKeyFontSizePercent(percent))
    }
    fun setEmojiSizeLevel(level: Int) = update {
        putInt(K_EMOJI_SIZE_LEVEL, KbtrSettingsBounds.clampEmojiSizeLevel(level))
    }
    fun setOneHandedMode(mode: OneHandedMode) = update { putString(K_ONE_HANDED_MODE, mode.name) }

    fun applyThemePreset(preset: KeyboardThemePreset) = update {
        putString(K_THEME_PRESET_ID, preset.id)
        putInt(K_THEME_BG_START, preset.bgStartColor)
        putInt(K_THEME_BG_END, preset.bgEndColor)
        putInt(K_THEME_KEY_COLOR, preset.keyColor)
        putInt(K_THEME_KEY_TEXT, preset.keyTextColor)
        putInt(K_THEME_ACCENT, preset.accentColor)
        putInt(K_THEME_KEY_OPACITY, preset.keyOpacityPercent.coerceIn(0, 100))
        putInt(K_THEME_KEY_GAP, preset.keyGapDp.coerceIn(0, 6))
        putInt(K_THEME_KEY_RADIUS, preset.keyCornerRadiusDp.coerceIn(0, 16))
        putBoolean(K_THEME_KEY_BORDER, preset.showKeyBorders)
        putInt(K_THEME_BG_OVERLAY, preset.bgOverlayPercent.coerceIn(0, 80))
    }

    fun applyAutoSystemTheme() = update {
        putString(K_THEME_PRESET_ID, KeyboardThemePresets.AUTO_SYSTEM_ID)
        putString(K_THEME_WALLPAPER_PATH, "")
        putLong(K_THEME_WALLPAPER_VER, System.currentTimeMillis())
    }

    fun saveCurrentAsCustomTheme(
        name: String,
        copiedWallpaperPath: String = _settings.value.themeWallpaperPath,
    ): CustomThemePreset {
        val current = _settings.value
        val now = System.currentTimeMillis()
        val id = "user_${now}_${UUID.randomUUID().toString().take(6)}"
        val resolvedName = name.trim().ifBlank { "Giao diện #${current.customThemes.size + 1}" }
        val preset = CustomThemePreset(
            id = id,
            name = resolvedName,
            bgStartColor = current.themeBgStartColor,
            bgEndColor = current.themeBgEndColor,
            keyColor = current.themeKeyColor,
            keyTextColor = current.themeKeyTextColor,
            accentColor = current.themeAccentColor,
            keyOpacityPercent = current.themeKeyOpacityPercent,
            keyGapDp = current.themeKeyGapDp,
            keyCornerRadiusDp = current.themeKeyCornerRadiusDp,
            showKeyBorders = current.themeShowKeyBorders,
            bgOverlayPercent = current.themeBgOverlayPercent,
            wallpaperPath = copiedWallpaperPath,
            createdAtMs = now,
        )
        val next = (listOf(preset) + current.customThemes).take(MAX_CUSTOM_THEMES)
        update {
            putString(K_CUSTOM_THEMES, CustomThemeSerializer.encode(next))
            putString(K_THEME_PRESET_ID, preset.id)
        }
        return preset
    }

    fun createCustomPhotoTheme(
        name: String,
        wallpaperPath: String,
        showKeyBorders: Boolean = true,
    ): CustomThemePreset {
        val current = _settings.value
        val now = System.currentTimeMillis()
        val id = "user_${now}_${UUID.randomUUID().toString().take(6)}"
        val resolvedName = name.trim().ifBlank { "Ảnh nền #${current.customThemes.size + 1}" }
        val preset = CustomThemePreset(
            id = id,
            name = resolvedName,
            bgStartColor = 0xFF0F172A.toInt(),
            bgEndColor = 0xFF1E293B.toInt(),
            keyColor = 0xFFFFFFFF.toInt(),
            keyTextColor = 0xFFFFFFFF.toInt(),
            accentColor = 0xFF4F8FF7.toInt(),
            keyOpacityPercent = 30,
            keyGapDp = 2,
            keyCornerRadiusDp = 8,
            showKeyBorders = showKeyBorders,
            bgOverlayPercent = 20,
            wallpaperPath = wallpaperPath,
            createdAtMs = now,
        )
        val next = (listOf(preset) + current.customThemes).take(MAX_CUSTOM_THEMES)
        update {
            putString(K_CUSTOM_THEMES, CustomThemeSerializer.encode(next))
        }
        return preset
    }

    fun updateCustomThemeBorders(
        id: String,
        showKeyBorders: Boolean,
    ): CustomThemePreset? {
        val current = _settings.value
        val target = current.customThemes.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(showKeyBorders = showKeyBorders)
        val next = current.customThemes.map { if (it.id == id) updated else it }
        update {
            putString(K_CUSTOM_THEMES, CustomThemeSerializer.encode(next))
            if (current.themePresetId == id) {
                putBoolean(K_THEME_KEY_BORDER, showKeyBorders)
            }
        }
        return updated
    }

    fun applyCustomTheme(preset: CustomThemePreset) = update {
        putString(K_THEME_PRESET_ID, preset.id)
        putInt(K_THEME_BG_START, preset.bgStartColor)
        putInt(K_THEME_BG_END, preset.bgEndColor)
        putInt(K_THEME_KEY_COLOR, preset.keyColor)
        putInt(K_THEME_KEY_TEXT, preset.keyTextColor)
        putInt(K_THEME_ACCENT, preset.accentColor)
        putInt(K_THEME_KEY_OPACITY, preset.keyOpacityPercent.coerceIn(0, 100))
        putInt(K_THEME_KEY_GAP, preset.keyGapDp.coerceIn(0, 6))
        putInt(K_THEME_KEY_RADIUS, preset.keyCornerRadiusDp.coerceIn(0, 16))
        putBoolean(K_THEME_KEY_BORDER, preset.showKeyBorders)
        putInt(K_THEME_BG_OVERLAY, preset.bgOverlayPercent.coerceIn(0, 80))
        putString(K_THEME_WALLPAPER_PATH, preset.wallpaperPath)
        putLong(K_THEME_WALLPAPER_VER, System.currentTimeMillis())
    }

    fun deleteCustomTheme(id: String) = update {
        val current = _settings.value
        val next = current.customThemes.filterNot { it.id == id }
        putString(K_CUSTOM_THEMES, CustomThemeSerializer.encode(next))
        if (current.themePresetId == id) {
            putString(K_THEME_PRESET_ID, "custom")
        }
    }

    fun setThemeBgColors(startColor: Int, endColor: Int) = update {
        putString(K_THEME_PRESET_ID, "custom")
        putInt(K_THEME_BG_START, startColor)
        putInt(K_THEME_BG_END, endColor)
    }

    fun setThemeKeyColor(color: Int) = update {
        putString(K_THEME_PRESET_ID, "custom")
        putInt(K_THEME_KEY_COLOR, color)
    }

    fun setThemeKeyTextColor(color: Int) = update {
        putString(K_THEME_PRESET_ID, "custom")
        putInt(K_THEME_KEY_TEXT, color)
    }

    fun setThemeAccentColor(color: Int) = update {
        putString(K_THEME_PRESET_ID, "custom")
        putInt(K_THEME_ACCENT, color)
    }

    fun setThemeKeyOpacityPercent(percent: Int) = update {
        putInt(K_THEME_KEY_OPACITY, percent.coerceIn(0, 100))
    }

    fun setThemeKeyGapDp(dp: Int) = update {
        putInt(K_THEME_KEY_GAP, dp.coerceIn(0, 6))
    }

    fun setThemeKeyCornerRadiusDp(dp: Int) = update {
        putInt(K_THEME_KEY_RADIUS, dp.coerceIn(0, 16))
    }

    fun setThemeShowKeyBorders(show: Boolean) = update {
        putBoolean(K_THEME_KEY_BORDER, show)
    }

    fun setThemeBgOverlayPercent(percent: Int) = update {
        putInt(K_THEME_BG_OVERLAY, percent.coerceIn(0, 80))
    }

    fun setThemeWallpaper(path: String) = update {
        putString(K_THEME_WALLPAPER_PATH, path)
        putLong(K_THEME_WALLPAPER_VER, System.currentTimeMillis())
    }

    fun clearThemeWallpaper() = update {
        putString(K_THEME_WALLPAPER_PATH, "")
        putLong(K_THEME_WALLPAPER_VER, System.currentTimeMillis())
    }

    fun setSavedTranslateDraft(draft: String) = update {
        putString(K_SAVED_DRAFT, draft)
    }

    fun recordRecentEmoji(emoji: String) {
        if (emoji.isBlank()) return
        update {
            val next = buildList {
                add(emoji)
                for (e in _settings.value.recentEmojis) {
                    if (e != emoji && size < 32) add(e)
                }
            }
            putString(K_RECENT_EMOJIS, next.joinToString("\u001F"))
        }
    }

    companion object {
        private const val PREFS_NAME = "kbtr_prefs"
        private const val MAX_CUSTOM_THEMES = 12

        private const val K_ENGINE_MODE = "engine_mode"
        private const val K_ONLINE_PROVIDER = "online_provider"
        private const val K_GEMINI_KEY = "gemini_key"
        private const val K_GEMINI_MODEL = "gemini_model"
        private const val K_GROQ_KEY = "groq_key"
        private const val K_GROQ_MODEL = "groq_model"
        private const val K_OPENAI_KEY = "openai_key"
        private const val K_OPENAI_MODEL = "openai_model"
        private const val K_DEEPSEEK_KEY = "deepseek_key"
        private const val K_DEEPSEEK_MODEL = "deepseek_model"
        private const val K_CUSTOM_KEY = "custom_key"
        private const val K_CUSTOM_URL = "custom_url"
        private const val K_CUSTOM_MODEL = "custom_model"
        private const val K_OFFLINE_PATH = "offline_path"
        private const val K_OFFLINE_NAME = "offline_name"
        private const val K_OFFLINE_THREADS = "offline_threads"
        private const val K_OFFLINE_CTX = "offline_ctx"
        private const val K_AUTO_UNLOAD = "auto_unload_min"
        private const val K_KB_HEIGHT_PCT = "kb_height_pct"
        private const val K_KB_BOTTOM_LIFT = "kb_bottom_lift"
        private const val K_TARGET_LANG = "target_lang"
        private const val K_FALLBACK_LANG = "fallback_lang"
        private const val K_READING_LANG = "reading_lang"
        private const val K_CUSTOM_LANG = "custom_lang"
        private const val K_FAVORITES = "favorite_langs"
        private const val K_TONE = "tone"
        private const val K_PERSONA_NOTE = "persona_note"
        private const val K_TELEX = "telex_enabled"
        private const val K_HAPTIC = "haptic_enabled"
        private const val K_NUM_ROW = "show_number_row"
        private const val K_AUTO_CAP = "auto_capitalize"
        private const val K_CLIPBOARD_ENABLED = "clipboard_enabled"
        private const val K_RECENT_EMOJIS = "recent_emojis"
        private const val K_THEME_PRESET_ID = "theme_preset_id"
        private const val K_THEME_BG_START = "theme_bg_start"
        private const val K_THEME_BG_END = "theme_bg_end"
        private const val K_THEME_KEY_COLOR = "theme_key_color"
        private const val K_THEME_KEY_TEXT = "theme_key_text"
        private const val K_THEME_ACCENT = "theme_accent"
        private const val K_THEME_KEY_OPACITY = "theme_key_opacity"
        private const val K_THEME_KEY_GAP = "theme_key_gap"
        private const val K_THEME_KEY_RADIUS = "theme_key_radius"
        private const val K_THEME_KEY_BORDER = "theme_key_border"
        private const val K_THEME_BG_OVERLAY = "theme_bg_overlay"
        private const val K_THEME_WALLPAPER_PATH = "theme_wallpaper_path"
        private const val K_THEME_WALLPAPER_VER = "theme_wallpaper_ver"
        private const val K_SAVED_DRAFT = "saved_translate_draft"

        // v1.6 M1 keys
        private const val K_SWIPE_DOWN_SYMBOLS = "swipe_down_symbols"
        private const val K_LONG_PRESS_SYMBOLS = "long_press_symbols"
        private const val K_LONG_PRESS_DELAY_MS = "long_press_delay_ms"
        private const val K_KEY_POPUP_ENABLED = "key_popup_enabled"
        private const val K_SWIPE_BACKSPACE_WORD = "swipe_backspace_word"
        private const val K_SPACEBAR_CURSOR = "spacebar_cursor"
        private const val K_NUMBER_ROW_PASSWORD = "number_row_password"
        private const val K_DOUBLE_SPACE_PERIOD = "double_space_period"
        private const val K_AUTO_SPACE_PUNCT = "auto_space_punct"
        private const val K_AUTO_RETURN_APOSTROPHE = "auto_return_apostrophe"
        private const val K_SHOW_COMMA = "show_comma"
        private const val K_SHOW_PERIOD = "show_period"
        private const val K_SOUND_ENABLED = "sound_enabled"
        private const val K_SOUND_VOLUME_PCT = "sound_volume_pct"
        private const val K_HAPTIC_STRENGTH_PCT = "haptic_strength_pct"
        private const val K_KEY_FONT_STYLE = "key_font_style"
        private const val K_KEY_FONT_SIZE_PCT = "key_font_size_pct"
        private const val K_EMOJI_SIZE_LEVEL = "emoji_size_level"
        private const val K_ONE_HANDED_MODE = "one_handed_mode"
        private const val K_CHINESE_PINYIN_ENABLED = "chinese_pinyin_enabled"
        private const val K_TYPING_LAYOUT_MODE = "typing_layout_mode"
        private const val K_CUSTOM_THEMES = "custom_themes"

        // v1.7 M1 keys
        private const val K_OFFLINE_MODEL_TREE_URI = "offline_model_tree_uri"
        private const val K_PREWARM_OFFLINE_STARTUP = "prewarm_offline_startup"
        private const val K_OFFLINE_AUTO_TRANSLATE = "offline_auto_translate"
        private const val K_MIGRATED_V17_OFFLINE_DEFAULTS = "migrated_v17_offline_defaults"
        private const val K_MIGRATED_V18_CTX_2048 = "migrated_v18_offline_ctx_2048"
        private const val K_PINNED_TOOLBAR_TOOLS = "pinned_toolbar_tools"

        @Volatile
        private var instance: AppPreferences? = null

        fun getInstance(context: Context): AppPreferences {
            return instance ?: synchronized(this) {
                instance ?: AppPreferences(
                    SharedPreferencesStore(
                        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    ),
                ).also { instance = it }
            }
        }

        internal fun createForTesting(store: KeyValueStore): AppPreferences {
            return AppPreferences(store)
        }
    }
}
