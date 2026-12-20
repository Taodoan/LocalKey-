package com.kbtr.aikeyboard.ai

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.kbtr.aikeyboard.context.ChatScreenExtractor
import com.kbtr.aikeyboard.context.RawScreenNode
import com.kbtr.aikeyboard.context.ScreenChatMessage
import com.kbtr.aikeyboard.data.KbtrSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaAndroid
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ModelLoadState {
    UNLOADED,
    LOADING,
    READY,
    ERROR,
}

/**
 * Pure Kotlin lock-free throttle for typing activity heartbeats so IME main-thread typing
 * never blocks on the inference mutex.
 */
class IdleActivityThrottle(
    private val minIntervalMs: Long = 10_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lastDispatchedAtMs = AtomicLong(Long.MIN_VALUE)

    fun shouldNotify(nowMs: Long = clockMs()): Boolean {
        while (true) {
            val prev = lastDispatchedAtMs.get()
            if (prev != Long.MIN_VALUE && nowMs - prev < minIntervalMs) {
                return false
            }
            if (lastDispatchedAtMs.compareAndSet(prev, nowMs)) {
                return true
            }
        }
    }

    fun reset() {
        lastDispatchedAtMs.set(Long.MIN_VALUE)
    }
}

/**
 * Pure Kotlin token accumulator and ~80ms throttle for live offline LLM streaming previews.
 */
class StreamingTokenThrottle(
    private val minIntervalMs: Long = 80L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val rawBuffer = StringBuilder()
    private var lastEmitAtMs: Long = Long.MIN_VALUE
    private var lastEmittedText: String = ""

    fun reset() {
        synchronized(lock) {
            rawBuffer.setLength(0)
            lastEmitAtMs = Long.MIN_VALUE
            lastEmittedText = ""
        }
    }

    fun onToken(token: String, nowMs: Long = clockMs()): String? {
        if (token.isEmpty()) return null
        synchronized(lock) {
            rawBuffer.append(token)
            val isFirstEmit = lastEmitAtMs == Long.MIN_VALUE
            if (!isFirstEmit && nowMs - lastEmitAtMs < minIntervalMs) {
                return null
            }
            val cleaned = PromptBuilder.cleanLlmOutput(
                raw = rawBuffer.toString(),
                stripWrappingQuotes = true,
            )
            if (cleaned.isEmpty() || cleaned == lastEmittedText) {
                return null
            }
            lastEmitAtMs = nowMs
            lastEmittedText = cleaned
            return cleaned
        }
    }
}

/**
 * Thread-safe singleton wrapper around org.nehuatl.llamacpp.LlamaAndroid (v0.4.0) for true on-device
 * GGUF inference, plus ML Kit OCR fallback for silent screen-capture reading in offline mode.
 */
class OfflineLlamaEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val llama: LlamaAndroid by lazy { LlamaAndroid(contentResolver) }

    @Volatile
    private var contextId: Int? = null

    @Volatile
    private var activeCompletionId: Int? = null

    @Volatile
    private var activePartialListener: ((String) -> Unit)? = null

    private var loadedModelKey: String = ""
    private var lastLoadedSessionKey: String = ""
    private var idleUnloadJob: Job? = null

    private val tokenBuffer = StringBuilder()
    private val streamingThrottle = StreamingTokenThrottle(minIntervalMs = 80L)
    private val idleActivityThrottle = IdleActivityThrottle(minIntervalMs = 10_000L)

    private val _loadState = MutableStateFlow(ModelLoadState.UNLOADED)
    val loadState: StateFlow<ModelLoadState> = _loadState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Chưa nạp model vào RAM")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    suspend fun ensureLoaded(settings: KbtrSettings): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked(settings)
        }
    }

    private fun ensureLoadedLocked(settings: KbtrSettings): Result<Int> {
        val rawPath = settings.activeOfflineModelPath.trim()
        if (rawPath.isEmpty()) {
            _loadState.value = ModelLoadState.ERROR
            _statusMessage.value = "Chưa chọn file model .gguf"
            return Result.failure(
                IllegalStateException("Chưa chọn file model .gguf. Vào mục Model Local (Offline GGUF) để tải hoặc chọn file."),
            )
        }

        val configKey = "$rawPath|ctx=${settings.offlineContextSize}|thr=${settings.offlineThreads}"
        val existingId = contextId
        if (existingId != null && loadedModelKey == configKey && _loadState.value == ModelLoadState.READY) {
            scheduleIdleUnloadLocked(settings.autoUnloadMinutes)
            return Result.success(existingId)
        }

        releaseLocked()

        _loadState.value = ModelLoadState.LOADING
        _statusMessage.value = "Đang nạp ${settings.activeOfflineModelName.ifBlank { "GGUF" }} vào RAM..."

        return runCatching {
            val uri = OfflineModelStorage.resolveModelUri(rawPath)
            if (!OfflineModelStorage.isModelAccessible(appContext, rawPath)) {
                throw IllegalStateException("Không thể truy cập file model GGUF: $uri")
            }
            if (!OfflineModelStorage.hasGgufMagicHeader(appContext, rawPath)) {
                throw IllegalStateException("File đã chọn không phải định dạng GGUF hợp lệ")
            }

            val result = startEngineWithMmapFallback(
                rawPath = rawPath,
                modelUri = uri.toString(),
                contextSize = settings.offlineContextSize,
                threads = settings.offlineThreads,
            )

            val newId = (result["contextId"] as? Number)?.toInt()
                ?: throw IllegalStateException("Engine llama.cpp không trả về contextId")

            contextId = newId
            loadedModelKey = configKey
            lastLoadedSessionKey = ""
            idleActivityThrottle.reset()
            _loadState.value = ModelLoadState.READY
            _statusMessage.value = "Sẵn sàng: ${settings.activeOfflineModelName.ifBlank { uri.lastPathSegment ?: "GGUF" }}"
            scheduleIdleUnloadLocked(settings.autoUnloadMinutes)
            newId
        }.onFailure { err ->
            _loadState.value = ModelLoadState.ERROR
            _statusMessage.value = err.message ?: "Lỗi nạp model offline"
        }
    }

    private fun startEngineWithMmapFallback(
        rawPath: String,
        modelUri: String,
        contextSize: Int,
        threads: Int,
    ): Map<String, Any> {
        if (!OfflineModelStorage.hasGgufMagicHeader(appContext, rawPath)) {
            throw IllegalStateException("File đã chọn không phải định dạng GGUF hợp lệ")
        }

        val firstAttempt = runCatching {
            startEngineSingleAttempt(
                rawPath = rawPath,
                modelUri = modelUri,
                contextSize = contextSize,
                threads = threads,
                useMmap = true,
            )
        }.getOrNull()

        val firstId = (firstAttempt?.get("contextId") as? Number)?.toInt()
        if (firstAttempt != null && firstId != null) {
            return firstAttempt
        }
        if (firstId != null) {
            runCatching { llama.releaseContext(firstId) }
        }

        // Fallback once with use_mmap = false using a freshly opened ParcelFileDescriptor
        return startEngineSingleAttempt(
            rawPath = rawPath,
            modelUri = modelUri,
            contextSize = contextSize,
            threads = threads,
            useMmap = false,
        ) ?: throw IllegalStateException("Không thể khởi tạo engine llama.cpp (file lỗi hoặc thiếu RAM)")
    }

    private fun startEngineSingleAttempt(
        rawPath: String,
        modelUri: String,
        contextSize: Int,
        threads: Int,
        useMmap: Boolean,
    ): Map<String, Any>? {
        return OfflineModelStorage.openReadFileDescriptor(appContext, rawPath).use { pfd ->
            val fd = pfd.detachFd()
            val params = buildStartEngineParams(
                modelUri = modelUri,
                modelFd = fd,
                contextSize = contextSize,
                threads = threads,
                useMmap = useMmap,
            )
            llama.startEngine(params) { token -> handleStreamToken(token) }
        }
    }

    suspend fun generate(
        settings: KbtrSettings,
        prompt: PromptPair,
        temperature: Double = 0.35,
        maxTokens: Int = 320,
        stopOnDoubleNewline: Boolean = false,
        onPartialText: ((String) -> Unit)? = null,
    ): Result<AiResponse> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val wasUnloaded = contextId == null || _loadState.value != ModelLoadState.READY
            val loadStart = System.currentTimeMillis()
            val id = ensureLoadedLocked(settings).getOrElse { return@withLock Result.failure(it) }
            val loadMs = if (wasUnloaded) System.currentTimeMillis() - loadStart else 0L
            val genStart = System.currentTimeMillis()

            runCatching {
                val formattedPrompt = formatPromptKotlin(
                    prompt = prompt,
                    modelName = settings.activeOfflineModelName,
                )
                val sessionKey = computeSessionKey(
                    modelPath = settings.activeOfflineModelPath,
                    contextSize = settings.offlineContextSize,
                    systemPrompt = prompt.systemPrompt,
                )
                val sessionFile = sessionFileForKey(sessionKey)
                if (lastLoadedSessionKey != sessionKey && sessionFile.exists() && sessionFile.length() > 0L) {
                    runCatching {
                        llama.loadSession(id, sessionFile.absolutePath).first()
                    }
                    lastLoadedSessionKey = sessionKey
                }

                synchronized(tokenBuffer) {
                    tokenBuffer.setLength(0)
                }
                streamingThrottle.reset()
                activePartialListener = onPartialText
                activeCompletionId = id

                val completionParams = buildCompletionParams(
                    formattedPrompt = formattedPrompt,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    threads = settings.offlineThreads,
                    stopOnDoubleNewline = stopOnDoubleNewline,
                )

                val resultMap = try {
                    llama.launchCompletion(id, completionParams)
                } finally {
                    activeCompletionId = null
                    activePartialListener = null
                    streamingThrottle.reset()
                }

                val mapText = (resultMap?.get("text") as? String)?.takeIf { it.isNotBlank() }
                val streamed = synchronized(tokenBuffer) { tokenBuffer.toString() }
                val rawText = (mapText ?: streamed).trim()
                if (rawText.isEmpty()) {
                    throw IllegalStateException("Model offline không trả về nội dung")
                }

                if (!sessionFile.exists()) {
                    runCatching {
                        llama.saveSession(id, sessionFile.absolutePath, settings.offlineContextSize).first()
                    }
                }
                lastLoadedSessionKey = sessionKey

                scheduleIdleUnloadLocked(settings.autoUnloadMinutes)
                val genMs = System.currentTimeMillis() - genStart
                val modelLabel = settings.activeOfflineModelName.ifBlank { "GGUF Offline" }
                val timingNote = if (loadMs > 0L) " + nạp ${loadMs}ms" else ""
                AiResponse(
                    text = rawText,
                    engineLabel = "Offline ($modelLabel$timingNote)",
                    latencyMs = genMs,
                )
            }
        }
    }

    private fun handleStreamToken(token: String) {
        synchronized(tokenBuffer) {
            tokenBuffer.append(token)
        }
        val listener = activePartialListener ?: return
        val partial = streamingThrottle.onToken(token) ?: return
        runCatching { listener(partial) }
    }

    fun prewarmAsync(settings: KbtrSettings) {
        if (!settings.hasOfflineModel()) return
        if (_loadState.value == ModelLoadState.READY || _loadState.value == ModelLoadState.LOADING) return
        scope.launch {
            ensureLoaded(settings)
        }
    }

    fun notifyUserActivity(autoUnloadMinutes: Int, nowMs: Long = System.currentTimeMillis()) {
        if (autoUnloadMinutes <= 0) return
        if (_loadState.value != ModelLoadState.READY || contextId == null) return
        if (!idleActivityThrottle.shouldNotify(nowMs)) return
        scope.launch {
            mutex.withLock {
                if (contextId != null && _loadState.value == ModelLoadState.READY) {
                    scheduleIdleUnloadLocked(autoUnloadMinutes)
                }
            }
        }
    }

    fun cancelActiveGeneration() {
        val id = resolveCompletionIdToCancel(activeCompletionId) ?: return
        scope.launch {
            runCatching { llama.stopCompletion(id) }
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        mutex.withLock {
            releaseLocked()
        }
    }

    fun releaseAsync() {
        scope.launch {
            release()
        }
    }

    private fun releaseLocked() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        val id = contextId
        contextId = null
        activeCompletionId = null
        activePartialListener = null
        loadedModelKey = ""
        lastLoadedSessionKey = ""
        idleActivityThrottle.reset()
        streamingThrottle.reset()
        if (id != null) {
            runCatching { llama.releaseContext(id) }
        }
        _loadState.value = ModelLoadState.UNLOADED
        _statusMessage.value = "Đã giải phóng RAM"
    }

    private fun scheduleIdleUnloadLocked(minutes: Int) {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        if (minutes <= 0) return
        idleUnloadJob = scope.launch {
            delay(minutes * 60_000L)
            mutex.withLock {
                releaseLocked()
                _statusMessage.value = "Đã tự giải phóng RAM sau $minutes phút không dùng"
            }
        }
    }

    private fun computeSessionKey(
        modelPath: String,
        contextSize: Int,
        systemPrompt: String,
    ): String {
        val raw = "$modelPath|ctx=$contextSize|sys=$systemPrompt"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun sessionFileForKey(keyHash: String): File {
        return File(appContext.cacheDir, "kv_session_$keyHash.bin")
    }

    suspend fun recognizeScreenChatFromBitmap(bitmap: Bitmap): Result<List<ScreenChatMessage>> {
        return runCatching {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val image = InputImage.fromBitmap(bitmap, 0)
            val visionText = try {
                suspendCancellableCoroutine { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener { exc ->
                            if (cont.isActive) cont.resumeWithException(exc)
                        }
                }
            } finally {
                recognizer.close()
            }

            val rawNodes = visionText.textBlocks.mapNotNull { block ->
                val box = block.boundingBox ?: return@mapNotNull null
                val text = block.text.trim()
                if (text.isEmpty()) return@mapNotNull null
                RawScreenNode(
                    text = text,
                    left = box.left,
                    top = box.top,
                    right = box.right,
                    bottom = box.bottom,
                    isEditable = false,
                    className = "OcrTextBlock",
                )
            }
            val snap = ChatScreenExtractor.extractSnapshot(
                packageName = "ocr",
                nodes = rawNodes,
                screenWidth = bitmap.width,
                screenHeight = bitmap.height,
                sourceMethod = "ocr",
            )
            snap.messages
        }
    }

    companion object {
        @Volatile
        private var instance: OfflineLlamaEngine? = null

        private val BASE_STOP_TOKENS = listOf(
            "</think>",
            "<|im_end|>",
            "<|endoftext|>",
            "<end_of_turn>",
            "<|eot_id|>",
            "</s>",
        )

        fun resolveCompletionIdToCancel(activeCompletionId: Int?): Int? = activeCompletionId

        fun isQwen3ModelName(modelName: String): Boolean {
            val lower = modelName.lowercase()
            return lower.contains("qwen3") || lower.contains("qwen-3")
        }

        fun buildStartEngineParams(
            modelUri: String,
            modelFd: Int,
            contextSize: Int,
            threads: Int,
            useMmap: Boolean,
        ): Map<String, Any> {
            return mapOf(
                "model" to modelUri,
                "model_fd" to modelFd,
                "use_mmap" to useMmap,
                "use_mlock" to false,
                "n_ctx" to contextSize,
                "embedding" to false,
                "n_batch" to 512,
                "n_threads" to threads,
                "n_gpu_layers" to 0,
                "vocab_only" to false,
                "lora" to "",
                "lora_scaled" to 1.0,
                "rope_freq_base" to 0.0,
                "rope_freq_scale" to 0.0,
            )
        }

        fun buildCompletionParams(
            formattedPrompt: String,
            temperature: Double,
            maxTokens: Int,
            threads: Int,
            stopOnDoubleNewline: Boolean = false,
        ): Map<String, Any> {
            val stopList = buildList {
                addAll(BASE_STOP_TOKENS)
                if (stopOnDoubleNewline) add("\n\n")
            }
            return if (temperature <= 0.0) {
                mapOf(
                    "prompt" to formattedPrompt,
                    "temperature" to 0.0,
                    "top_k" to 1,
                    "top_p" to 1.0,
                    "min_p" to 0.0,
                    "penalty_repeat" to 1.0,
                    "penalty_last_n" to 0,
                    "n_predict" to maxTokens,
                    "n_threads" to threads,
                    "n_probs" to 0,
                    "emit_partial_completion" to true,
                    "stop" to stopList,
                )
            } else {
                mapOf(
                    "prompt" to formattedPrompt,
                    "temperature" to temperature,
                    "n_predict" to maxTokens,
                    "n_threads" to threads,
                    "n_probs" to 0,
                    "emit_partial_completion" to true,
                    "stop" to stopList,
                )
            }
        }

        fun formatPromptKotlin(
            prompt: PromptPair,
            modelName: String,
            isQwen3: Boolean = isQwen3ModelName(modelName),
        ): String {
            val lowerName = modelName.lowercase()
            val raw = when {
                lowerName.contains("gemma") -> buildString {
                    append("<start_of_turn>user\n")
                    append(prompt.systemPrompt)
                    append("\n\n")
                    append(prompt.userPrompt)
                    append("<end_of_turn>\n<start_of_turn>model\n")
                }
                lowerName.contains("llama-3") || lowerName.contains("llama3") -> buildString {
                    append("<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n")
                    append(prompt.systemPrompt)
                    append("<|eot_id|><|start_header_id|>user<|end_header_id|>\n\n")
                    append(prompt.userPrompt)
                    append("<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n")
                }
                else -> buildString {
                    append("<|im_start|>system\n")
                    append(prompt.systemPrompt)
                    append("<|im_end|>\n<|im_start|>user\n")
                    append(prompt.userPrompt)
                    append("<|im_end|>\n<|im_start|>assistant\n")
                }
            }
            return applyQwen3NoThinkPrefill(raw, isQwen3)
        }

        /**
         * Hard-disables Qwen3 hidden thinking tokens by prefilling an empty think block right after
         * the assistant header so the model emits the translation on token #1.
         */
        fun applyQwen3NoThinkPrefill(formattedPrompt: String, isQwen3: Boolean): String {
            if (!isQwen3) return formattedPrompt
            if (formattedPrompt.contains("<think>", ignoreCase = true)) return formattedPrompt
            return when {
                formattedPrompt.endsWith("<|im_start|>assistant\n") ->
                    formattedPrompt + "<think>\n\n</think>\n\n"
                formattedPrompt.endsWith("<|im_start|>assistant") ->
                    formattedPrompt + "\n<think>\n\n</think>\n\n"
                else -> formattedPrompt
            }
        }

        fun getInstance(context: Context): OfflineLlamaEngine {
            return instance ?: synchronized(this) {
                instance ?: OfflineLlamaEngine(context).also { instance = it }
            }
        }
    }
}
