package com.kbtr.aikeyboard.context

import kotlin.math.abs

/**
 * Pure Kotlin geometry-based extractor that turns raw accessibility screen nodes into structured
 * chat bubbles classified as PARTNER (left), ME (right), or UNKNOWN (centered/system).
 */
object ChatScreenExtractor {

    private val TIME_ONLY_REGEX = Regex("""^\d{1,2}:\d{2}(\s?[AaPp][Mm])?$""")
    private val DATE_HEADER_REGEX = Regex("""^(today|yesterday|hôm nay|hôm qua|mon|tue|wed|thu|fri|sat|sun|\d{1,2}/\d{1,2}(/\d{2,4})?)$""", RegexOption.IGNORE_CASE)
    private val UI_NOISE = setOf(
        "type a message",
        "message",
        "nhập tin nhắn",
        "tin nhắn",
        "send",
        "gửi",
        "seen",
        "đã xem",
        "sent",
        "đã gửi",
        "delivered",
        "đã nhận",
        "typing...",
        "đang nhập...",
        "active now",
        "đang hoạt động",
        "online",
        "trực tuyến",
        "reply",
        "trả lời",
        // Zalo / chat media filter tabs & UI actions
        "tất cả",
        "ảnh",
        "file",
        "link",
        "văn bản",
        "bộ sưu tập",
        "hd",
        "dán",
        "tự động điền",
        "ghi âm",
        "tìm kiếm",
        "chia sẻ",
    )

    private val UI_NOISE_PREFIXES = listOf(
        "mở bàn phím",
        "mở nơi gửi",
        "mở nơi soạn",
        "chọn ảnh",
        "chụp ảnh",
        "nút ",
        "biểu tượng ",
    )

    fun extractSnapshot(
        packageName: String,
        nodes: List<RawScreenNode>,
        screenWidth: Int,
        screenHeight: Int,
        maxMessages: Int = 12,
        timestampMs: Long = System.currentTimeMillis(),
        sourceMethod: String = "accessibility",
    ): ChatScreenSnapshot {
        val safeWidth = screenWidth.coerceAtLeast(1)
        val safeHeight = screenHeight.coerceAtLeast(1)

        // Detect chat input bar vertical position so flanking emoji/mic/attach/send icons are excluded
        val inputBarTopY = nodes
            .filter { it.isEditable && it.top > safeHeight * 0.35f }
            .minOfOrNull { it.top }
        val bottomCutoffY = inputBarTopY?.let { it - (safeHeight * 0.015f).toInt() }

        // Filter valid non-editable leaf nodes
        val cleaned = nodes.filter { node ->
            val t = node.text.trim()
            val lower = t.lowercase()
            if (t.isEmpty() || t.length > 1500) return@filter false
            if (node.isEditable) return@filter false
            if (node.hasTextChildren) return@filter false
            if (node.right <= node.left || node.bottom <= node.top) return@filter false
            if (node.left < -5 || node.right > safeWidth + 20) return@filter false
            if (bottomCutoffY != null && node.top >= bottomCutoffY) return@filter false
            if (TIME_ONLY_REGEX.matches(t)) return@filter false
            if (DATE_HEADER_REGEX.matches(t)) return@filter false
            if (lower in UI_NOISE) return@filter false
            if (UI_NOISE_PREFIXES.any { lower.startsWith(it) }) return@filter false
            // Exclude very narrow single-symbol icon labels
            if (t.length == 1 && !t[0].isLetterOrDigit()) return@filter false
            true
        }

        // Deduplicate identical text overlapping at roughly the same vertical position
        val uniqueNodes = mutableListOf<RawScreenNode>()
        for (node in cleaned) {
            val trimmed = node.text.trim()
            val duplicate = uniqueNodes.any { existing ->
                existing.text.trim() == trimmed && abs(existing.top - node.top) < (safeHeight * 0.03f)
            }
            if (!duplicate) {
                uniqueNodes.add(node.copy(text = trimmed))
            }
        }

        // Detect optional contact title in the top header zone
        val headerLimit = (safeHeight * 0.14f).toInt()
        val contactTitle = uniqueNodes
            .filter { it.bottom <= headerLimit && it.text.length in 2..40 }
            .minByOrNull { it.top }
            ?.text

        // Message body area (below top header & filter tab strip)
        val bodyTopMin = (safeHeight * 0.11f).toInt()
        val tabZoneBottom = (safeHeight * 0.17f).toInt()
        val bodyCandidates = uniqueNodes
            .filter { node ->
                if (node.top < bodyTopMin) return@filter false
                if (node.bottom <= tabZoneBottom && node.text.length <= 12) return@filter false
                true
            }
            .sortedBy { it.top }

        val messages = mutableListOf<ScreenChatMessage>()
        var nextId = 1
        for (node in bodyCandidates) {
            // Skip tiny metadata labels sitting right next to edge with 1-2 chars
            if (node.text.length < 2 && !node.text.any { it.isLetterOrDigit() }) continue

            val role = classifyRole(node, safeWidth)
            val prev = messages.lastOrNull()
            // Merge split lines that belong to the same bubble (same side, very close vertically)
            if (prev != null &&
                prev.role == role &&
                role != ChatRole.UNKNOWN &&
                node.top - prev.topY in 0..(safeHeight * 0.045f).toInt() &&
                prev.text.length + node.text.length < 400
            ) {
                messages[messages.lastIndex] = prev.copy(
                    text = "${prev.text}\n${node.text}",
                )
            } else {
                messages.add(
                    ScreenChatMessage(
                        id = nextId++,
                        role = role,
                        text = node.text,
                        topY = node.top,
                    ),
                )
            }
        }

        return ChatScreenSnapshot(
            packageName = packageName,
            contactTitle = contactTitle,
            messages = messages.takeLast(maxMessages),
            timestampMs = timestampMs,
            sourceMethod = sourceMethod,
        )
    }

    fun classifyRole(node: RawScreenNode, screenWidth: Int): ChatRole {
        val leftMargin = node.left.coerceAtLeast(0)
        val rightMargin = (screenWidth - node.right).coerceAtLeast(0)
        val threshold = (screenWidth * 0.08f).toInt()
        return when {
            rightMargin - leftMargin > threshold -> ChatRole.PARTNER
            leftMargin - rightMargin > threshold -> ChatRole.ME
            else -> ChatRole.UNKNOWN
        }
    }
}
