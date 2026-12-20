package com.kbtr.aikeyboard.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kbtr.aikeyboard.ai.LanguageCatalog
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.TypingLayoutMode

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    var langQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Chọn bố cục gõ phím, ngôn ngữ dịch đi/đến và giọng điệu mặc định.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Keyboard languages & layouts
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Ngôn ngữ và bố cục bàn phím",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                KeyboardLanguageLayoutRow(
                    title = "Tiếng Việt (Việt Nam)",
                    subtitle = "QWERTY (Telex)",
                    active = settings.typingLayoutMode == TypingLayoutMode.VIETNAMESE_TELEX,
                    onActivate = { prefs.setTypingLayoutMode(TypingLayoutMode.VIETNAMESE_TELEX) },
                )

                HorizontalDivider()

                KeyboardLanguageLayoutRow(
                    title = "English (US)",
                    subtitle = "QWERTY",
                    active = settings.typingLayoutMode == TypingLayoutMode.ENGLISH_US,
                    onActivate = { prefs.setTypingLayoutMode(TypingLayoutMode.ENGLISH_US) },
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = settings.chinesePinyinEnabled) {
                            prefs.setTypingLayoutMode(TypingLayoutMode.CHINESE_PINYIN)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("简体中文", fontWeight = FontWeight.Medium)
                        Text(
                            "拼音 (Pinyin Offline)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (settings.chinesePinyinEnabled) {
                        val zhActive = settings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN
                        FilterChip(
                            selected = zhActive,
                            onClick = { prefs.setTypingLayoutMode(TypingLayoutMode.CHINESE_PINYIN) },
                            label = { Text(if (zhActive) "Đang dùng" else "Chọn") },
                        )
                    }
                    Switch(
                        checked = settings.chinesePinyinEnabled,
                        onCheckedChange = { prefs.setChinesePinyinEnabled(it) },
                    )
                }

                Text(
                    "Chạm nhanh phím 🌐 trên thanh công cụ bàn phím để chuyển đổi nhanh giữa các bố cục đang bật; nhấn giữ 🌐 để mở bộ chọn bàn phím Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // AI Translation Language configuration
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ngôn ngữ dịch (Tự phát hiện nguồn)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Ngôn ngữ đích khi gửi đi: ${LanguageCatalog.resolveDisplayName(settings.targetLanguage, settings.customLanguage)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                OutlinedTextField(
                    value = langQuery,
                    onValueChange = { langQuery = it },
                    label = { Text("Tìm ngôn ngữ trong 45+ thứ tiếng...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                val matches = remember(langQuery) {
                    LanguageCatalog.search(langQuery, includeAutoPartner = true).take(14)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(matches) { opt ->
                        FilterChip(
                            selected = settings.targetLanguage == opt.code,
                            onClick = { prefs.setTargetLanguage(opt.code) },
                            label = {
                                Text(if (opt.code == LanguageCatalog.AUTO_PARTNER_CODE) "🤖 Auto theo đối phương" else "${opt.flag} ${opt.nameVi}")
                            },
                        )
                    }
                }

                OutlinedTextField(
                    value = settings.customLanguage,
                    onValueChange = {
                        prefs.setCustomLanguage(it)
                        if (it.isNotBlank()) prefs.setTargetLanguage(LanguageCatalog.CUSTOM_CODE)
                    },
                    label = { Text("Hoặc tự nhập ngôn ngữ / phương ngữ bất kỳ") },
                    placeholder = { Text("vd: Tiếng Quảng Đông, Kansai-ben, Formal UK English...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                Text(
                    "Ngôn ngữ để bạn đọc tin nhắn đến:",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("vi", "en", "zh-Hans", "ja", "ko")) { code ->
                        val opt = LanguageCatalog.findByCode(code) ?: return@items
                        FilterChip(
                            selected = settings.readingLanguage == code,
                            onClick = { prefs.setReadingLanguage(code) },
                            label = { Text("${opt.flag} ${opt.nameVi}") },
                        )
                    }
                }
            }
        }

        // Tone & persona
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Giọng điệu & Xưng hô mặc định", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TranslationTone.entries) { tone ->
                        FilterChip(
                            selected = settings.tone == tone,
                            onClick = { prefs.setTone(tone) },
                            label = { Text(tone.labelVi) },
                        )
                    }
                }
                OutlinedTextField(
                    value = settings.personaNote,
                    onValueChange = { prefs.setPersonaNote(it) },
                    label = { Text("Ghi chú xưng hô / ngữ cảnh (tùy chọn)") },
                    placeholder = { Text("vd: Mình là nam, xưng anh-em thân mật, tránh nói quá sến...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
        }

        Text(
            "💡 Mẹo: Tùy chỉnh giao diện bàn phím vào mục Giao diện (Theme); kích thước, một tay, cử chỉ & Clipboard vào mục Bố cục, Cử chỉ & Tiện ích.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun KeyboardLanguageLayoutRow(
    title: String,
    subtitle: String,
    active: Boolean,
    onActivate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onActivate)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilterChip(
            selected = active,
            onClick = onActivate,
            label = { Text(if (active) "Đang dùng" else "Chọn") },
        )
    }
}
