package com.kbtr.aikeyboard.ai

data class LanguageOption(
    val code: String,
    val nameVi: String,
    val nativeName: String,
    val promptName: String,
    val flag: String,
)

object LanguageCatalog {
    const val AUTO_PARTNER_CODE = "auto_partner"
    const val CUSTOM_CODE = "custom"

    val AUTO_PARTNER = LanguageOption(
        code = AUTO_PARTNER_CODE,
        nameVi = "Tự động theo đối phương",
        nativeName = "Auto Match",
        promptName = "the exact same language used by the chat partner",
        flag = "🤖",
    )

    val ALL_LANGUAGES: List<LanguageOption> = listOf(
        LanguageOption("vi", "Tiếng Việt", "Tiếng Việt", "Vietnamese", "🇻🇳"),
        LanguageOption("en", "Tiếng Anh", "English", "English", "🇺🇸"),
        LanguageOption("zh-Hans", "Tiếng Trung (Giản thể)", "简体中文", "Simplified Chinese", "🇨🇳"),
        LanguageOption("zh-Hant", "Tiếng Trung (Phồn thể)", "繁體中文", "Traditional Chinese", "🇹🇼"),
        LanguageOption("ja", "Tiếng Nhật", "日本語", "Japanese", "🇯🇵"),
        LanguageOption("ko", "Tiếng Hàn", "한국어", "Korean", "🇰🇷"),
        LanguageOption("th", "Tiếng Thái", "ไทย", "Thai", "🇹🇭"),
        LanguageOption("id", "Tiếng Indonesia", "Bahasa Indonesia", "Indonesian", "🇮🇩"),
        LanguageOption("ms", "Tiếng Mã Lai", "Bahasa Melayu", "Malay", "🇲🇾"),
        LanguageOption("km", "Tiếng Khmer", "ភាសាខ្មែរ", "Khmer", "🇰🇭"),
        LanguageOption("lo", "Tiếng Lào", "ລາວ", "Lao", "🇱🇦"),
        LanguageOption("fil", "Tiếng Filipino", "Tagalog / Filipino", "Filipino (Tagalog)", "🇵🇭"),
        LanguageOption("my", "Tiếng Myanmar", "မြန်မာ", "Burmese", "🇲🇲"),
        LanguageOption("fr", "Tiếng Pháp", "Français", "French", "🇫🇷"),
        LanguageOption("de", "Tiếng Đức", "Deutsch", "German", "🇩🇪"),
        LanguageOption("es", "Tiếng Tây Ban Nha", "Español", "Spanish", "🇪🇸"),
        LanguageOption("pt", "Tiếng Bồ Đào Nha", "Português", "Portuguese", "🇧🇷"),
        LanguageOption("it", "Tiếng Ý", "Italiano", "Italian", "🇮🇹"),
        LanguageOption("ru", "Tiếng Nga", "Русский", "Russian", "🇷🇺"),
        LanguageOption("uk", "Tiếng Ukraina", "Українська", "Ukrainian", "🇺🇦"),
        LanguageOption("pl", "Tiếng Ba Lan", "Polski", "Polish", "🇵🇱"),
        LanguageOption("nl", "Tiếng Hà Lan", "Nederlands", "Dutch", "🇳🇱"),
        LanguageOption("sv", "Tiếng Thụy Điển", "Svenska", "Swedish", "🇸🇪"),
        LanguageOption("no", "Tiếng Na Uy", "Norsk", "Norwegian", "🇳🇴"),
        LanguageOption("da", "Tiếng Đan Mạch", "Dansk", "Danish", "🇩🇰"),
        LanguageOption("fi", "Tiếng Phần Lan", "Suomi", "Finnish", "🇫🇮"),
        LanguageOption("cs", "Tiếng Séc", "Čeština", "Czech", "🇨🇿"),
        LanguageOption("sk", "Tiếng Slovakia", "Slovenčina", "Slovak", "🇸🇰"),
        LanguageOption("hu", "Tiếng Hungary", "Magyar", "Hungarian", "🇭🇺"),
        LanguageOption("ro", "Tiếng Romania", "Română", "Romanian", "🇷🇴"),
        LanguageOption("bg", "Tiếng Bulgaria", "Български", "Bulgarian", "🇧🇬"),
        LanguageOption("el", "Tiếng Hy Lạp", "Ελληνικά", "Greek", "🇬🇷"),
        LanguageOption("tr", "Tiếng Thổ Nhĩ Kỳ", "Türkçe", "Turkish", "🇹🇷"),
        LanguageOption("ar", "Tiếng Ả Rập", "العربية", "Arabic", "🇸🇦"),
        LanguageOption("he", "Tiếng Do Thái", "עברית", "Hebrew", "🇮🇱"),
        LanguageOption("fa", "Tiếng Ba Tư", "فارسی", "Persian (Farsi)", "🇮🇷"),
        LanguageOption("hi", "Tiếng Hindi", "हिन्दी", "Hindi", "🇮🇳"),
        LanguageOption("bn", "Tiếng Bengal", "বাংলা", "Bengali", "🇧🇩"),
        LanguageOption("ta", "Tiếng Tamil", "தமிழ்", "Tamil", "🇮🇳"),
        LanguageOption("te", "Tiếng Telugu", "తెలుగు", "Telugu", "🇮🇳"),
        LanguageOption("ur", "Tiếng Urdu", "اردو", "Urdu", "🇵🇰"),
        LanguageOption("ne", "Tiếng Nepal", "नेपाली", "Nepali", "🇳🇵"),
        LanguageOption("sw", "Tiếng Swahili", "Kiswahili", "Swahili", "🇰🇪"),
        LanguageOption("ca", "Tiếng Catalan", "Català", "Catalan", "🇪🇸"),
        LanguageOption("hr", "Tiếng Croatia", "Hrvatski", "Croatian", "🇭🇷"),
        LanguageOption("sr", "Tiếng Serbia", "Српски", "Serbian", "🇷🇸"),
        LanguageOption("yue", "Tiếng Quảng Đông", "廣東話", "Cantonese", "🇭🇰"),
    )

    val TARGET_OPTIONS: List<LanguageOption> = listOf(AUTO_PARTNER) + ALL_LANGUAGES

    val DEFAULT_FAVORITES: List<String> = listOf("en", "zh-Hans", "ja", "ko", "vi", "th")

    fun findByCode(code: String): LanguageOption? {
        if (code == AUTO_PARTNER_CODE) return AUTO_PARTNER
        return ALL_LANGUAGES.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }

    fun resolveDisplayName(code: String, customLanguage: String): String {
        if (code == AUTO_PARTNER_CODE) return "Theo đối phương"
        if (code == CUSTOM_CODE) return customLanguage.ifBlank { "Tùy chỉnh" }
        return findByCode(code)?.nameVi ?: code
    }

    fun resolveShortLabel(code: String, customLanguage: String): String {
        if (code == AUTO_PARTNER_CODE) return "Theo đối phương"
        if (code == CUSTOM_CODE) return customLanguage.ifBlank { "Tùy chỉnh" }
        val found = findByCode(code) ?: return code
        return "${found.flag} ${found.nameVi.removePrefix("Tiếng ")}"
    }

    fun resolvePromptName(
        code: String,
        customLanguage: String,
        fallbackCode: String = "en",
    ): String {
        if (code == AUTO_PARTNER_CODE) {
            val fallback = findByCode(fallbackCode)?.promptName ?: "English"
            return "the exact same language used by the chat partner in the conversation context (if there is no partner context or the context is ambiguous, default to $fallback)"
        }
        if (code == CUSTOM_CODE) {
            return customLanguage.ifBlank { "English" }
        }
        return findByCode(code)?.promptName ?: customLanguage.ifBlank { "English" }
    }

    fun search(query: String, includeAutoPartner: Boolean): List<LanguageOption> {
        val base = if (includeAutoPartner) TARGET_OPTIONS else ALL_LANGUAGES
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base
        return base.filter {
            it.nameVi.lowercase().contains(q) ||
                it.nativeName.lowercase().contains(q) ||
                it.promptName.lowercase().contains(q) ||
                it.code.lowercase().contains(q)
        }
    }
}
