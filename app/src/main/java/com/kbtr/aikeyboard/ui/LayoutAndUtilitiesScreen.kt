package com.kbtr.aikeyboard.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SentimentSatisfied
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryManager
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.EmojiSizingConfig
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.KbtrSettingsBounds
import com.kbtr.aikeyboard.data.KeyFontStyle
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.ime.ToolbarCustomizationPolicy
import kotlin.math.roundToInt

private val PREVIEW_EMOJIS = listOf("😂", "😘", "😀", "❤️", "😭", "😎", "🔥", "🎉")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutAndUtilitiesScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val clipboardManager = remember { ClipboardHistoryManager.getInstance(context) }
    val settings by prefs.settings.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var hasMediaPerm by remember { mutableStateOf(clipboardManager.hasMediaImagesPermission()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMediaPerm = clipboardManager.hasMediaImagesPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMediaPerm = granted
        if (granted) clipboardManager.refreshFromSystem()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Kích thước & Một tay", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Cử chỉ & Phím tắt", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Âm thanh & Nhớ tạm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (selectedTab) {
                0 -> LayoutAndSizingTab(settings = settings, prefs = prefs)
                1 -> GesturesAndShortcutsTab(settings = settings, prefs = prefs)
                else -> SoundHapticClipboardTab(
                    settings = settings,
                    prefs = prefs,
                    clipboardManager = clipboardManager,
                    hasMediaPerm = hasMediaPerm,
                    onRequestMediaPerm = {
                        mediaPermLauncher.launch(clipboardManager.requiredMediaPermission())
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LayoutAndSizingTab(
    settings: KbtrSettings,
    prefs: AppPreferences,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Kích thước & Bàn phím một tay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Text(
                "Bàn phím một tay: ${settings.oneHandedMode.labelVi}",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OneHandedMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.oneHandedMode == mode,
                        onClick = { prefs.setOneHandedMode(mode) },
                        label = { Text(mode.labelVi) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            Text(
                text = "Chiều cao bàn phím: ${settings.keyboardHeightPercent}%",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(95 to "Thấp 95%", 105 to "Vừa 105%", 112 to "Cao 112%", 125 to "Rất cao 125%")) { (pct, label) ->
                    FilterChip(
                        selected = settings.keyboardHeightPercent == pct,
                        onClick = { prefs.setKeyboardHeightPercent(pct) },
                        label = { Text(label) },
                    )
                }
            }
            Slider(
                value = settings.keyboardHeightPercent.toFloat(),
                onValueChange = { prefs.setKeyboardHeightPercent(it.roundToInt()) },
                valueRange = 85f..135f,
            )

            Text(
                text = "Nâng đáy bàn phím: ${settings.keyboardBottomLiftDp} dp",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Tạo khoảng đệm dưới đáy để bàn phím cao ráo, không bị sát thanh cử chỉ.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0, 16, 24, 36, 48)) { dpVal ->
                    FilterChip(
                        selected = settings.keyboardBottomLiftDp == dpVal,
                        onClick = { prefs.setKeyboardBottomLiftDp(dpVal) },
                        label = { Text("${dpVal}dp") },
                    )
                }
            }
            Slider(
                value = settings.keyboardBottomLiftDp.toFloat(),
                onValueChange = { prefs.setKeyboardBottomLiftDp(it.roundToInt()) },
                valueRange = 0f..56f,
            )
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Phông chữ & Cỡ chữ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Text(
                "Phông chữ phím: ${settings.keyFontStyle.labelVi}",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(KeyFontStyle.entries) { style ->
                    val (chipFamily, chipWeight) = fontStyleCompose(style)
                    FilterChip(
                        selected = settings.keyFontStyle == style,
                        onClick = { prefs.setKeyFontStyle(style) },
                        label = {
                            Text(
                                style.labelVi,
                                fontFamily = chipFamily,
                                fontWeight = chipWeight,
                            )
                        },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            Text(
                "Cỡ chữ phím: ${settings.keyFontSizePercent}%",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("TT", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Slider(
                    value = settings.keyFontSizePercent.toFloat(),
                    onValueChange = { prefs.setKeyFontSizePercent(it.roundToInt()) },
                    valueRange = KbtrSettingsBounds.KEY_FONT_SIZE_MIN_PCT.toFloat()..KbtrSettingsBounds.KEY_FONT_SIZE_MAX_PCT.toFloat(),
                    modifier = Modifier.weight(1f),
                )
                Text("TT", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = { prefs.setKeyFontSizePercent(KbtrSettingsBounds.KEY_FONT_SIZE_DEFAULT_PCT) },
                modifier = Modifier.fillMaxWidth(),
                enabled = settings.keyFontSizePercent != KbtrSettingsBounds.KEY_FONT_SIZE_DEFAULT_PCT,
            ) {
                Text("Sử dụng cỡ chữ mặc định (100%)")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            val emojiMetrics = EmojiSizingConfig.forLevel(settings.emojiSizeLevel)
            Text(
                "Kích thước biểu tượng cảm xúc: ${emojiMetrics.labelVi}",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Đặt kích thước và số lượng biểu tượng cảm xúc hiển thị trong một hàng",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PREVIEW_EMOJIS.forEach { emoji ->
                    Text(text = emoji, fontSize = emojiMetrics.emojiTextSp.sp)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.SentimentSatisfied,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = settings.emojiSizeLevel.toFloat(),
                    onValueChange = { prefs.setEmojiSizeLevel(it.roundToInt()) },
                    valueRange = KbtrSettingsBounds.EMOJI_SIZE_LEVEL_MIN.toFloat()..KbtrSettingsBounds.EMOJI_SIZE_LEVEL_MAX.toFloat(),
                    steps = 3,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Default.SentimentSatisfied,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = { prefs.setEmojiSizeLevel(KbtrSettingsBounds.EMOJI_SIZE_LEVEL_DEFAULT) },
                modifier = Modifier.fillMaxWidth(),
                enabled = settings.emojiSizeLevel != KbtrSettingsBounds.EMOJI_SIZE_LEVEL_DEFAULT,
            ) {
                Text("Dùng kích thước mặc định")
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Phím hiển thị & Hàng số", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            LayoutToggleRow(
                "Hàng phím số riêng",
                "Hiện thêm hàng 1–0 phía trên (khi tắt vẫn vuốt/nhấn giữ Q–P để gõ số nhanh)",
                settings.showNumberRow,
            ) { prefs.setShowNumberRow(it) }

            LayoutToggleRow(
                "Hàng số cho mật khẩu",
                "Luôn hiển thị hàng 1–0 trên QWERTY để nhập mật khẩu thuận tiện hơn",
                settings.numberRowForPassword,
            ) { prefs.setNumberRowForPassword(it) }

            LayoutToggleRow(
                "Phím dấu phẩy (,)",
                "Hiện phím dấu phẩy trên hàng phím dưới (nhấn giữ , rồi trượt: ⚙ Cài đặt / Một tay)",
                settings.showCommaKey,
            ) { prefs.setShowCommaKey(it) }

            LayoutToggleRow(
                "Phím dấu chấm (.)",
                "Hiện phím dấu chấm trên hàng phím dưới (nhấn giữ . rồi trượt để chọn dấu câu nhanh)",
                settings.showPeriodKey,
            ) { prefs.setShowPeriodKey(it) }
        }
    }
}

@Composable
private fun GesturesAndShortcutsTab(
    settings: KbtrSettings,
    prefs: AppPreferences,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Kiểu gõ & Phím tắt thông minh", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            LayoutToggleRow(
                "Gõ Tiếng Việt Telex",
                "Bật để gõ dấu Telex ngay trên phím",
                settings.telexEnabled,
            ) { prefs.setTelexEnabled(it) }

            LayoutToggleRow(
                "Tự viết hoa đầu câu",
                "Tự bật Shift sau dấu chấm",
                settings.autoCapitalize,
            ) { prefs.setAutoCapitalize(it) }

            LayoutToggleRow(
                "Thêm dấu chấm khi nhấn hai phím cách",
                "Nhấn đúp vào phím cách để thêm dấu chấm, theo sau là dấu cách",
                settings.doubleSpacePeriod,
            ) { prefs.setDoubleSpacePeriod(it) }

            LayoutToggleRow(
                "Dấu cách tự động sau chấm câu",
                "Tự động chèn khoảng trắng sau , . ! ? ; :",
                settings.autoSpaceAfterPunctuation,
            ) { prefs.setAutoSpaceAfterPunctuation(it) }

            LayoutToggleRow(
                "Tự động chuyển sau khi nhập dấu nháy đơn",
                "Tự động chuyển về bàn phím chữ cái sau khi nhập dấu nháy đơn (')",
                settings.autoReturnAfterApostrophe,
            ) { prefs.setAutoReturnAfterApostrophe(it) }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cử chỉ & Thời gian chạm giữ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            LayoutToggleRow(
                "Vuốt phím để nhập ký hiệu",
                "Chạm vào một phím rồi kéo xuống để nhập ký hiệu gợi ý của phím đó",
                settings.swipeDownForSymbols,
            ) { prefs.setSwipeDownForSymbols(it) }

            LayoutToggleRow(
                "Chạm và giữ các phím để nhập ký hiệu",
                "Nhấn giữ phím chữ để chèn nhanh số hoặc ký hiệu gợi ý",
                settings.longPressForSymbols,
            ) { prefs.setLongPressForSymbols(it) }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Thời gian chạm và giữ: ${settings.longPressDelayMs} ms",
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilterChip(
                        selected = settings.longPressDelayMs == KbtrSettingsBounds.LONG_PRESS_DELAY_DEFAULT_MS,
                        onClick = { prefs.setLongPressDelayMs(KbtrSettingsBounds.LONG_PRESS_DELAY_DEFAULT_MS) },
                        label = { Text("240 ms") },
                    )
                }
                Slider(
                    value = settings.longPressDelayMs.toFloat(),
                    onValueChange = { prefs.setLongPressDelayMs(it.roundToInt()) },
                    valueRange = KbtrSettingsBounds.LONG_PRESS_DELAY_MIN_MS.toFloat()..KbtrSettingsBounds.LONG_PRESS_DELAY_MAX_MS.toFloat(),
                )
            }

            LayoutToggleRow(
                "Cửa sổ bật lên của phím",
                "Hiện chỉ báo để xem bạn đang nhấn phím nào",
                settings.keyPopupEnabled,
            ) { prefs.setKeyPopupEnabled(it) }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            LayoutToggleRow(
                "Xoá bằng thao tác trượt",
                "Xoá từ bằng cách lướt từ phím \"Xoá\" (⌫) sang trái",
                settings.swipeBackspaceDeleteWord,
            ) { prefs.setSwipeBackspaceDeleteWord(it) }

            LayoutToggleRow(
                "Điều khiển con trỏ bằng thao tác trượt",
                "Trượt ngón tay trên phím cách để di chuyển con trỏ",
                settings.spacebarCursorControl,
            ) { prefs.setSpacebarCursorControl(it) }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Thanh công cụ nhanh", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "Đang ghim ${settings.pinnedToolbarTools.size}/${ToolbarCustomizationPolicy.MAX_PINNED_SLOTS} công cụ: " +
                    settings.pinnedToolbarTools.joinToString(" • ") { it.titleVi } +
                    ". Mở nút lưới ⊞ trên bàn phím, giữ và kéo một ô lên thanh để ghim.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { prefs.resetPinnedToolbarTools() },
                modifier = Modifier.fillMaxWidth(),
                enabled = settings.pinnedToolbarTools != ToolbarCustomizationPolicy.DEFAULT_PINNED,
            ) {
                Text("Đặt lại thanh công cụ mặc định")
            }
        }
    }
}

@Composable
private fun SoundHapticClipboardTab(
    settings: KbtrSettings,
    prefs: AppPreferences,
    clipboardManager: ClipboardHistoryManager,
    hasMediaPerm: Boolean,
    onRequestMediaPerm: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Âm thanh & Rung phản hồi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            LayoutToggleRow(
                "Âm thanh",
                "Phát âm thanh khi nhấn phím",
                settings.keypressSoundEnabled,
            ) { prefs.setKeypressSoundEnabled(it) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val volText = if (settings.keypressSoundVolumePercent < 0) {
                    "Mặc định hệ thống"
                } else {
                    "${settings.keypressSoundVolumePercent}%"
                }
                Text(
                    "Âm lượng: $volText",
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (settings.keypressSoundEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilterChip(
                    selected = settings.keypressSoundVolumePercent < 0,
                    onClick = { prefs.setKeypressSoundVolumePercent(-1) },
                    enabled = settings.keypressSoundEnabled,
                    label = { Text("Mặc định hệ thống") },
                )
            }
            Slider(
                value = (if (settings.keypressSoundVolumePercent < 0) 50 else settings.keypressSoundVolumePercent).toFloat(),
                onValueChange = { prefs.setKeypressSoundVolumePercent(it.roundToInt()) },
                valueRange = 0f..100f,
                enabled = settings.keypressSoundEnabled,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            LayoutToggleRow(
                "Rung khi thao tác với bàn phím",
                "Phản hồi rung nhẹ khi bấm phím (Haptic)",
                settings.hapticEnabled,
            ) { prefs.setHapticEnabled(it) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hapticText = if (settings.hapticStrengthPercent < 0) {
                    "Mặc định hệ thống"
                } else {
                    "${settings.hapticStrengthPercent}%"
                }
                Text(
                    "Cường độ rung khi nhấn phím: $hapticText",
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (settings.hapticEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilterChip(
                    selected = settings.hapticStrengthPercent < 0,
                    onClick = { prefs.setHapticStrengthPercent(-1) },
                    enabled = settings.hapticEnabled,
                    label = { Text("Mặc định hệ thống") },
                )
            }
            Slider(
                value = (if (settings.hapticStrengthPercent < 0) 50 else settings.hapticStrengthPercent).toFloat(),
                onValueChange = { prefs.setHapticStrengthPercent(it.roundToInt()) },
                valueRange = 0f..100f,
                enabled = settings.hapticEnabled,
            )
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bảng nhớ tạm (Clipboard)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            LayoutToggleRow(
                "Bảng nhớ tạm (Clipboard)",
                "Lưu tối đa 10 văn bản & ảnh chụp màn hình, tự xóa sau 10 phút",
                settings.clipboardEnabled,
            ) {
                prefs.setClipboardEnabled(it)
                if (!it) clipboardManager.clearAll() else clipboardManager.refreshFromSystem()
            }

            if (settings.clipboardEnabled && !hasMediaPerm) {
                Button(
                    onClick = onRequestMediaPerm,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text("Cấp quyền tự lưu ảnh chụp màn hình")
                }
            } else if (settings.clipboardEnabled) {
                Text(
                    text = "✅ Đã có quyền tự lưu ảnh chụp màn hình (tối đa 10 mục, tự xóa sau 10 phút)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

private fun fontStyleCompose(style: KeyFontStyle): Pair<FontFamily, FontWeight> {
    return when (style) {
        KeyFontStyle.DEFAULT -> FontFamily.Default to FontWeight.Medium
        KeyFontStyle.BOLD -> FontFamily.Default to FontWeight.Bold
        KeyFontStyle.SERIF -> FontFamily.Serif to FontWeight.Medium
        KeyFontStyle.MONOSPACE -> FontFamily.Monospace to FontWeight.Medium
    }
}

@Composable
private fun LayoutToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
