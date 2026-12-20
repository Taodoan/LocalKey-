package com.kbtr.aikeyboard.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kbtr.aikeyboard.context.ScreenChatMessage
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.OnlineProvider

class AiCoordinator private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = AppPreferences.getInstance(appContext)
    private val onlineEngine = OnlineLlmEngine()
    private val offlineEngine = OfflineLlamaEngine.getInstance(appContext)

    suspend fun translateOutgoing(
        draft: String,
        chatContext: List<ScreenChatMessage>,
        onPartialText: ((String) -> Unit)? = null,
    ): Result<AiResponse> {
        val settings = prefs.settings.value
        val targetLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.targetLanguage,
            customLanguage = settings.customLanguage,
            fallbackCode = settings.fallbackTargetLanguage,
        )
        val maxTokensOffline = (draft.length * 2 + 24).coerceIn(48, 128)
        return runWithRouting(
            settings = settings,
            promptFactory = { isQwen3Offline, isOffline ->
                PromptBuilder.buildOutgoingTranslatePrompt(
                    draft = draft,
                    targetLangPrompt = targetLangPrompt,
                    tone = settings.tone,
                    chatContext = chatContext,
                    personaNote = settings.personaNote,
                    isQwen3Offline = isQwen3Offline,
                    isCompactOffline = isOffline,
                )
            },
            maxTokensOffline = maxTokensOffline,
            temperatureOffline = 0.0,
            stopOnDoubleNewlineOffline = true,
            onPartialTextOffline = onPartialText,
        ).map { resp ->
            resp.copy(text = PromptBuilder.cleanLlmOutput(resp.text, stripWrappingQuotes = true))
        }
    }

    fun prewarmOfflineIfNeeded() {
        val settings = prefs.settings.value
        val shouldWarm = settings.hasOfflineModel() &&
            settings.prewarmOfflineOnStartup &&
            settings.engineMode != EngineMode.ONLINE
        if (shouldWarm) {
            offlineEngine.prewarmAsync(settings)
        }
    }

    fun notifyUserActivity() {
        offlineEngine.notifyUserActivity(prefs.settings.value.autoUnloadMinutes)
    }

    fun cancelOfflineGeneration() {
        offlineEngine.cancelActiveGeneration()
    }

    suspend fun translateScreenChat(
        messages: List<ScreenChatMessage>,
    ): Result<IncomingChatResult> {
        if (messages.isEmpty()) {
            return Result.failure(IllegalStateException("Không có tin nhắn nào để dịch"))
        }
        val settings = prefs.settings.value
        val readingLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.readingLanguage,
            customLanguage = "",
            fallbackCode = "vi",
        )
        return runWithRouting(
            settings = settings,
            promptFactory = { isQwen3Offline, _ ->
                PromptBuilder.buildIncomingChatTranslatePrompt(
                    messages = messages,
                    readingLangPrompt = readingLangPrompt,
                    personaNote = settings.personaNote,
                    isQwen3Offline = isQwen3Offline,
                )
            },
            maxTokensOffline = 512,
            temperatureOffline = 0.0,
        ).map { resp ->
            val (lang, items) = PromptBuilder.parseIncomingTranslations(resp.text, messages)
            IncomingChatResult(
                detectedLanguage = lang,
                items = items,
                engineLabel = resp.engineLabel,
                latencyMs = resp.latencyMs,
            )
        }
    }

    suspend fun translateScreenBitmap(bitmap: Bitmap): Result<IncomingChatResult> {
        val settings = prefs.settings.value
        val readingLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.readingLanguage,
            customLanguage = "",
            fallbackCode = "vi",
        )

        // Direct multimodal Vision translation when Gemini API key is ready and online
        val canUseGeminiVision = (settings.engineMode == EngineMode.ONLINE || settings.engineMode == EngineMode.HYBRID) &&
            isNetworkAvailable() &&
            settings.geminiApiKey.isNotBlank() &&
            settings.onlineProvider == OnlineProvider.GEMINI

        if (canUseGeminiVision) {
            val prompt = PromptBuilder.buildScreenVisionTranslatePrompt(
                readingLangPrompt = readingLangPrompt,
                personaNote = settings.personaNote,
            )
            val visionRes = onlineEngine.generateWithImageGemini(settings, prompt, bitmap)
            if (visionRes.isSuccess) {
                val ai = visionRes.getOrThrow()
                val (lang, items) = PromptBuilder.parseVisionTranslations(ai.text)
                if (items.isNotEmpty()) {
                    return Result.success(
                        IncomingChatResult(
                            detectedLanguage = lang,
                            items = items,
                            engineLabel = ai.engineLabel,
                            latencyMs = ai.latencyMs,
                        ),
                    )
                }
            }
        }

        // Fallback: On-device ML Kit OCR -> text translation via routed AI engine (works 100% offline too!)
        val ocrMsgs = offlineEngine.recognizeScreenChatFromBitmap(bitmap)
            .getOrElse { return Result.failure(it) }
        if (ocrMsgs.isEmpty()) {
            return Result.failure(IllegalStateException("Không nhận diện được chữ nào trên màn hình"))
        }
        return translateScreenChat(ocrMsgs)
    }

    suspend fun generateSmartReplies(
        messages: List<ScreenChatMessage>,
        userIntent: String,
    ): Result<SmartRepliesResult> {
        val settings = prefs.settings.value
        val targetLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.targetLanguage,
            customLanguage = settings.customLanguage,
            fallbackCode = settings.fallbackTargetLanguage,
        )
        val readingLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.readingLanguage,
            customLanguage = "",
            fallbackCode = "vi",
        )
        return runWithRouting(
            settings = settings,
            promptFactory = { isQwen3Offline, _ ->
                PromptBuilder.buildSmartRepliesPrompt(
                    messages = messages,
                    userIntent = userIntent,
                    targetLangPrompt = targetLangPrompt,
                    readingLangPrompt = readingLangPrompt,
                    tone = settings.tone,
                    personaNote = settings.personaNote,
                    isQwen3Offline = isQwen3Offline,
                )
            },
            maxTokensOffline = 320,
            temperatureOffline = 0.35,
        ).map { resp ->
            val replies = PromptBuilder.parseSmartReplies(resp.text)
            SmartRepliesResult(
                replies = replies,
                engineLabel = resp.engineLabel,
                latencyMs = resp.latencyMs,
            )
        }
    }

    private suspend fun runWithRouting(
        settings: KbtrSettings,
        promptFactory: (isQwen3Offline: Boolean, isOffline: Boolean) -> PromptPair,
        maxTokensOffline: Int,
        temperatureOffline: Double = 0.0,
        stopOnDoubleNewlineOffline: Boolean = false,
        onPartialTextOffline: ((String) -> Unit)? = null,
    ): Result<AiResponse> {
        val lowerModel = settings.activeOfflineModelName.lowercase()
        val isQwen3Offline = OfflineLlamaEngine.isQwen3ModelName(lowerModel)

        return when (settings.engineMode) {
            EngineMode.ONLINE -> {
                if (!settings.hasOnlineApiKey()) {
                    Result.failure(IllegalStateException("Chưa nhập API Key (${settings.onlineProvider.label}). Vào mục AI Online & Chế độ dịch để thiết lập."))
                } else {
                    onlineEngine.generate(settings, promptFactory(false, false))
                }
            }
            EngineMode.OFFLINE -> {
                if (!settings.hasOfflineModel()) {
                    Result.failure(IllegalStateException("Chưa có model GGUF Offline. Vào mục Model Local (Offline GGUF) để tải hoặc chọn file."))
                } else {
                    offlineEngine.generate(
                        settings = settings,
                        prompt = promptFactory(isQwen3Offline, true),
                        temperature = temperatureOffline,
                        maxTokens = maxTokensOffline,
                        stopOnDoubleNewline = stopOnDoubleNewlineOffline,
                        onPartialText = onPartialTextOffline,
                    )
                }
            }
            EngineMode.HYBRID -> {
                val onlineReady = settings.hasOnlineApiKey() && isNetworkAvailable()
                if (onlineReady) {
                    val onlineRes = onlineEngine.generate(settings, promptFactory(false, false))
                    if (onlineRes.isSuccess) return onlineRes
                    if (settings.hasOfflineModel()) {
                        return offlineEngine.generate(
                            settings = settings,
                            prompt = promptFactory(isQwen3Offline, true),
                            temperature = temperatureOffline,
                            maxTokens = maxTokensOffline,
                            stopOnDoubleNewline = stopOnDoubleNewlineOffline,
                            onPartialText = onPartialTextOffline,
                        )
                    }
                    return onlineRes
                }
                if (settings.hasOfflineModel()) {
                    return offlineEngine.generate(
                        settings = settings,
                        prompt = promptFactory(isQwen3Offline, true),
                        temperature = temperatureOffline,
                        maxTokens = maxTokensOffline,
                        stopOnDoubleNewline = stopOnDoubleNewlineOffline,
                        onPartialText = onPartialTextOffline,
                    )
                }
                if (!settings.hasOnlineApiKey()) {
                    Result.failure(IllegalStateException("Chưa cấu hình AI! Hãy nhập API Key (mục AI Online & Chế độ dịch) hoặc tải model GGUF (mục Model Local)."))
                } else {
                    Result.failure(IllegalStateException("Không có internet và chưa tải model GGUF dự phòng."))
                }
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    companion object {
        @Volatile
        private var instance: AiCoordinator? = null

        fun getInstance(context: Context): AiCoordinator {
            return instance ?: synchronized(this) {
                instance ?: AiCoordinator(context).also { instance = it }
            }
        }
    }
}
