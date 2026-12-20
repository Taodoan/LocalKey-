package com.kbtr.aikeyboard.context

enum class ChatRole {
    PARTNER,
    ME,
    UNKNOWN,
}

data class ScreenChatMessage(
    val id: Int,
    val role: ChatRole,
    val text: String,
    val topY: Int,
)

data class ChatScreenSnapshot(
    val packageName: String,
    val contactTitle: String?,
    val messages: List<ScreenChatMessage>,
    val timestampMs: Long,
    val sourceMethod: String = "accessibility",
)

data class RawScreenNode(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val isEditable: Boolean,
    val className: String = "",
    val hasTextChildren: Boolean = false,
)
