package com.kbtr.aikeyboard.ai

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GgufModelPreset(
    val id: String,
    val displayName: String,
    val sizeLabel: String,
    val ramRequirementGb: Int,
    val descriptionVi: String,
    val repoIds: List<String>,
    val quantHint: String,
    val fallbackFileName: String,
)

data class DownloadState(
    val activeModelId: String? = null,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val statusText: String = "",
    val isDownloading: Boolean = false,
    val error: String? = null,
    val downloadedUriString: String = "",
    val downloadedName: String = "",
)

data class LocalGgufFile(
    val file: File,
    val name: String,
    val sizeBytes: Long,
)

object HuggingFaceModelDownloader {

    val PRESETS: List<GgufModelPreset> = listOf(
        GgufModelPreset(
            id = "qwen3-0.6b-q4km",
            displayName = "Qwen 3 0.6B (Q4_K_M — Siêu tốc)",
            sizeLabel = "~0.48 GB",
            ramRequirementGb = 4,
            descriptionVi = "Siêu nhẹ & nhanh nhất. Chỉ khuyên dùng câu ngắn ≤ 12 từ (tự động chuyển sang 4B/1.7B hoặc Cloud khi dịch đoạn dài).",
            repoIds = listOf("unsloth/Qwen3-0.6B-GGUF", "Qwen/Qwen3-0.6B-GGUF"),
            quantHint = "Q4_K_M",
            fallbackFileName = "Qwen3-0.6B-Q4_K_M.gguf",
        ),
        GgufModelPreset(
            id = "qwen2.5-1.5b-q4km",
            displayName = "Qwen 2.5 1.5B Instruct (Q4_K_M)",
            sizeLabel = "~1.1 GB",
            ramRequirementGb = 4,
            descriptionVi = "Nhẹ & nhanh cho máy 4–6GB RAM. Dịch Anh/Trung/Nhật/Hàn/Việt khá ổn.",
            repoIds = listOf("Qwen/Qwen2.5-1.5B-Instruct-GGUF"),
            quantHint = "q4_k_m",
            fallbackFileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        ),
        GgufModelPreset(
            id = "qwen3-1.7b-q4_0",
            displayName = "Qwen 3 1.7B (Q4_0 — Tối ưu ARMv9)",
            sizeLabel = "~1.0 GB",
            ramRequirementGb = 6,
            descriptionVi = "Chế độ chơi game nhẹ RAM (~1.0 GB) • tối ưu ARMv9 i8mm, tránh tràn RAM khi chạy game nặng.",
            repoIds = listOf("unsloth/Qwen3-1.7B-GGUF", "bartowski/Qwen_Qwen3-1.7B-GGUF", "Qwen/Qwen3-1.7B-GGUF"),
            quantHint = "Q4_0",
            fallbackFileName = "Qwen3-1.7B-Q4_0.gguf",
        ),
        GgufModelPreset(
            id = "qwen3-1.7b-q4km",
            displayName = "Qwen 3 1.7B (Q4_K_M)",
            sizeLabel = "~1.1 GB",
            ramRequirementGb = 6,
            descriptionVi = "Đời mới nhất bản nhỏ. Đa ngôn ngữ tốt hơn Qwen 2.5, đã tắt cứng thinking cho chat nhanh.",
            repoIds = listOf("unsloth/Qwen3-1.7B-GGUF", "Qwen/Qwen3-1.7B-GGUF"),
            quantHint = "Q4_K_M",
            fallbackFileName = "Qwen3-1.7B-Q4_K_M.gguf",
        ),
        GgufModelPreset(
            id = "qwen2.5-3b-q4km",
            displayName = "Qwen 2.5 3B Instruct (Q4_K_M)",
            sizeLabel = "~2.1 GB",
            ramRequirementGb = 8,
            descriptionVi = "Cân bằng ngon nhất cho máy 8GB RAM. Văn phong chat tự nhiên và hiểu tiếng lóng tốt hơn.",
            repoIds = listOf("Qwen/Qwen2.5-3B-Instruct-GGUF"),
            quantHint = "q4_k_m",
            fallbackFileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
        ),
        GgufModelPreset(
            id = "qwen3-4b-q4_0",
            displayName = "Qwen 3 4B (Q4_0 — Tối ưu ARMv9)",
            sizeLabel = "~2.4 GB",
            ramRequirementGb = 12,
            descriptionVi = "Mặc định chất lượng cao (~2.4 GB) • tối ưu ARMv9 i8mm cho máy 12GB+ RAM, dịch mượt như Cloud.",
            repoIds = listOf("unsloth/Qwen3-4B-GGUF", "bartowski/Qwen_Qwen3-4B-GGUF", "Qwen/Qwen3-4B-GGUF"),
            quantHint = "Q4_0",
            fallbackFileName = "Qwen3-4B-Q4_0.gguf",
        ),
        GgufModelPreset(
            id = "qwen3-4b-iq4xs",
            displayName = "Qwen 3 4B (IQ4_XS — Nhẹ băng thông)",
            sizeLabel = "~2.1 GB",
            ramRequirementGb = 12,
            descriptionVi = "Nhẹ RAM & nhanh hơn Q4_K_M (~2.5 GB) trên Dimensity 9400+ / Snapdragon 8, chất lượng dịch gần như giữ nguyên.",
            repoIds = listOf("unsloth/Qwen3-4B-GGUF"),
            quantHint = "IQ4_XS",
            fallbackFileName = "Qwen3-4B-IQ4_XS.gguf",
        ),
        GgufModelPreset(
            id = "qwen3-4b-q4km",
            displayName = "Qwen 3 4B (Q4_K_M)",
            sizeLabel = "~2.5 GB",
            ramRequirementGb = 12,
            descriptionVi = "Chất lượng dịch offline tiệm cận Cloud nhất (khuyên dùng máy 12GB+ RAM).",
            repoIds = listOf("unsloth/Qwen3-4B-GGUF", "Qwen/Qwen3-4B-GGUF"),
            quantHint = "Q4_K_M",
            fallbackFileName = "Qwen3-4B-Q4_K_M.gguf",
        ),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(DownloadState())
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

    fun modelsDir(context: Context): File {
        val base = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun listDownloadedModels(context: Context): List<LocalGgufFile> {
        val dir = modelsDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) && it.length() > 1024L * 1024L }
            ?.sortedByDescending { it.lastModified() }
            ?.map { LocalGgufFile(it, it.name, it.length()) }
            .orEmpty()
    }

    fun findDownloadedFile(context: Context, preset: GgufModelPreset): File? {
        val files = listDownloadedModels(context)
        return files.firstOrNull {
            it.name.equals(preset.fallbackFileName, ignoreCase = true) ||
                it.name.startsWith(preset.id, ignoreCase = true) ||
                (it.name.contains(preset.displayName.substringBefore(" (").replace(" ", ""), ignoreCase = true) &&
                    it.name.contains(preset.quantHint, ignoreCase = true))
        }?.file
    }

    fun requestCancel() {
        cancelRequested = true
    }

    fun clearStatus() {
        if (!_state.value.isDownloading) {
            _state.value = DownloadState()
        }
    }

    suspend fun downloadPresetToStorage(
        context: Context,
        preset: GgufModelPreset,
        treeUriString: String = "",
    ): Result<StoredGgufModel> = withContext(Dispatchers.IO) {
        cancelRequested = false
        _state.value = DownloadState(
            activeModelId = preset.id,
            statusText = "Đang tìm link tải Hugging Face...",
            isDownloading = true,
        )
        runCatching {
            val resolved = resolvePresetUrl(preset)
            downloadToPersistentStorageInternal(
                context = context.applicationContext,
                modelId = preset.id,
                url = resolved.url,
                fileName = resolved.fileName,
                treeUriString = treeUriString,
            )
        }.onFailure { err ->
            val msg = if (err is CancellationException) "Đã hủy tải" else (err.message ?: "Tải thất bại")
            _state.value = DownloadState(
                activeModelId = null,
                isDownloading = false,
                statusText = msg,
                error = if (err is CancellationException) null else msg,
            )
        }
    }

    suspend fun downloadCustomUrlToStorage(
        context: Context,
        rawUrl: String,
        treeUriString: String = "",
    ): Result<StoredGgufModel> = withContext(Dispatchers.IO) {
        cancelRequested = false
        val trimmed = rawUrl.trim()
        require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            "URL phải bắt đầu bằng https://"
        }
        val cleanName = trimmed.substringBefore('?').substringAfterLast('/')
            .ifBlank { "custom-model-${System.currentTimeMillis()}.gguf" }
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }

        _state.value = DownloadState(
            activeModelId = "custom",
            statusText = "Đang kết nối tới máy chủ...",
            isDownloading = true,
        )
        runCatching {
            downloadToPersistentStorageInternal(
                context = context.applicationContext,
                modelId = "custom",
                url = trimmed,
                fileName = cleanName,
                treeUriString = treeUriString,
            )
        }.onFailure { err ->
            val msg = if (err is CancellationException) "Đã hủy tải" else (err.message ?: "Tải thất bại")
            _state.value = DownloadState(
                activeModelId = null,
                isDownloading = false,
                statusText = msg,
                error = if (err is CancellationException) null else msg,
            )
        }
    }

    suspend fun downloadPreset(context: Context, preset: GgufModelPreset): Result<File> = withContext(Dispatchers.IO) {
        cancelRequested = false
        _state.value = DownloadState(
            activeModelId = preset.id,
            statusText = "Đang tìm link tải Hugging Face...",
            isDownloading = true,
        )
        runCatching {
            val resolved = resolvePresetUrl(preset)
            val targetFile = File(modelsDir(context), resolved.fileName)
            downloadFileInternal(
                modelId = preset.id,
                url = resolved.url,
                targetFile = targetFile,
            )
        }.onFailure { err ->
            val msg = if (err is CancellationException) "Đã hủy tải" else (err.message ?: "Tải thất bại")
            _state.value = DownloadState(
                activeModelId = null,
                isDownloading = false,
                statusText = msg,
                error = if (err is CancellationException) null else msg,
            )
        }
    }

    suspend fun downloadCustomUrl(context: Context, rawUrl: String): Result<File> = withContext(Dispatchers.IO) {
        cancelRequested = false
        val trimmed = rawUrl.trim()
        require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            "URL phải bắt đầu bằng https://"
        }
        val cleanName = trimmed.substringBefore('?').substringAfterLast('/')
            .ifBlank { "custom-model-${System.currentTimeMillis()}.gguf" }
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }

        _state.value = DownloadState(
            activeModelId = "custom",
            statusText = "Đang kết nối tới máy chủ...",
            isDownloading = true,
        )
        runCatching {
            val targetFile = File(modelsDir(context), cleanName)
            downloadFileInternal(
                modelId = "custom",
                url = trimmed,
                targetFile = targetFile,
            )
        }.onFailure { err ->
            val msg = if (err is CancellationException) "Đã hủy tải" else (err.message ?: "Tải thất bại")
            _state.value = DownloadState(
                activeModelId = null,
                isDownloading = false,
                statusText = msg,
                error = if (err is CancellationException) null else msg,
            )
        }
    }

    private data class ResolvedUrl(val url: String, val fileName: String)

    private fun resolvePresetUrl(preset: GgufModelPreset): ResolvedUrl {
        val repoFiles = LinkedHashMap<String, List<String>>()
        for (repoId in preset.repoIds) {
            val apiUrl = "https://huggingface.co/api/models/$repoId"
            val ggufs = runCatching {
                val req = Request.Builder().url(apiUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string().orEmpty()
                    val obj = json.parseToJsonElement(body).jsonObject
                    val siblings = obj["siblings"]?.jsonArray ?: return@use emptyList()
                    siblings.mapNotNull { it.jsonObject["rfilename"]?.jsonPrimitive?.content }
                        .filter { it.endsWith(".gguf", ignoreCase = true) }
                }
            }.getOrDefault(emptyList())
            if (ggufs.isNotEmpty()) {
                repoFiles[repoId] = ggufs
                val exactMatch = ggufs.firstOrNull { it.contains(preset.quantHint, ignoreCase = true) }
                if (exactMatch != null) {
                    return ResolvedUrl(
                        url = "https://huggingface.co/$repoId/resolve/main/$exactMatch?download=true",
                        fileName = exactMatch.substringAfterLast('/'),
                    )
                }
            }
        }
        for ((repoId, ggufs) in repoFiles) {
            val q4Match = ggufs.firstOrNull { it.contains("Q4", ignoreCase = true) }
            if (q4Match != null) {
                return ResolvedUrl(
                    url = "https://huggingface.co/$repoId/resolve/main/$q4Match?download=true",
                    fileName = q4Match.substringAfterLast('/'),
                )
            }
        }
        // Fallback direct URL
        val firstRepo = preset.repoIds.first()
        return ResolvedUrl(
            url = "https://huggingface.co/$firstRepo/resolve/main/${preset.fallbackFileName}?download=true",
            fileName = preset.fallbackFileName,
        )
    }

    private suspend fun downloadToPersistentStorageInternal(
        context: Context,
        modelId: String,
        url: String,
        fileName: String,
        treeUriString: String,
    ): StoredGgufModel = withContext(Dispatchers.IO) {
        val target = OfflineModelStorage.openPersistentWriteTarget(
            context = context,
            fileName = fileName,
            treeUriString = treeUriString,
        )
        try {
            val writtenBytes = streamUrlToWriteTarget(
                modelId = modelId,
                url = url,
                target = target,
                allowResume = target.existingPartBytes > 0L,
            )
            val stored = target.finalizeAndVerify(expectedBytes = writtenBytes)
            _state.value = DownloadState(
                activeModelId = null,
                progress = 1f,
                downloadedBytes = stored.sizeBytes,
                totalBytes = stored.sizeBytes,
                statusText = "Đã tải xong ${stored.name}",
                isDownloading = false,
                error = null,
                downloadedUriString = stored.uriString,
                downloadedName = stored.name,
            )
            stored
        } catch (t: Throwable) {
            target.abortAndCleanup()
            throw t
        }
    }

    private suspend fun streamUrlToWriteTarget(
        modelId: String,
        url: String,
        target: PersistentWriteTarget,
        allowResume: Boolean,
    ): Long = withContext(Dispatchers.IO) {
        var existingBytes = if (allowResume) target.existingPartBytes else 0L
        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        var restartWithoutResume = false
        var finalBytes = 0L

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (code == 416 && existingBytes > 0L) {
                restartWithoutResume = true
                return@use
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Không thể tải file (HTTP $code)")
            }

            val isResumed = (code == 206 && existingBytes > 0L)
            if (!isResumed) {
                existingBytes = 0L
            }

            val body = resp.body ?: throw IllegalStateException("Phản hồi rỗng từ máy chủ")
            val contentLength = body.contentLength()
            val totalBytes = if (contentLength > 0L) existingBytes + contentLength else 0L

            val outputStream: OutputStream = if (isResumed) {
                try {
                    target.openOutputStream(append = true)
                } catch (t: Throwable) {
                    if (shouldFallbackFromAppendResume(isResumed = true, error = t)) {
                        restartWithoutResume = true
                        return@use
                    }
                    throw t
                }
            } else {
                target.openOutputStream(append = false)
            }

            body.byteStream().use { input ->
                outputStream.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    var lastEmit = 0L
                    while (true) {
                        if (cancelRequested || !isActive) {
                            throw CancellationException("Download cancelled")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 180L) {
                            lastEmit = now
                            val progress = if (totalBytes > 0L) {
                                (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            _state.value = DownloadState(
                                activeModelId = modelId,
                                progress = progress,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                statusText = formatProgress(downloaded, totalBytes),
                                isDownloading = true,
                            )
                        }
                    }
                    output.flush()
                    finalBytes = downloaded
                }
            }
        }

        if (restartWithoutResume) {
            return@withContext streamUrlToWriteTarget(
                modelId = modelId,
                url = url,
                target = target,
                allowResume = false,
            )
        }
        finalBytes
    }

    internal fun shouldFallbackFromAppendResume(isResumed: Boolean, error: Throwable): Boolean {
        if (!isResumed) return false
        return error is UnsupportedOperationException ||
            error is IllegalArgumentException ||
            error is IOException ||
            error is SecurityException
    }

    private suspend fun downloadFileInternal(
        modelId: String,
        url: String,
        targetFile: File,
    ): File = withContext(Dispatchers.IO) {
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (code == 416) {
                // Range not satisfiable -> restart cleanly
                partFile.delete()
                existingBytes = 0L
                return@withContext downloadFileInternal(modelId, url, targetFile)
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Không thể tải file (HTTP $code)")
            }

            val isResumed = (code == 206 && existingBytes > 0L)
            if (!isResumed) {
                existingBytes = 0L
            }
            val body = resp.body ?: throw IllegalStateException("Phản hồi rỗng từ máy chủ")
            val contentLength = body.contentLength()
            val totalBytes = if (contentLength > 0L) existingBytes + contentLength else 0L

            body.byteStream().use { input ->
                FileOutputStream(partFile, isResumed).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    var lastEmit = 0L
                    while (true) {
                        if (cancelRequested || !isActive) {
                            throw CancellationException("Download cancelled")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 180L) {
                            lastEmit = now
                            val progress = if (totalBytes > 0L) {
                                (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            _state.value = DownloadState(
                                activeModelId = modelId,
                                progress = progress,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                statusText = formatProgress(downloaded, totalBytes),
                                isDownloading = true,
                            )
                        }
                    }
                    output.flush()
                }
            }
        }

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }

        _state.value = DownloadState(
            activeModelId = null,
            progress = 1f,
            downloadedBytes = targetFile.length(),
            totalBytes = targetFile.length(),
            statusText = "Đã tải xong ${targetFile.name}",
            isDownloading = false,
            error = null,
            downloadedUriString = targetFile.absolutePath,
            downloadedName = targetFile.name,
        )
        targetFile
    }

    private fun formatProgress(downloaded: Long, total: Long): String {
        val dMb = downloaded / (1024.0 * 1024.0)
        return if (total > 0L) {
            val tMb = total / (1024.0 * 1024.0)
            val pct = (downloaded * 100.0 / total).toInt().coerceIn(0, 100)
            String.format(Locale.US, "%.0f / %.0f MB (%d%%)", dMb, tMb, pct)
        } else {
            String.format(Locale.US, "%.0f MB", dMb)
        }
    }
}
