package com.kbtr.aikeyboard.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

enum class OneHandedMode(val labelVi: String) {
    OFF("Đang tắt"),
    LEFT("Tay trái"),
    RIGHT("Tay phải"),
}

enum class KeyFontStyle(val labelVi: String) {
    DEFAULT("Mặc định hệ thống"),
    BOLD("In đậm (Bold)"),
    SERIF("Có chân (Serif)"),
    MONOSPACE("Đơn cách (Monospace)"),
}

enum class TypingLayoutMode(
    val shortBadge: String,
    val spacebarLabel: String,
    val displayNameVi: String,
) {
    VIETNAMESE_TELEX("VI", "Tiếng Việt", "Tiếng Việt (Telex)"),
    ENGLISH_US("EN", "English", "English (US)"),
    CHINESE_PINYIN("ZH", "拼音 • 中文", "简体中文 (拼音)"),
}

@Serializable
data class CustomThemePreset(
    val id: String,
    val name: String,
    val bgStartColor: Int,
    val bgEndColor: Int,
    val keyColor: Int,
    val keyTextColor: Int,
    val accentColor: Int,
    val keyOpacityPercent: Int,
    val keyGapDp: Int,
    val keyCornerRadiusDp: Int,
    val showKeyBorders: Boolean,
    val bgOverlayPercent: Int,
    val wallpaperPath: String = "",
    val createdAtMs: Long = 0L,
)

object EmojiSizingConfig {
    data class EmojiGridMetrics(
        val level: Int,
        val columns: Int,
        val emojiTextSp: Float,
        val cellHeightDp: Int,
        val labelVi: String,
    )

    private val LEVELS = listOf(
        EmojiGridMetrics(0, 10, 17f, 38, "Rất nhỏ (10/hàng)"),
        EmojiGridMetrics(1, 9, 19f, 41, "Nhỏ (9/hàng)"),
        EmojiGridMetrics(2, 8, 21f, 44, "Mặc định (8/hàng)"),
        EmojiGridMetrics(3, 7, 24f, 48, "Lớn (7/hàng)"),
        EmojiGridMetrics(4, 6, 27f, 52, "Rất lớn (6/hàng)"),
    )

    fun forLevel(level: Int): EmojiGridMetrics {
        return LEVELS[KbtrSettingsBounds.clampEmojiSizeLevel(level)]
    }
}

object KeyboardThemeResolver {
    const val AUTO_SYSTEM_ID = "auto_system"

    data class EffectiveThemeColors(
        val bgStartColor: Int,
        val bgEndColor: Int,
        val keyColor: Int,
        val keyTextColor: Int,
        val accentColor: Int,
        val keyOpacityPercent: Int,
        val keyGapDp: Int,
        val keyCornerRadiusDp: Int,
        val showKeyBorders: Boolean,
        val bgOverlayPercent: Int,
        val wallpaperPath: String,
        val wallpaperVersion: Long,
    )

    fun resolve(settings: KbtrSettings, isSystemDark: Boolean): EffectiveThemeColors {
        if (settings.themePresetId == AUTO_SYSTEM_ID) {
            val preset = if (isSystemDark) {
                KeyboardThemePresets.findById("midnight") ?: KeyboardThemePresets.ALL.first()
            } else {
                KeyboardThemePresets.findById("frosted_light") ?: KeyboardThemePresets.ALL.last()
            }
            return EffectiveThemeColors(
                bgStartColor = preset.bgStartColor,
                bgEndColor = preset.bgEndColor,
                keyColor = preset.keyColor,
                keyTextColor = preset.keyTextColor,
                accentColor = preset.accentColor,
                keyOpacityPercent = preset.keyOpacityPercent,
                keyGapDp = preset.keyGapDp,
                keyCornerRadiusDp = preset.keyCornerRadiusDp,
                showKeyBorders = preset.showKeyBorders,
                bgOverlayPercent = preset.bgOverlayPercent,
                wallpaperPath = "",
                wallpaperVersion = 0L,
            )
        }
        return EffectiveThemeColors(
            bgStartColor = settings.themeBgStartColor,
            bgEndColor = settings.themeBgEndColor,
            keyColor = settings.themeKeyColor,
            keyTextColor = settings.themeKeyTextColor,
            accentColor = settings.themeAccentColor,
            keyOpacityPercent = settings.themeKeyOpacityPercent,
            keyGapDp = settings.themeKeyGapDp,
            keyCornerRadiusDp = settings.themeKeyCornerRadiusDp,
            showKeyBorders = settings.themeShowKeyBorders,
            bgOverlayPercent = settings.themeBgOverlayPercent,
            wallpaperPath = settings.themeWallpaperPath,
            wallpaperVersion = settings.themeWallpaperVersion,
        )
    }
}

object TypingLayoutCycler {
    fun nextMode(current: TypingLayoutMode, chinesePinyinEnabled: Boolean): TypingLayoutMode {
        return if (chinesePinyinEnabled) {
            when (current) {
                TypingLayoutMode.VIETNAMESE_TELEX -> TypingLayoutMode.ENGLISH_US
                TypingLayoutMode.ENGLISH_US -> TypingLayoutMode.CHINESE_PINYIN
                TypingLayoutMode.CHINESE_PINYIN -> TypingLayoutMode.VIETNAMESE_TELEX
            }
        } else {
            when (current) {
                TypingLayoutMode.VIETNAMESE_TELEX -> TypingLayoutMode.ENGLISH_US
                TypingLayoutMode.ENGLISH_US,
                TypingLayoutMode.CHINESE_PINYIN -> TypingLayoutMode.VIETNAMESE_TELEX
            }
        }
    }

    fun normalizeMode(
        mode: TypingLayoutMode,
        telexFallback: Boolean,
        chinesePinyinEnabled: Boolean,
    ): TypingLayoutMode {
        return if (mode == TypingLayoutMode.CHINESE_PINYIN && !chinesePinyinEnabled) {
            if (telexFallback) TypingLayoutMode.VIETNAMESE_TELEX else TypingLayoutMode.ENGLISH_US
        } else {
            mode
        }
    }
}

object CustomThemeSerializer {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(themes: List<CustomThemePreset>): String {
        return json.encodeToString(themes)
    }

    fun decode(raw: String?): List<CustomThemePreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<CustomThemePreset>>(raw)
        }.getOrDefault(emptyList())
    }
}

data class KeyboardThemePreset(
    val id: String,
    val nameVi: String,
    val bgStartColor: Int,
    val bgEndColor: Int,
    val keyColor: Int,
    val keyTextColor: Int,
    val accentColor: Int,
    val keyOpacityPercent: Int,
    val keyGapDp: Int,
    val keyCornerRadiusDp: Int,
    val showKeyBorders: Boolean,
    val bgOverlayPercent: Int,
)

object KeyboardThemePresets {

    const val AUTO_SYSTEM_ID = KeyboardThemeResolver.AUTO_SYSTEM_ID

    val ALL: List<KeyboardThemePreset> = listOf(
        KeyboardThemePreset(
            id = "midnight",
            nameVi = "Đêm Xanh",
            bgStartColor = 0xFF0F172A.toInt(),
            bgEndColor = 0xFF1E1B4B.toInt(),
            keyColor = 0xFF1E293B.toInt(),
            keyTextColor = 0xFFF8FAFC.toInt(),
            accentColor = 0xFF2563EB.toInt(),
            keyOpacityPercent = 92,
            keyGapDp = 2,
            keyCornerRadiusDp = 8,
            showKeyBorders = false,
            bgOverlayPercent = 30,
        ),
        KeyboardThemePreset(
            id = "sakura",
            nameVi = "Hoa Anh Đào",
            bgStartColor = 0xFF4A1942.toInt(),
            bgEndColor = 0xFF9D174D.toInt(),
            keyColor = 0xFFFFFFFF.toInt(),
            keyTextColor = 0xFFFFFFFF.toInt(),
            accentColor = 0xFFF472B6.toInt(),
            keyOpacityPercent = 28,
            keyGapDp = 2,
            keyCornerRadiusDp = 10,
            showKeyBorders = true,
            bgOverlayPercent = 22,
        ),
        KeyboardThemePreset(
            id = "cyber",
            nameVi = "Cyberpunk Neon",
            bgStartColor = 0xFF09090B.toInt(),
            bgEndColor = 0xFF1E103C.toInt(),
            keyColor = 0xFF18181B.toInt(),
            keyTextColor = 0xFFE0F2FE.toInt(),
            accentColor = 0xFFA855F7.toInt(),
            keyOpacityPercent = 88,
            keyGapDp = 2,
            keyCornerRadiusDp = 7,
            showKeyBorders = true,
            bgOverlayPercent = 32,
        ),
        KeyboardThemePreset(
            id = "aurora",
            nameVi = "Cực Quang",
            bgStartColor = 0xFF042F2E.toInt(),
            bgEndColor = 0xFF0F172A.toInt(),
            keyColor = 0xFF115E59.toInt(),
            keyTextColor = 0xFFF0FDFA.toInt(),
            accentColor = 0xFF14B8A6.toInt(),
            keyOpacityPercent = 72,
            keyGapDp = 2,
            keyCornerRadiusDp = 9,
            showKeyBorders = true,
            bgOverlayPercent = 28,
        ),
        KeyboardThemePreset(
            id = "sunset",
            nameVi = "Hoàng Hôn",
            bgStartColor = 0xFF3B0764.toInt(),
            bgEndColor = 0xFF9A3412.toInt(),
            keyColor = 0xFF27122B.toInt(),
            keyTextColor = 0xFFFEF3C7.toInt(),
            accentColor = 0xFFF97316.toInt(),
            keyOpacityPercent = 76,
            keyGapDp = 2,
            keyCornerRadiusDp = 10,
            showKeyBorders = true,
            bgOverlayPercent = 25,
        ),
        KeyboardThemePreset(
            id = "obsidian",
            nameVi = "OLED Đen Thuần",
            bgStartColor = 0xFF000000.toInt(),
            bgEndColor = 0xFF09090B.toInt(),
            keyColor = 0xFF18181B.toInt(),
            keyTextColor = 0xFFF8FAFC.toInt(),
            accentColor = 0xFF3B82F6.toInt(),
            keyOpacityPercent = 96,
            keyGapDp = 2,
            keyCornerRadiusDp = 8,
            showKeyBorders = true,
            bgOverlayPercent = 35,
        ),
        KeyboardThemePreset(
            id = "jade",
            nameVi = "Ngọc Bích",
            bgStartColor = 0xFF052E16.toInt(),
            bgEndColor = 0xFF0F172A.toInt(),
            keyColor = 0xFF14532D.toInt(),
            keyTextColor = 0xFFECFDF5.toInt(),
            accentColor = 0xFF10B981.toInt(),
            keyOpacityPercent = 78,
            keyGapDp = 2,
            keyCornerRadiusDp = 9,
            showKeyBorders = true,
            bgOverlayPercent = 28,
        ),
        KeyboardThemePreset(
            id = "frosted_light",
            nameVi = "Sáng Tối Giản",
            bgStartColor = 0xFFDCE3EC.toInt(),
            bgEndColor = 0xFFEEF2F6.toInt(),
            keyColor = 0xFFFFFFFF.toInt(),
            keyTextColor = 0xFF0F172A.toInt(),
            accentColor = 0xFF2563EB.toInt(),
            keyOpacityPercent = 94,
            keyGapDp = 2,
            keyCornerRadiusDp = 8,
            showKeyBorders = false,
            bgOverlayPercent = 12,
        ),
    )

    val BG_COLOR_SWATCHES: List<Pair<Int, Int>> = listOf(
        0xFF0F172A.toInt() to 0xFF1E1B4B.toInt(),
        0xFF000000.toInt() to 0xFF09090B.toInt(),
        0xFF4A1942.toInt() to 0xFF9D174D.toInt(),
        0xFF042F2E.toInt() to 0xFF0F172A.toInt(),
        0xFF3B0764.toInt() to 0xFF9A3412.toInt(),
        0xFF052E16.toInt() to 0xFF0F172A.toInt(),
        0xFF172554.toInt() to 0xFF312E81.toInt(),
        0xFFDCE3EC.toInt() to 0xFFEEF2F6.toInt(),
    )

    val KEY_COLOR_SWATCHES: List<Int> = listOf(
        0xFF1E293B.toInt(),
        0xFF18181B.toInt(),
        0xFFFFFFFF.toInt(),
        0xFF000000.toInt(),
        0xFF115E59.toInt(),
        0xFF14532D.toInt(),
        0xFF3B0764.toInt(),
        0xFF831843.toInt(),
        0xFF1E3A8A.toInt(),
    )

    val TEXT_COLOR_SWATCHES: List<Int> = listOf(
        0xFFF8FAFC.toInt(),
        0xFF0F172A.toInt(),
        0xFFE0F2FE.toInt(),
        0xFFFEF3C7.toInt(),
        0xFFFCE7F3.toInt(),
        0xFFDCFCE7.toInt(),
    )

    val ACCENT_COLOR_SWATCHES: List<Int> = listOf(
        0xFF2563EB.toInt(),
        0xFFF472B6.toInt(),
        0xFFA855F7.toInt(),
        0xFF14B8A6.toInt(),
        0xFFF97316.toInt(),
        0xFF10B981.toInt(),
        0xFFEF4444.toInt(),
        0xFFEAB308.toInt(),
    )

    fun findById(id: String): KeyboardThemePreset? = ALL.firstOrNull { it.id == id }
}

object ThemeWallpaperHelper {
    private const val DIR_NAME = "kbtr_theme"
    private const val FILE_NAME = "wallpaper.jpg"

    fun wallpaperFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
        return File(dir, FILE_NAME)
    }

    fun hasWallpaper(path: String): Boolean {
        return path.isNotBlank() && File(path).let { it.exists() && it.length() > 0L }
    }

    /**
     * Copies and downscales a user-picked image URI into internal app storage (max 1280px, JPEG 88%).
     */
    fun saveWallpaperFromUri(context: Context, uri: Uri): String? {
        return runCatching {
            val resolver = context.applicationContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val outFile = wallpaperFile(context)
            try {
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            outFile.absolutePath
        }.getOrNull()
    }

    fun cloneWallpaperForCustomTheme(context: Context, sourcePath: String, themeId: String): String {
        if (!hasWallpaper(sourcePath)) return ""
        return runCatching {
            val safeId = themeId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
            val dest = File(dir, "custom_${safeId}.jpg")
            val src = File(sourcePath)
            if (src.canonicalPath != dest.canonicalPath) {
                src.copyTo(dest, overwrite = true)
            }
            dest.absolutePath
        }.getOrDefault("")
    }

    fun deleteFileIfUnreferenced(
        path: String,
        activePath: String,
        customThemes: List<CustomThemePreset>,
    ) {
        if (path.isBlank()) return
        if (path == activePath) return
        if (customThemes.any { it.wallpaperPath == path }) return
        runCatching {
            File(path).delete()
        }
    }

    fun deleteWallpaper(context: Context, path: String) {
        runCatching {
            if (path.isNotBlank()) File(path).delete()
            wallpaperFile(context).delete()
        }
    }
}
