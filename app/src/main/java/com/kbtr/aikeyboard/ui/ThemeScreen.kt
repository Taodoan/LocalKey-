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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSaveCustomThemeDialog by remember { mutableStateOf(false) }
    var customThemeNameInput by remember { mutableStateOf("") }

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
                    prefs = prefs,
                    onRequestSaveCustomTheme = {
                        customThemeNameInput = ""
                        showSaveCustomThemeDialog = true
                    },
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
    prefs: AppPreferences,
    onRequestSaveCustomTheme: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Giao diện của tôi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Lưu nhiều cấu hình nền/ảnh nền yêu thích và chuyển đổi chỉ bằng 1 chạm.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "add_custom_theme") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(86.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(onClick = onRequestSaveCustomTheme)
                            .padding(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Lưu giao diện hiện tại",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Lưu hiện tại",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                items(settings.customThemes, key = { it.id }) { custom ->
                    val selected = settings.themePresetId == custom.id
                    CustomThemeCard(
                        preset = custom,
                        selected = selected,
                        onApply = { prefs.applyCustomTheme(custom) },
                        onDelete = {
                            val removedPath = custom.wallpaperPath
                            prefs.deleteCustomTheme(custom.id)
                            val updated = prefs.settings.value
                            ThemeWallpaperHelper.deleteFileIfUnreferenced(
                                path = removedPath,
                                activePath = updated.themeWallpaperPath,
                                customThemes = updated.customThemes,
                            )
                        },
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
                            .clickable { prefs.applyAutoSystemTheme() }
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
                        onClick = { prefs.applyThemePreset(preset) },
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
                        onClick = { prefs.applyThemePreset(preset) },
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

@Composable
private fun CustomThemeCard(
    preset: CustomThemePreset,
    selected: Boolean,
    onApply: () -> Unit,
    onDelete: () -> Unit,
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
            .clickable(onClick = onApply)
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
                        .background(Color.Black.copy(alpha = preset.bgOverlayPercent / 100f)),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(preset.keyColor).copy(alpha = (preset.keyOpacityPercent / 100f).coerceAtLeast(0.3f))),
                )
                Box(
                    modifier = Modifier
                        .size(width = 11.dp, height = 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(preset.accentColor)),
                )
            }

            if (selected) {
                SelectedCheckBadge(modifier = Modifier.align(Alignment.Center))
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xAA0F172A))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Xóa giao diện",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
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
private fun SelectedCheckBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = Color(0xFF0F172A),
            modifier = Modifier.size(14.dp),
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
private fun MiniKeyboardPreview(settings: KbtrSettings) {
    val isSystemDark = isSystemInDarkTheme()
    val effective = KeyboardThemeResolver.resolve(settings, isSystemDark)

    val wallpaperBitmap = remember(effective.wallpaperPath, effective.wallpaperVersion) {
        if (ThemeWallpaperHelper.hasWallpaper(effective.wallpaperPath)) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(File(effective.wallpaperPath).absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    val keyBg = Color(effective.keyColor).copy(alpha = effective.keyOpacityPercent / 100f)
    val keyText = Color(effective.keyTextColor)
    val accent = Color(effective.accentColor)
    val gap = effective.keyGapDp.dp
    val radius = effective.keyCornerRadiusDp.dp
    val borderColor = keyText.copy(alpha = 0.28f)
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
                showBorder = effective.showKeyBorders,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
            )
            PreviewKeyRow(
                chars = listOf("a" to "@", "s" to "#", "d" to "₫", "f" to "_", "g" to "&", "h" to "-", "j" to "+", "k" to "(", "l" to ")"),
                keyBg = keyBg,
                textColor = keyText,
                gap = gap,
                radius = radius,
                showBorder = effective.showKeyBorders,
                borderColor = borderColor,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontScale = fontScale,
                showHints = showHints,
                sidePadding = 12,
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
                        .background(keyBg)
                        .then(if (effective.showKeyBorders) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "?123",
                        color = keyText,
                        fontSize = (11f * fontScale).sp,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (settings.showCommaKey) {
                    Box(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(radius))
                            .background(keyBg)
                            .then(if (effective.showKeyBorders) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "，" else ",",
                            color = keyText,
                            fontSize = (13f * fontScale).sp,
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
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
                        .then(if (effective.showKeyBorders) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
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
                    )
                }
                if (settings.showPeriodKey) {
                    Box(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(radius))
                            .background(keyBg)
                            .then(if (effective.showKeyBorders) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isPinyin) "。" else ".",
                            color = keyText,
                            fontSize = (13f * fontScale).sp,
                            fontFamily = fontFamily,
                            fontWeight = fontWeight,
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
                    .height(32.dp)
                    .clip(RoundedCornerShape(radius))
                    .background(keyBg)
                    .then(if (showBorder) Modifier.border(0.8.dp, borderColor, RoundedCornerShape(radius)) else Modifier),
            ) {
                if (showHints) {
                    Text(
                        hint,
                        color = textColor.copy(alpha = 0.6f),
                        fontSize = (8f * fontScale).coerceIn(6.5f, 10.5f).sp,
                        fontFamily = fontFamily,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp),
                    )
                }
                Text(
                    ch,
                    color = textColor,
                    fontSize = (14f * fontScale).sp,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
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
