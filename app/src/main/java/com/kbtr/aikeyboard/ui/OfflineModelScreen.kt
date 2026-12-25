package com.kbtr.aikeyboard.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kbtr.aikeyboard.ai.AiCoordinator
import com.kbtr.aikeyboard.ai.GgufModelPreset
import com.kbtr.aikeyboard.ai.HuggingFaceModelDownloader
import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.ai.OfflineLlamaEngine
import com.kbtr.aikeyboard.ai.OfflineModelProfile
import com.kbtr.aikeyboard.ai.OfflineModelStorage
import com.kbtr.aikeyboard.ai.OfflineStorageKind
import com.kbtr.aikeyboard.ai.OfflineTranslationPolicy
import com.kbtr.aikeyboard.ai.PromptBuilder
import com.kbtr.aikeyboard.ai.StoredGgufModel
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.data.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun OfflineModelScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val coordinator = remember { AiCoordinator.getInstance(context) }
    val engine = remember { OfflineLlamaEngine.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val downloadState by HuggingFaceModelDownloader.state.collectAsState()
    val loadState by engine.loadState.collectAsState()
    val loadStatusText by engine.statusMessage.collectAsState()
    val scope = rememberCoroutineScope()

    var refreshTick by remember { mutableIntStateOf(0) }
    var customUrl by remember { mutableStateOf("") }
    var benchOutput by remember { mutableStateOf("") }
    var benchmarking by remember { mutableStateOf(false) }
    var importingLegacy by remember { mutableStateOf(false) }
    var storageNotice by remember { mutableStateOf("") }

    val ramInfo = remember { readDeviceRam(context) }
    val storageLocationSummary = remember(settings.offlineModelTreeUri, refreshTick) {
        OfflineModelStorage.describeActiveStorageLocation(context, settings.offlineModelTreeUri)
    }
    val availableModels = remember(settings.offlineModelTreeUri, refreshTick, downloadState.isDownloading) {
        OfflineModelStorage.listAvailableModels(context, settings.offlineModelTreeUri)
    }
    val legacyModels = remember(refreshTick, downloadState.isDownloading) {
        OfflineModelStorage.listLegacyModels(context)
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val granted = OfflineModelStorage.takeTreePermission(context, uri)
            if (granted) {
                prefs.setOfflineModelTreeUri(uri.toString())
                storageNotice = "✅ Đã chọn thư mục lưu model bền vững"
                refreshTick++
            } else {
                storageNotice = "⚠️ Không thể lưu quyền truy cập thư mục đã chọn"
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val displayName = resolveFileName(context, uri) ?: "local-model.gguf"
            prefs.setActiveOfflineModel(uri.toString(), displayName)
            refreshTick++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Persistent Storage Folder Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Thư mục lưu Model GGUF (Bền vững)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Vị trí hiện tại: $storageLocationSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Model tải về hoặc chọn từ đây sẽ không bị mất khi gỡ cài đặt / cài lại APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { treePicker.launch(null) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("📂 Chọn thư mục lưu", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (settings.offlineModelTreeUri.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                prefs.setOfflineModelTreeUri("")
                                storageNotice = "Đã chuyển về thư mục mặc định (Download/KbtrModels)"
                                refreshTick++
                            },
                        ) {
                            Text("Mặc định")
                        }
                    }
                }
                if (storageNotice.isNotBlank()) {
                    Text(
                        text = storageNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Legacy App-Dir Migration Card
        if (legacyModels.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Phát hiện ${legacyModels.size} file GGUF trong thư mục cũ của app",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = legacyModels.joinToString(", ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Button(
                        onClick = {
                            if (importingLegacy) return@Button
                            importingLegacy = true
                            storageNotice = ""
                            scope.launch {
                                var importedCount = 0
                                var lastError: String? = null
                                for (legacy in legacyModels) {
                                    val legacyFile = File(legacy.uriString)
                                    val res = withContext(Dispatchers.IO) {
                                        OfflineModelStorage.importLegacyModelToPersistent(
                                            context = context,
                                            legacyFile = legacyFile,
                                            treeUriString = prefs.settings.value.offlineModelTreeUri,
                                        )
                                    }
                                    res.onSuccess { imported ->
                                        importedCount++
                                        val activePath = prefs.settings.value.activeOfflineModelPath
                                        if (OfflineModelStorage.matchesActiveModelPath(activePath, legacy.uriString)) {
                                            engine.release()
                                            prefs.setActiveOfflineModel(imported.uriString, imported.name)
                                        }
                                        withContext(Dispatchers.IO) {
                                            runCatching { legacyFile.delete() }
                                        }
                                    }.onFailure { err ->
                                        lastError = err.message
                                    }
                                }
                                importingLegacy = false
                                refreshTick++
                                storageNotice = if (lastError != null) {
                                    "⚠️ Đã chuyển $importedCount/${legacyModels.size} file. Lỗi: $lastError"
                                } else {
                                    "✅ Đã chuyển $importedCount file GGUF sang thư mục bền vững"
                                }
                            }
                        },
                        enabled = !importingLegacy && !downloadState.isDownloading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (importingLegacy) "Đang chuyển file..." else "Chuyển sang thư mục bền vững")
                    }
                }
            }
        }

        // Compact RAM & Optimization Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("RAM & Tối ưu Offline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "RAM: ${String.format(Locale.US, "%.1f", ramInfo.first)} GB (Trống ${String.format(Locale.US, "%.1f", ramInfo.second)} GB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RamStatusBadge(loadState = loadState)
                }

                Text(
                    text = "Model: ${settings.activeOfflineModelName.ifBlank { "Chưa chọn" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = loadStatusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { scope.launch { engine.ensureLoaded(settings) } },
                        enabled = settings.hasOfflineModel() && loadState != ModelLoadState.LOADING,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (loadState == ModelLoadState.READY) "Đã nạp RAM" else "Nạp vào RAM")
                    }
                    OutlinedButton(
                        onClick = { engine.releaseAsync() },
                        enabled = loadState == ModelLoadState.READY || loadState == ModelLoadState.LOADING,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Giải phóng RAM")
                    }
                }

                val qualityProfileModel = remember(availableModels) {
                    OfflineTranslationPolicy.selectModelForProfile(availableModels, OfflineModelProfile.QUALITY_CHAT)
                }
                val gamingProfileModel = remember(availableModels) {
                    OfflineTranslationPolicy.selectModelForProfile(availableModels, OfflineModelProfile.GAMING_LOW_RAM)
                }
                val activeProfile = remember(settings.activeOfflineModelName) {
                    OfflineTranslationPolicy.detectActiveProfile(settings.activeOfflineModelName)
                }
                if (qualityProfileModel != null || gamingProfileModel != null) {
                    Text(
                        "Chế độ Profile nhanh:",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (qualityProfileModel != null) {
                            item {
                                FilterChip(
                                    selected = activeProfile == OfflineModelProfile.QUALITY_CHAT &&
                                        OfflineModelStorage.matchesActiveModelPath(settings.activeOfflineModelPath, qualityProfileModel.uriString),
                                    onClick = {
                                        coordinator.switchOfflineProfile(OfflineModelProfile.QUALITY_CHAT)
                                        refreshTick++
                                    },
                                    label = { Text(OfflineModelProfile.QUALITY_CHAT.labelVi) },
                                )
                            }
                        }
                        if (gamingProfileModel != null) {
                            item {
                                FilterChip(
                                    selected = activeProfile == OfflineModelProfile.GAMING_LOW_RAM &&
                                        OfflineModelStorage.matchesActiveModelPath(settings.activeOfflineModelPath, gamingProfileModel.uriString),
                                    onClick = {
                                        coordinator.switchOfflineProfile(OfflineModelProfile.GAMING_LOW_RAM)
                                        refreshTick++
                                    },
                                    label = { Text(OfflineModelProfile.GAMING_LOW_RAM.labelVi) },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                OfflineSwitchRow(
                    title = "Tự nạp RAM khi mở ứng dụng",
                    subtitle = "Nạp sẵn model GGUF khi khởi động để gõ là dịch ngay",
                    checked = settings.prewarmOfflineOnStartup,
                    onCheckedChange = { prefs.setPrewarmOfflineOnStartup(it) },
                )

                OfflineSwitchRow(
                    title = "Tự động dịch khi gõ (Offline 900ms)",
                    subtitle = "Tự dịch đồng bộ sau khi ngừng gõ 0.9 giây ở chế độ Offline",
                    checked = settings.offlineAutoTranslate,
                    onCheckedChange = { prefs.setOfflineAutoTranslate(it) },
                )

                HorizontalDivider()

                Text(
                    "Luồng CPU: ${settings.offlineThreads} (Dimensity 9400+ khuyên dùng 6)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                Slider(
                    value = settings.offlineThreads.toFloat(),
                    onValueChange = { prefs.setOfflineThreads(it.toInt()) },
                    valueRange = 2f..8f,
                    steps = 5,
                )

                Text("Kích thước ngữ cảnh (Context):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(512, 1024, 2048, 4096)) { ctx ->
                        FilterChip(
                            selected = settings.offlineContextSize == ctx,
                            onClick = { prefs.setOfflineContextSize(ctx) },
                            label = { Text("$ctx") },
                        )
                    }
                }

                Text("Tự giải phóng RAM khi không dùng:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            15 to "15 phút",
                            20 to "20 phút",
                            30 to "30 phút",
                            60 to "60 phút",
                            0 to "Không tắt",
                        ),
                    ) { (mins, label) ->
                        FilterChip(
                            selected = settings.autoUnloadMinutes == mins,
                            onClick = { prefs.setAutoUnloadMinutes(mins) },
                            label = { Text(label) },
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        benchmarking = true
                        benchOutput = ""
                        scope.launch {
                            val prompt = PromptBuilder.buildOutgoingTranslatePrompt(
                                draft = "ko ranh dau, de mai nha",
                                targetLangPrompt = "English",
                                tone = TranslationTone.NATURAL_CHAT,
                                personaNote = "",
                                isQwen3Offline = OfflineLlamaEngine.isQwen3ModelName(settings.activeOfflineModelName),
                                isCompactOffline = true,
                            )
                            val res = engine.generate(
                                settings = settings,
                                prompt = prompt,
                                temperature = 0.0,
                                maxTokens = 512,
                                stopOnDoubleNewline = false,
                            )
                            benchmarking = false
                            benchOutput = res.fold(
                                onSuccess = { "🧠 ${PromptBuilder.cleanLlmOutput(it.text, true)}\n(${it.engineLabel} • ${it.latencyMs} ms)" },
                                onFailure = { "❌ ${it.message}" },
                            )
                        }
                    },
                    enabled = settings.hasOfflineModel() && !benchmarking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (benchmarking) "Đang chạy thử model offline..." else "🧪 Test Dịch Offline")
                }
                if (benchOutput.isNotBlank()) {
                    Text(benchOutput, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // Download progress banner
        if (downloadState.isDownloading || downloadState.statusText.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(downloadState.statusText, fontWeight = FontWeight.Medium)
                    if (downloadState.isDownloading) {
                        if (downloadState.progress > 0f) {
                            LinearProgressIndicator(
                                progress = { downloadState.progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedButton(onClick = { HuggingFaceModelDownloader.requestCancel() }) {
                            Text("Hủy tải")
                        }
                    } else {
                        OutlinedButton(onClick = { HuggingFaceModelDownloader.clearStatus() }) {
                            Text("Đóng")
                        }
                    }
                }
            }
        }

        // Compact GGUF Model Catalog
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Kho Model GGUF khuyên dùng",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val presets = HuggingFaceModelDownloader.PRESETS
                presets.forEachIndexed { idx, preset ->
                    val matchedStored = OfflineModelStorage.findDownloadedModel(
                        context = context,
                        preset = preset,
                        treeUriString = settings.offlineModelTreeUri,
                    )
                    val isActive = matchedStored != null &&
                        OfflineModelStorage.matchesActiveModelPath(settings.activeOfflineModelPath, matchedStored.uriString)
                    CompactPresetModelRow(
                        preset = preset,
                        storedModel = matchedStored,
                        isActive = isActive,
                        isDownloadingThis = downloadState.isDownloading && downloadState.activeModelId == preset.id,
                        anyDownloading = downloadState.isDownloading,
                        onDownload = {
                            scope.launch {
                                val res = HuggingFaceModelDownloader.downloadPresetToStorage(
                                    context = context,
                                    preset = preset,
                                    treeUriString = settings.offlineModelTreeUri,
                                )
                                res.onSuccess { stored ->
                                    prefs.setActiveOfflineModel(stored.uriString, stored.name)
                                    refreshTick++
                                }
                            }
                        },
                        onActivate = { stored ->
                            prefs.setActiveOfflineModel(stored.uriString, stored.name)
                        },
                        onDelete = { stored ->
                            scope.launch {
                                if (OfflineModelStorage.matchesActiveModelPath(settings.activeOfflineModelPath, stored.uriString)) {
                                    engine.release()
                                    prefs.setActiveOfflineModel("", "")
                                }
                                withContext(Dispatchers.IO) {
                                    OfflineModelStorage.deleteStoredModel(context, stored)
                                }
                                refreshTick++
                            }
                        },
                    )
                    if (idx < presets.lastIndex) {
                        HorizontalDivider()
                    }
                }
            }
        }

        // Custom URL & Local SAF File Import
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tải URL tùy chỉnh / Chọn file sẵn trong máy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Link trực tiếp .gguf (Hugging Face)") },
                    placeholder = { Text("https://huggingface.co/.../model.gguf") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                val res = HuggingFaceModelDownloader.downloadCustomUrlToStorage(
                                    context = context,
                                    rawUrl = customUrl,
                                    treeUriString = settings.offlineModelTreeUri,
                                )
                                res.onSuccess { stored ->
                                    prefs.setActiveOfflineModel(stored.uriString, stored.name)
                                    refreshTick++
                                }
                            }
                        },
                        enabled = customUrl.isNotBlank() && !downloadState.isDownloading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Tải từ URL")
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("📂 Chọn .gguf")
                    }
                }
            }
        }

        // All discovered GGUF models
        if (availableModels.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "File GGUF khả dụng (${availableModels.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    availableModels.forEachIndexed { idx, item ->
                        val active = OfflineModelStorage.matchesActiveModelPath(
                            settings.activeOfflineModelPath,
                            item.uriString,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sizeGb = String.format(Locale.US, "%.2f GB", item.sizeBytes / (1024.0 * 1024.0 * 1024.0))
                                val kindLabel = when (item.kind) {
                                    OfflineStorageKind.SAF_TREE -> "SAF"
                                    OfflineStorageKind.SHARED_DOWNLOADS -> "Downloads"
                                    OfflineStorageKind.LEGACY_APP_DIR -> "App cũ"
                                }
                                Text(
                                    "$sizeGb • $kindLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (active) {
                                Text("Đang dùng", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            } else {
                                OutlinedButton(onClick = { prefs.setActiveOfflineModel(item.uriString, item.name) }) {
                                    Text("Dùng")
                                }
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        if (active) {
                                            engine.release()
                                            prefs.setActiveOfflineModel("", "")
                                        }
                                        withContext(Dispatchers.IO) {
                                            OfflineModelStorage.deleteStoredModel(context, item)
                                        }
                                        refreshTick++
                                    }
                                },
                            ) {
                                Text("Xóa", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (idx < availableModels.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun RamStatusBadge(loadState: ModelLoadState) {
    val (label, bgColor, textColor) = when (loadState) {
        ModelLoadState.READY -> Triple("Đã nạp RAM", Color(0xFF10B981).copy(alpha = 0.16f), Color(0xFF10B981))
        ModelLoadState.LOADING -> Triple("Đang nạp...", MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), MaterialTheme.colorScheme.primary)
        ModelLoadState.ERROR -> Triple("Lỗi nạp", MaterialTheme.colorScheme.error.copy(alpha = 0.16f), MaterialTheme.colorScheme.error)
        ModelLoadState.UNLOADED -> Triple("Chưa nạp", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
        )
    }
}

@Composable
private fun OfflineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CompactPresetModelRow(
    preset: GgufModelPreset,
    storedModel: StoredGgufModel?,
    isActive: Boolean,
    isDownloadingThis: Boolean,
    anyDownloading: Boolean,
    onDownload: () -> Unit,
    onActivate: (StoredGgufModel) -> Unit,
    onDelete: (StoredGgufModel) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(preset.displayName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${preset.sizeLabel} • ${preset.ramRequirementGb}GB+ RAM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (storedModel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isActive) {
                        Text(
                            "Đang dùng",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        OutlinedButton(onClick = { onActivate(storedModel) }) {
                            Text("Dùng")
                        }
                    }
                    TextButton(onClick = { onDelete(storedModel) }) {
                        Text("Xóa", color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                Button(
                    onClick = onDownload,
                    enabled = !anyDownloading,
                ) {
                    Text(if (isDownloadingThis) "Đang tải..." else "⬇ Tải")
                }
            }
        }
        Text(
            text = preset.descriptionVi,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun readDeviceRam(context: Context): Pair<Double, Double> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    val totalGb = info.totalMem / (1024.0 * 1024.0 * 1024.0)
    val freeGb = info.availMem / (1024.0 * 1024.0 * 1024.0)
    return totalGb to freeGb
}

private fun resolveFileName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
