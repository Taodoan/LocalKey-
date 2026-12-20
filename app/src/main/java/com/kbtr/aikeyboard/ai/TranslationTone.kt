package com.kbtr.aikeyboard.ai

enum class TranslationTone(
    val labelVi: String,
    val shortLabel: String,
    val promptDirective: String,
) {
    NATURAL_CHAT(
        labelVi = "Tự nhiên (Chat)",
        shortLabel = "Tự nhiên",
        promptDirective = "Use natural, everyday conversational texting style like a real native speaker chatting on Messenger/WhatsApp/Zalo. Avoid stiff textbook phrasing.",
    ),
    POLITE_WORK(
        labelVi = "Lịch sự / Công việc",
        shortLabel = "Lịch sự",
        promptDirective = "Use polite, respectful, and professional phrasing suitable for colleagues, clients, or elders (e.g., appropriate honorifics/keigo/jondaetmal when the target language has them).",
    ),
    CLOSE_FRIEND(
        labelVi = "Bạn thân / Thoải mái",
        shortLabel = "Bạn thân",
        promptDirective = "Use warm, relaxed, casual phrasing like texting a close friend (banmal/tameguchi/friendly slang where appropriate).",
    ),
    ROMANTIC(
        labelVi = "Thả thính / Ngọt ngào",
        shortLabel = "Ngọt ngào",
        promptDirective = "Use warm, affectionate, charming, and sweet phrasing appropriate for flirting or texting a partner.",
    ),
    CONCISE(
        labelVi = "Ngắn gọn / Đúng trọng tâm",
        shortLabel = "Ngắn gọn",
        promptDirective = "Keep the message super concise, clear, and direct, like a quick chat reply without fluff.",
    ),
}
