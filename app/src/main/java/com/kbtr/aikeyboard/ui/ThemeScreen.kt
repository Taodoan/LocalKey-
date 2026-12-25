package com.kbtr.aikeyboard.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardCapslock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SentimentSatisfied
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.CustomThemePreset
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.KeyFontStyle
import com.kbtr.aikeyboard.data.KeyboardThemePreset
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.KeyboardThemeResolver
import com.kbtr.aikeyboard.data.ThemeWallpaperHelper
import com.kbtr.aikeyboard.data.TypingLayoutMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private sealed class PreviewThemeTarget {
    data class Custom(val preset: CustomThemePreset) : PreviewThemeTarget()
    data class BuiltIn(val preset: KeyboardThemePreset) : PreviewThemeTarget()
    data object AutoSystem : PreviewThemeTarget()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val isSystemDark = isSystemInDarkTheme()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSaveCustomThemeDialog by remember { mutableStateOf(false) }
    var customThemeNameInput by remember { mutableStateOf("") }

    var previewTarget by remember { mutableStateOf<PreviewThemeTarget?>(null) }
    var previewShowBorders by remember { mutableStateOf(true) }

    val openPreview: (PreviewThemeTarget) -> Unit = { target ->
        previewTarget = target
        previewShowBorders = when (target) {
            is PreviewThemeTarget.Custom -> target.preset.showKeyBorders
            is PreviewThemeTarget.BuiltIn -> target.preset.showKeyBorders
            PreviewThemeTarget.AutoSystem -> settings.themeShowKeyBorders
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    ThemeWallpaperHelper.saveWallpaperFromUri(context, uri)
                }
                if (savedPath != null) {
                    if (settings.themePresetId == KeyboardThemePresets.AUTO_SYSTEM_ID) {
                        prefs.setThemeBgColors(settings.themeBgStartColor, settings.themeBgEndColor)
                    }
                    prefs.setThemeWallpaper(savedPath)
                }
            }
        }
    }

    val createPhotoThemePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    val tempPath = ThemeWallpaperHelper.saveWallpaperFromUri(context, uri)
                    if (tempPath != null) {
                        val cloneId = "u_${System.currentTimeMillis()}"
                        ThemeWallpaperHelper.cloneWallpaperForCustomTheme(
                            context = context,
                            sourcePath = tempPath,
                            themeId = cloneId,
                        )
                    } else {
                        ""
                    }
                }
                if (savedPath.isNotBlank()) {
                    val created = prefs.createCustomPhotoTheme(
                        name = "Ảnh nền #${settings.customThemes.size + 1}",
                        wallpaperPath = savedPath,
                        showKeyBorders = true,
                    )
                    openPreview(PreviewThemeTarget.Custom(created))
                }
            }
        }
    }

    if (showSaveCustomThemeDialog) {
        val defaultName = "Giao diện #${settings.customThemes.size + 1}"
        AlertDialog(
            onDismissRequest = { showSaveCustomThemeDialog = false },
            title = { Text("Lưu vào Giao diện của tôi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Lưu toàn bộ màu nền, ảnh nền, kiểu phím hiện tại thành thẻ riêng để chuyển nhanh 1 chạm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = customThemeNameInput,
                        onValueChange = { customThemeNameInput = it },
                        label = { Text("Tên giao diện (tùy chọn)") },
                        placeholder = { Text(defaultName) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val nameToSave = customThemeNameInput.trim().ifBlank { defaultName }
                        val activeWallpaper = settings.themeWallpaperPath
                        showSaveCustomThemeDialog = false
                        customThemeNameInput = ""
                        scope.launch {
                            val clonedPath = if (ThemeWallpaperHelper.hasWallpaper(activeWallpaper)) {
                                withContext(Dispatchers.IO) {
                                    val cloneId = "u_${System.currentTimeMillis()}"
                                    ThemeWallpaperHelper.cloneWallpaperForCustomTheme(
                                        context = context,
                                        sourcePath = activeWallpaper,
                                        themeId = cloneId,
                                    )
                                }
                            } else {
                                ""
                            }
                            prefs.saveCurrentAsCustomTheme(
                                name = nameToSave,
                                copiedWallpaperPath = clonedPath,
                            )
                        }
                    },
                ) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveCustomThemeDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    val activePreview = previewTarget
    if (activePreview != null) {
        ThemePreviewBottomSheet(
            target = activePreview,
            settings = settings,
            isSystemDark = isSystemDark,
            showKeyBorders = previewShowBorders,
            onToggleKeyBorders = { previewShowBorders = it },
            onDismiss = { previewTarget = null },
            onEdit = {
                when (activePreview) {
                    is PreviewThemeTarget.Custom -> {
                        val updated = prefs.updateCustomThemeBorders(activePreview.preset.id, previewShowBorders)
                            ?: activePreview.preset.copy(showKeyBorders = previewShowBorders)
                        prefs.applyCustomTheme(updated)
                    }
                    is PreviewThemeTarget.BuiltIn -> {
                        prefs.applyThemePreset(activePreview.preset.copy(showKeyBorders = previewShowBorders))
                    }
                    PreviewThemeTarget.AutoSystem -> {
                        prefs.applyAutoSystemTheme()
                        prefs.setThemeShowKeyBorders(previewShowBorders)
                    }
                }
                previewTarget = null
                selectedTab = 1
            },
            onDelete = if (activePreview is PreviewThemeTarget.Custom) {
                {
                    val removedPath = activePreview.preset.wallpaperPath
                    prefs.deleteCustomTheme(activePreview.preset.id)
                    val updated = prefs.settings.value
                    ThemeWallpaperHelper.deleteFileIfUnreferenced(
                        path = removedPath,
                        activePath = updated.themeWallpaperPath,
                        customThemes = updated.customThemes,
                    )
                    previewTarget = null
                }
            } else {
                null
            },
            onApply = {
                when (activePreview) {
                    is PreviewThemeTarget.Custom -> {
                        val updated = prefs.updateCustomThemeBorders(activePreview.preset.id, previewShowBorders)
                            ?: activePreview.preset.copy(showKeyBorders = previewShowBorders)
                        prefs.applyCustomTheme(updated)
                    }
                    is PreviewThemeTarget.BuiltIn -> {
                        prefs.applyThemePreset(activePreview.preset.copy(showKeyBorders = previewShowBorders))
                    }
                    PreviewThemeTarget.AutoSystem -> {
                        prefs.applyAutoSystemTheme()
                        prefs.setThemeShowKeyBorders(previewShowBorders)
                    }
                }
                previewTarget = null
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            MiniKeyboardPreview(settings)
        }

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Kho Theme & Của tôi", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Tùy chỉnh Nền & Phím", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (selectedTab == 0) {
                ThemeCatalogTab(
                    settings = settings,
                    onPickNewPhotoTheme = { createPhotoThemePicker.launch("image/*") },
                    onRequestSaveCustomTheme = {
                        customThemeNameInput = ""
                        showSaveCustomThemeDialog = true
                    },
                    onPreviewTarget = openPreview,
                )
            } else {
                ThemeCustomizationTab(
                    settings = settings,
                    prefs = prefs,
                    onPickWallpaper = { wallpaperPicker.launch("image/*") },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ThemeCatalogTab(
    settings: KbtrSettings,
    onPickNewPhotoTheme: () -> Unit,
    onRequestSaveCustomTheme: () -> Unit,
    onPreviewTarget: (PreviewThemeTarget) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Giao diện của tôi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onRequestSaveCustomTheme) {
                    Text("Lưu hiện tại")
                }
            }
            Text(
                "Bấm dấu [+] để tạo giao diện từ ảnh nền, hoặc chạm vào thẻ bất kỳ để xem trước & bật/tắt viền phím.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "add_photo_theme") {
                    Box(
                        modifier = Modifier
                            .width(104.dp)
                            .height(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable(onClick = onPickNewPhotoTheme),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Tạo giao diện từ ảnh",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                items(settings.customThemes, key = { it.id }) { custom ->
                    val selected = settings.themePresetId == custom.id
                    CustomThemeCard(
                        preset = custom,
                        selected = selected,
                        onClick = { onPreviewTarget(PreviewThemeTarget.Custom(custom)) },
                    )
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Mặc định & Tự động", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val autoSelected = settings.themePresetId == KeyboardThemePresets.AUTO_SYSTEM_ID
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = KeyboardThemePresets.AUTO_SYSTEM_ID) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(104.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                width = if (autoSelected) 2.dp else 1.dp,
                                color = if (autoSelected) MaterialTheme.colorScheme.primary else Color(0x3394A3B8),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { onPreviewTarget(PreviewThemeTarget.AutoSystem) }
                            .padding(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        ) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(Color(0xFFEEF2F6)),
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(Color(0xFF0F172A)),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0x6694A3B8)),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 12.dp, height = 7.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFF3B82F6)),
                                )
                            }
                            if (autoSelected) {
                                SelectedCheckBadge(modifier = Modifier.align(Alignment.Center))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Theo hệ thống",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (autoSelected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                items(
                    items = listOfNotNull(
                        KeyboardThemePresets.findById("frosted_light"),
                        KeyboardThemePresets.findById("midnight"),
                    ),
                    key = { "default_${it.id}" },
                ) { preset ->
                    BuiltInThemeCard(
                        preset = preset,
                        selected = settings.themePresetId == preset.id,
                        onClick = { onPreviewTarget(PreviewThemeTarget.BuiltIn(preset)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Text("Bộ Theme có sẵn", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(KeyboardThemePresets.ALL, key = { it.id }) { preset ->
                    BuiltInThemeCard(
                        preset = preset,
                        selected = settings.themePresetId == preset.id,
                        onClick = { onPreviewTarget(PreviewThemeTarget.BuiltIn(preset)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeCustomizationTab(
    settings: KbtrSettings,
    prefs: AppPreferences,
    onPickWallpaper: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chỉnh Nền & Ảnh nền", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val hasWallpaper = ThemeWallpaperHelper.hasWallpaper(settings.themeWallpaperPath)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onPickWallpaper,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (hasWallpaper) "Đổi ảnh nền" else "Chọn ảnh nền từ máy")
                }
                if (hasWallpaper) {
                    OutlinedButton(
                        onClick = {
                            ThemeWallpaperHelper.deleteFileIfUnreferenced(
                                path = settings.themeWallpaperPath,
                                activePath = "",
                                customThemes = settings.customThemes,
                            )
                            prefs.clearThemeWallpaper()
                        },
                    ) {
                        Text("Xóa ảnh")
                    }
                }
            }

            if (hasWallpaper) {
                Text(
                    "Làm tối ảnh nền: ${settings.themeBgOverlayPercent}%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Slider(
                    value = settings.themeBgOverlayPercent.toFloat(),
                    onValueChange = { prefs.setThemeBgOverlayPercent(it.roundToInt()) },
                    valueRange = 0f..80f,
                )
            }

            Text("Màu nền (gradient)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(KeyboardThemePresets.BG_COLOR_SWATCHES) { (start, end) ->
                    val active = settings.themeBgStartColor == start && settings.themeBgEndColor == end
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(Color(start), Color(end))))
                            .border(
                                width = if (active) 2.5.dp else 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary else Color(0x5594A3B8),
                                shape = CircleShape,
                            )
                            .clickable { prefs.setThemeBgColors(start, end) },
                    )
                }
            }

            ColorSwatchRow(
                title = "Màu phím",
                swatches = KeyboardThemePresets.KEY_COLOR_SWATCHES,
                selected = settings.themeKeyColor,
                onSelect = { prefs.setThemeKeyColor(it) },
            )
            ColorSwatchRow(
                title = "Màu chữ phím",
                swatches = KeyboardThemePresets.TEXT_COLOR_SWATCHES,
                selected = settings.themeKeyTextColor,
                onSelect = { prefs.setThemeKeyTextColor(it) },
            )
            ColorSwatchRow(
                title = "Màu nhấn (Enter / Nút bật)",
                swatches = KeyboardThemePresets.ACCENT_COLOR_SWATCHES,
                selected = settings.themeAccentColor,
                onSelect = { prefs.setThemeAccentColor(it) },
            )
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Chỉnh Phím", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Text(
                "Độ mờ phím: ${settings.themeKeyOpacityPercent}%",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0 to "Trong suốt", 35 to "Kính mờ", 65 to "Mờ vừa", 92 to "Đậm")) { (pct, lbl) ->
                    FilterChip(
                        selected = settings.themeKeyOpacityPercent == pct,
                        onClick = { prefs.setThemeKeyOpacityPercent(pct) },
                        label = { Text("$pct% $lbl") },
                    )
                }
            }
            Slider(
                value = settings.themeKeyOpacityPercent.toFloat(),
                onValueChange = { prefs.setThemeKeyOpacityPercent(it.roundToInt()) },
                valueRange = 0f..100f,
            )

            Text(
                "Độ sát phím (khoảng cách): ${settings.themeKeyGapDp} dp",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0 to "Siêu sát", 1 to "Sát", 2 to "Chuẩn", 4 to "Thoáng")) { (gap, lbl) ->
                    FilterChip(
                        selected = settings.themeKeyGapDp == gap,
                        onClick = { prefs.setThemeKeyGapDp(gap) },
                        label = { Text("${gap}dp $lbl") },
                    )
                }
            }
            Slider(
                value = settings.themeKeyGapDp.toFloat(),
                onValueChange = { prefs.setThemeKeyGapDp(it.roundToInt()) },
                valueRange = 0f..6f,
                steps = 5,
            )

            Text(
                "Bo góc phím: ${settings.themeKeyCornerRadiusDp} dp",
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(2 to "Vuông", 8 to "Chuẩn", 14 to "Tròn")) { (rad, lbl) ->
                    FilterChip(
                        selected = settings.themeKeyCornerRadiusDp == rad,
                        onClick = { prefs.setThemeKeyCornerRadiusDp(rad) },
                        label = { Text("${rad}dp $lbl") },
                    )
                }
            }
            Slider(
                value = settings.themeKeyCornerRadiusDp.toFloat(),
                onValueChange = { prefs.setThemeKeyCornerRadiusDp(it.roundToInt()) },
                valueRange = 0f..16f,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Viền phím mảnh", fontWeight = FontWeight.Medium)
                    Text(
                        "Giúp phím trong suốt / kính mờ nổi rõ hơn trên ảnh nền",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.themeShowKeyBorders,
                    onCheckedChange = { prefs.setThemeShowKeyBorders(it) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePreviewBottomSheet(
    target: PreviewThemeTarget,
    settings: KbtrSettings,
    isSystemDark: Boolean,
    showKeyBorders: Boolean,
    onToggleKeyBorders: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)?,
    onApply: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewEffective = remember(target, isSystemDark, showKeyBorders) {
        when (target) {
            is PreviewThemeTarget.Custom -> KeyboardThemeResolver.EffectiveThemeColors(
                bgStartColor = target.preset.bgStartColor,
                bgEndColor = target.preset.bgEndColor,
                keyColor = target.preset.keyColor,
                keyTextColor = target.preset.keyTextColor,
                accentColor = target.preset.accentColor,
                keyOpacityPercent = target.preset.keyOpacityPercent,
                keyGapDp = target.preset.keyGapDp,
                keyCornerRadiusDp = target.preset.keyCornerRadiusDp,
                showKeyBorders = showKeyBorders,
                bgOverlayPercent = target.preset.bgOverlayPercent,
                wallpaperPath = target.preset.wallpaperPath,
                wallpaperVersion = target.preset.createdAtMs,
            )
            is PreviewThemeTarget.BuiltIn -> KeyboardThemeResolver.EffectiveThemeColors(
                bgStartColor = target.preset.bgStartColor,
                bgEndColor = target.preset.bgEndColor,
                keyColor = target.preset.keyColor,
                keyTextColor = target.preset.keyTextColor,
                accentColor = target.preset.accentColor,
                keyOpacityPercent = target.preset.keyOpacityPercent,
                keyGapDp = target.preset.keyGapDp,
                keyCornerRadiusDp = target.preset.keyCornerRadiusDp,
                showKeyBorders = showKeyBorders,
                bgOverlayPercent = target.preset.bgOverlayPercent,
                wallpaperPath = "",
                wallpaperVersion = 0L,
            )
            PreviewThemeTarget.AutoSystem -> {
                KeyboardThemeResolver.resolve(
                    settings.copy(
                        themePresetId = KeyboardThemePresets.AUTO_SYSTEM_ID,
                        themeShowKeyBorders = showKeyBorders,
                    ),
                    isSystemDark = isSystemDark,
                ).copy(showKeyBorders = showKeyBorders)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Chỉnh sửa giao diện",
                    )
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Xóa giao diện",
                        )
                    }
                }
            }

            FullKeyboardThemePreview(
                effective = previewEffective,
                settings = settings,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Đường viền phím",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
                Switch(
                    checked = showKeyBorders,
                    onCheckedChange = onToggleKeyBorders,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = "Hủy",
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = "Áp dụng",
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomThemeCard(
    preset: CustomThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val wallpaperBitmap = remember(preset.wallpaperPath) {
        if (ThemeWallpaperHelper.hasWallpaper(preset.wallpaperPath)) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(File(preset.wallpaperPath).absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .width(104.dp)
            .height(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(preset.bgStartColor), Color(preset.bgEndColor)),
                ),
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color(preset.accentColor) else Color(0x4494A3B8),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick),
    ) {
        if (wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap,
                contentDescription = preset.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = preset.bgOverlayPercent / 100f)),
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 7.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = if (preset.showKeyBorders) 0.42f else 0.55f)),
            )
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(preset.accentColor)),
            )
        }

        if (selected) {
            SelectedCheckBadge(
                modifier = Modifier.align(Alignment.Center),
                sizeDp = 28.dp,
                iconSizeDp = 18.dp,
            )
        }
    }
}

@Composable
private fun BuiltInThemeCard(
    preset: KeyboardThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(86.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color(preset.accentColor) else Color(0x3394A3B8),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(preset.bgStartColor), Color(preset.bgEndColor)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) { idx ->
                    Box(
                        modifier = Modifier
                            .size(width = 16.dp, height = 16.dp)
                            .clip(RoundedCornerShape(preset.keyCornerRadiusDp.coerceAtMost(6).dp))
                            .background(
                                if (idx == 2) Color(preset.accentColor)
                                else Color(preset.keyColor).copy(alpha = preset.keyOpacityPercent / 100f),
                            )
                            .then(
                                if (preset.showKeyBorders && idx < 2) {
                                    Modifier.border(
                                        0.7.dp,
                                        Color(preset.keyTextColor).copy(alpha = 0.35f),
                                        RoundedCornerShape(preset.keyCornerRadiusDp.coerceAtMost(6).dp),
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
            if (selected) {
                SelectedCheckBadge(modifier = Modifier.align(Alignment.Center))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.nameVi,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SelectedCheckBadge(
    modifier: Modifier = Modifier,
    sizeDp: Dp = 20.dp,
    iconSizeDp: Dp = 14.dp,
) {
    Box(
        modifier = modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = Color(0xFF0F172A),
            modifier = Modifier.size(iconSizeDp),
        )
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
private fun FullKeyboardThemePreview(
    effective: KeyboardThemeResolver.EffectiveThemeColors,
    settings: KbtrSettings,
) {
    val hasWallpaper = ThemeWallpaperHelper.hasWallpaper(effective.wallpaperPath)
    val wallpaperBitmap = remember(effective.wallpaperPath, effective.wallpaperVersion) {
        if (hasWallpaper) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(File(effective.wallpaperPath).absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    val keyText = Color(effective.keyTextColor)
    val accent = Color(effective.accentColor)
    val gap = effective.keyGapDp.coerceAtLeast(1).dp
    val radius = effective.keyCornerRadiusDp.dp
    val showKeycap = !hasWallpaper || effective.showKeyBorders
    val keyBg = if (showKeycap) {
        Color(effective.keyColor).copy(alpha = effective.keyOpacityPercent / 100f)
    } else {
        Color.Transparent
    }
    val showStroke = effective.showKeyBorders && (!hasWallpaper || effective.keyOpacityPercent > 0)
    val borderColor = keyText.copy(alpha = if (hasWallpaper) 0.22f else 0.28f)
    val textShadow = if (hasWallpaper) {
        Shadow(color = Color(0x99000000), offset = Offset(0f, 1.5f), blurRadius = 3f)
    } else {
        null
    }
    val (fontFamily, fontWeight) = fontStyleCompose(settings.keyFontStyle)
    val fontScale = settings.keyFontSizePercent / 100f
    val showHints = settings.swipeDownForSymbols || settings.longPressForSymbols
    val isPinyin = settings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(effective.bgStartColor), Color(effective.bgEndColor)),
                ),
            ),
    ) {
        if (wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = effective.bgOverlayPercent / 100f)),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Mini Gboard-style top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.GridView,
                    contentDescription = null,
                    tint = keyText.copy(alpha = 0.92f),
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (hasWallpaper && effective.showKeyBorders) Color.Black.copy(alpha = 0.25f) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = keyText.copy(alpha = 0.92f),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            // Row 1: QWERTYUIOP
            PreviewKeyRow(
                chars = listOf("q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5", "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0"),
                keyBg = keyBg,
                textColor = keyText,
                gap = gap,
                radius = radius,
                showBorder = showStroke,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
                keyHeight = 36.dp,
                textShadow = textShadow,
            )
            // Row 2: ASDFGHJKL
            PreviewKeyRow(
                chars = listOf("a" to "@", "s" to "#", "d" to "₫", "f" to "_", "g" to "&", "h" to "-", "j" to "+", "k" to "(", "l" to ")"),
                keyBg = keyBg,
                textColor = keyText,
                gap = gap,
                radius = radius,
                showBorder = showStroke,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
                sidePadding = 14,
                keyHeight = 36.dp,
                textShadow = textShadow,
            )
            // Row 3: Shift + ZXCVBNM + Backspace
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1.35f)
                        .height(36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardCapslock,
                        contentDescription = null,
                        tint = keyText,
                        modifier = Modifier.size(20.dp),
                    )
                }
                val bottomLetters = listOf("z" to "*", "x" to "\"", "c" to "'", "v" to ":", "b" to ";", "n" to "!", "m" to "?")
                bottomLetters.forEach { (ch, hint) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(radius))
                            .background(keyBg)
                            .then(if (showStroke) Modifier.border(0.75.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                    ) {
                        if (showHints) {
                            Text(
                                hint,
                                color = keyText.copy(alpha = 0.72f),
                                fontSize = (8f * fontScale).coerceIn(6.5f, 10f).sp,
                                fontFamily = fontFamily,
                                style = TextStyle(shadow = textShadow),
                                modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp),
                            )
                        }
                        Text(
                            ch,
                            color = keyText,
                            fontSize = (15f * fontScale).sp,
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
                            style = TextStyle(shadow = textShadow),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1.35f)
                        .height(36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = null,
                        tint = keyText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            // Row 4: ?123 , Emoji Space . Enter
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.weight(1.3f).height(34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "?123",
                        color = keyText,
                        fontSize = (12f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(shadow = textShadow),
                    )
                }
                if (settings.showCommaKey) {
                    Box(
                        modifier = Modifier.weight(0.75f).height(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "，" else ",",
                            color = keyText,
                            fontSize = (14f * fontScale).sp,
                            fontFamily = fontFamily,
                            style = TextStyle(shadow = textShadow),
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(0.9f).height(34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.SentimentSatisfied,
                        contentDescription = null,
                        tint = keyText,
                        modifier = Modifier.size(19.dp),
                    )
                }
                val spaceWeight = 3.2f +
                    (if (!settings.showCommaKey) 0.75f else 0f) +
                    (if (!settings.showPeriodKey) 0.75f else 0f)
                Box(
                    modifier = Modifier
                        .weight(spaceWeight)
                        .height(34.dp)
                        .clip(RoundedCornerShape(radius))
                        .background(keyBg)
                        .then(if (showStroke) Modifier.border(0.75.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        settings.typingLayoutMode.spacebarLabel,
                        color = keyText.copy(alpha = 0.9f),
                        fontSize = (11.5f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = fontWeight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(shadow = textShadow),
                    )
                }
                if (settings.showPeriodKey) {
                    Box(
                        modifier = Modifier.weight(0.75f).height(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "。" else ".",
                            color = keyText,
                            fontSize = (14f * fontScale).sp,
                            fontFamily = fontFamily,
                            style = TextStyle(shadow = textShadow),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1.35f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(50))
                        .background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardReturn,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniKeyboardPreview(settings: KbtrSettings) {
    val isSystemDark = isSystemInDarkTheme()
    val effective = KeyboardThemeResolver.resolve(settings, isSystemDark)

    val hasWallpaper = ThemeWallpaperHelper.hasWallpaper(effective.wallpaperPath)
    val wallpaperBitmap = remember(effective.wallpaperPath, effective.wallpaperVersion) {
        if (hasWallpaper) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(File(effective.wallpaperPath).absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    val showKeycap = !hasWallpaper || effective.showKeyBorders
    val keyBg = if (showKeycap) {
        Color(effective.keyColor).copy(alpha = effective.keyOpacityPercent / 100f)
    } else {
        Color.Transparent
    }
    val showStroke = effective.showKeyBorders && (!hasWallpaper || effective.keyOpacityPercent > 0)
    val keyText = Color(effective.keyTextColor)
    val accent = Color(effective.accentColor)
    val gap = effective.keyGapDp.dp
    val radius = effective.keyCornerRadiusDp.dp
    val borderColor = keyText.copy(alpha = if (hasWallpaper) 0.22f else 0.28f)
    val textShadow = if (hasWallpaper) {
        Shadow(color = Color(0x99000000), offset = Offset(0f, 1.2f), blurRadius = 2.5f)
    } else {
        null
    }
    val (fontFamily, fontWeight) = fontStyleCompose(settings.keyFontStyle)
    val fontScale = settings.keyFontSizePercent / 100f
    val showHints = settings.swipeDownForSymbols || settings.longPressForSymbols
    val isPinyin = settings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(effective.bgStartColor), Color(effective.bgEndColor)),
                ),
            ),
    ) {
        if (wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = effective.bgOverlayPercent / 100f)),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(gap.coerceAtLeast(1.dp)),
        ) {
            PreviewKeyRow(
                chars = listOf("q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5", "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0"),
                keyBg = keyBg,
                textColor = keyText,
                gap = gap,
                radius = radius,
                showBorder = showStroke,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
                textShadow = textShadow,
            )
            PreviewKeyRow(
                chars = listOf("a" to "@", "s" to "#", "d" to "₫", "f" to "_", "g" to "&", "h" to "-", "j" to "+", "k" to "(", "l" to ")"),
                keyBg = keyBg,
                textColor = keyText,
                gap = gap,
                radius = radius,
                showBorder = showStroke,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
                sidePadding = 12,
                textShadow = textShadow,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(radius))
                        .background(if (hasWallpaper) Color.Transparent else keyBg)
                        .then(if (showStroke && !hasWallpaper) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "?123",
                        color = keyText,
                        fontSize = (11f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(shadow = textShadow),
                    )
                }
                if (settings.showCommaKey) {
                    Box(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(radius))
                            .background(if (hasWallpaper) Color.Transparent else keyBg)
                            .then(if (showStroke && !hasWallpaper) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "，" else ",",
                            color = keyText,
                            fontSize = (13f * fontScale).sp,
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
                            style = TextStyle(shadow = textShadow),
                        )
                    }
                }
                val spaceWeight = 3.2f +
                    (if (!settings.showCommaKey) 0.85f else 0f) +
                    (if (!settings.showPeriodKey) 0.85f else 0f)
                Box(
                    modifier = Modifier
                        .weight(spaceWeight)
                        .height(32.dp)
                        .clip(RoundedCornerShape(radius))
                        .background(keyBg)
                        .then(if (showStroke) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        settings.typingLayoutMode.spacebarLabel,
                        color = keyText.copy(alpha = 0.85f),
                        fontSize = (11f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = fontWeight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(shadow = textShadow),
                    )
                }
                if (settings.showPeriodKey) {
                    Box(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(radius))
                            .background(if (hasWallpaper) Color.Transparent else keyBg)
                            .then(if (showStroke && !hasWallpaper) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "。" else ".",
                            color = keyText,
                            fontSize = (13f * fontScale).sp,
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
                            style = TextStyle(shadow = textShadow),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(radius))
                        .background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "↵",
                        color = Color.White,
                        fontSize = (14f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewKeyRow(
    chars: List<Pair<String, String>>,
    keyBg: Color,
    textColor: Color,
    gap: Dp,
    radius: Dp,
    showBorder: Boolean,
    borderColor: Color,
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    fontScale: Float,
    showHints: Boolean,
    sidePadding: Int = 0,
    keyHeight: Dp = 32.dp,
    textShadow: Shadow? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = sidePadding.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        chars.forEach { (ch, hint) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(keyHeight)
                    .clip(RoundedCornerShape(radius))
                    .background(keyBg)
                    .then(if (showBorder) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
            ) {
                if (showHints) {
                    Text(
                        hint,
                        color = textColor.copy(alpha = 0.65f),
                        fontSize = (8f * fontScale).coerceIn(6.5f, 10.5f).sp,
                        fontFamily = fontFamily,
                        style = TextStyle(shadow = textShadow),
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp),
                    )
                }
                Text(
                    ch,
                    color = textColor,
                    fontSize = (14f * fontScale).sp,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    style = TextStyle(shadow = textShadow),
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(
    title: String,
    swatches: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(swatches) { argb ->
            val active = argb == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (active) 2.5.dp else 1.dp,
                        color = if (active) MaterialTheme.colorScheme.primary else Color(0x5594A3B8),
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}
