package com.kbtr.aikeyboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kbtr.aikeyboard.SettingsDestination
import com.kbtr.aikeyboard.ai.LanguageCatalog
import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.ai.OfflineLlamaEngine
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.data.TypingLayoutMode

data class HomeHubRowSummary(
    val destination: SettingsDestination,
    val title: String,
    val subtitle: String,
)

object HomeHubSummaryFormatter {

    fun formatAll(settings: KbtrSettings, loadState: ModelLoadState): List<HomeHubRowSummary> = listOf(
        HomeHubRowSummary(
            destination = SettingsDestination.LANGUAGES,
            title = "Ngôn ngữ & Kiểu gõ",
            subtitle = formatLanguagesSummary(settings),
        ),
        HomeHubRowSummary(
            destination = SettingsDestination.ONLINE_AI,
            title = "AI Online & Chế độ dịch",
            subtitle = formatOnlineAiSummary(settings),
        ),
        HomeHubRowSummary(
            destination = SettingsDestination.OFFLINE_MODEL,
            title = "Model Local (Offline GGUF)",
            subtitle = formatOfflineModelSummary(settings, loadState),
        ),
        HomeHubRowSummary(
            destination = SettingsDestination.THEME,
            title = "Giao diện (Theme)",
            subtitle = formatThemeSummary(settings),
        ),
        HomeHubRowSummary(
            destination = SettingsDestination.LAYOUT_AND_UTILITIES,
            title = "Bố cục, Cử chỉ & Tiện ích",
            subtitle = formatLayoutAndUtilitiesSummary(settings),
        ),
        HomeHubRowSummary(
            destination = SettingsDestination.PLAYGROUND,
            title = "Phòng chat thử nghiệm (Playground)",
            subtitle = formatPlaygroundSummary(),
        ),
    )

    fun formatLanguagesSummary(settings: KbtrSettings): String {
        val layoutLabel = when (settings.typingLayoutMode) {
            TypingLayoutMode.VIETNAMESE_TELEX -> "VI Telex"
            TypingLayoutMode.ENGLISH_US -> "EN"
            TypingLayoutMode.CHINESE_PINYIN -> "简体中文 Pinyin"
        }
        val targetName = LanguageCatalog.resolveDisplayName(
            code = settings.targetLanguage,
            customLanguage = settings.customLanguage,
        )
        return "$layoutLabel • Dịch: $targetName • ${settings.tone.shortLabel}"
    }

    fun formatOnlineAiSummary(settings: KbtrSettings): String {
        val keyStatus = if (settings.hasOnlineApiKey()) "Đã có Key" else "Chưa có Key"
        return "${settings.engineMode.labelVi} • ${settings.onlineProvider.label} • $keyStatus"
    }

    fun formatOfflineModelSummary(settings: KbtrSettings, loadState: ModelLoadState): String {
        val modelName = settings.activeOfflineModelName.ifBlank { "Chưa chọn model" }
        val ramStatus = when (loadState) {
            ModelLoadState.READY -> "Đã nạp RAM"
            ModelLoadState.LOADING -> "Đang nạp..."
            ModelLoadState.UNLOADED -> "Chưa nạp"
            ModelLoadState.ERROR -> "Lỗi nạp"
        }
        val idleLabel = if (settings.autoUnloadMinutes > 0) "${settings.autoUnloadMinutes}p" else "Không tắt"
        return "$modelName • $ramStatus • Tự tắt: $idleLabel"
    }

    fun formatThemeSummary(settings: KbtrSettings): String {
        val themeName = when {
            settings.themePresetId == KeyboardThemePresets.AUTO_SYSTEM_ID -> "Theo hệ thống"
            else -> settings.customThemes.firstOrNull { it.id == settings.themePresetId }?.name
                ?: KeyboardThemePresets.findById(settings.themePresetId)?.nameVi
                ?: "Tùy chỉnh"
        }
        return if (settings.themeWallpaperPath.isNotBlank()) {
            "$themeName • Ảnh nền"
        } else {
            themeName
        }
    }

    fun formatLayoutAndUtilitiesSummary(settings: KbtrSettings): String {
        val oneHanded = when (settings.oneHandedMode) {
            OneHandedMode.OFF -> "Một tay: Tắt"
            OneHandedMode.LEFT -> "Một tay: Trái"
            OneHandedMode.RIGHT -> "Một tay: Phải"
        }
        val clipboard = if (settings.clipboardEnabled) "Clipboard: Bật" else "Clipboard: Tắt"
        return "Cao ${settings.keyboardHeightPercent}% • $oneHanded • $clipboard"
    }

    fun formatPlaygroundSummary(): String =
        "Thử gõ, dịch AI đồng bộ & gợi ý trả lời theo ngữ cảnh mẫu"
}

@Composable
fun HomeHubScreen(
    onNavigate: (SettingsDestination) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val engine = remember { OfflineLlamaEngine.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val loadState by engine.loadState.collectAsState()

    val rows = remember(settings, loadState) {
        HomeHubSummaryFormatter.formatAll(settings, loadState)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Kbtr AI Keyboard",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "v1.7",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        SetupStatusBanner()

        rows.forEach { item ->
            HomeHubCategoryRow(
                icon = iconForDestination(item.destination),
                title = item.title,
                subtitle = item.subtitle,
                onClick = { onNavigate(item.destination) },
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HomeHubCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun iconForDestination(destination: SettingsDestination): ImageVector = when (destination) {
    SettingsDestination.HOME -> Icons.Default.Tune
    SettingsDestination.LANGUAGES -> Icons.Default.Language
    SettingsDestination.ONLINE_AI -> Icons.Default.Cloud
    SettingsDestination.OFFLINE_MODEL -> Icons.Default.Memory
    SettingsDestination.THEME -> Icons.Default.Palette
    SettingsDestination.LAYOUT_AND_UTILITIES -> Icons.Default.Tune
    SettingsDestination.PLAYGROUND -> Icons.Default.Forum
}
