package com.kbtr.aikeyboard.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.KbtrSettings

class AiCoordinator private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = AppPreferences.getInstance(appContext)
    private val onlineEngine = OnlineLlmEngine()
    private val offlineEngine = OfflineLlamaEngine.getInstance(appContext)

    suspend fun translateOutgoing(
        draft: String,
        onPartialText: ((String) -> Unit)? = null,
    ): Result<AiResponse> {
        val settings = prefs.settings.value
        val targetLangPrompt = LanguageCatalog.resolvePromptName(
            code = settings.targetLanguage,
            customLanguage = settings.customLanguage,
            fallbackCode = settings.fallbackTargetLanguage,
        )
        val effectiveCtx = OfflineTranslationPolicy.computeRequiredContextSize(
            draft = draft,
            configuredContextSize = settings.offlineContextSize,
        )
        val effectiveSettings = if (effectiveCtx != settings.offlineContextSize) {
            settings.copy(offlineContextSize = effectiveCtx)
        } else {
            settings
        }
        val maxTokensOffline = OfflineTranslationPolicy.computeMaxPredictTokens(draft, effectiveCtx)
        val maxTokensOnline = (draft.length * 3 + 128).coerceIn(256, 1536)
        val onlineTemperature = OfflineTranslationPolicy.resolveOnlineTemperature(settings.targetLanguage)
        val offlineSampling = OfflineTranslationPolicy.resolveOfflineSampling(settings.targetLanguage)

        return runWithRouting(
            settings = effectiveSettings,
            draft = draft,
            promptFactory = { isQwen3Offline, isOffline ->
                PromptBuilder.buildOutgoingTranslatePrompt(
                    draft = draft,
                    targetLangPrompt = targetLangPrompt,
                    tone = effectiveSettings.tone,
                    personaNote = effectiveSettings.personaNote,
                    isQwen3Offline = isQwen3Offline,
                    isCompactOffline = isOffline,
                    targetLanguageCode = settings.targetLanguage,
                )
            },
            maxTokensOffline = maxTokensOffline,
            maxTokensOnline = maxTokensOnline,
            temperatureOnline = onlineTemperature,
            samplingOffline = offlineSampling,
            stopOnDoubleNewlineOffline = false,
            targetLanguageCode = settings.targetLanguage,
            onPartialTextOffline = onPartialText,
        ).map { resp ->
            resp.copy(
                text = PromptBuilder.cleanLlmOutput(
                    raw = resp.text,
                    stripWrappingQuotes = true,
                    targetLanguageCode = settings.targetLanguage,
                ),
            )
        }
    }

    fun switchOfflineProfile(profile: OfflineModelProfile): StoredGgufModel? {
        val settings = prefs.settings.value
        val available = OfflineModelStorage.listAvailableModels(appContext, settings.offlineModelTreeUri)
        val target = OfflineTranslationPolicy.selectModelForProfile(available, profile) ?: return null
        if (!OfflineModelStorage.matchesActiveModelPath(settings.activeOfflineModelPath, target.uriString)) {
            if (profile == OfflineModelProfile.GAMING_LOW_RAM) {
                offlineEngine.releaseAsync()
            }
            prefs.setActiveOfflineModel(target.uriString, target.name)
        }
        return target
    }

    fun cycleOfflineProfile(): Pair<OfflineModelProfile, StoredGgufModel>? {
        val settings = prefs.settings.value
        val available = OfflineModelStorage.listAvailableModels(appContext, settings.offlineModelTreeUri)
        val qualityModel = OfflineTranslationPolicy.selectModelForProfile(available, OfflineModelProfile.QUALITY_CHAT)
        val gamingModel = OfflineTranslationPolicy.selectModelForProfile(available, OfflineModelProfile.GAMING_LOW_RAM)
        val currentProfile = OfflineTranslationPolicy.detectActiveProfile(settings.activeOfflineModelName)

        val candidates = listOf(
            OfflineModelProfile.GAMING_LOW_RAM to gamingModel,
            OfflineModelProfile.QUALITY_CHAT to qualityModel,
        ).filter { it.second != null }

        if (candidates.isEmpty()) return null
        val next = when (currentProfile) {
            OfflineModelProfile.QUALITY_CHAT ->
                if (gamingModel != null && gamingModel.uriString != settings.activeOfflineModelPath) {
                    OfflineModelProfile.GAMING_LOW_RAM to gamingModel
                } else {
                    null
                }
            OfflineModelProfile.GAMING_LOW_RAM ->
                if (qualityModel != null && qualityModel.uriString != settings.activeOfflineModelPath) {
                    OfflineModelProfile.QUALITY_CHAT to qualityModel
                } else {
                    null
                }
            null -> candidates.firstOrNull { it.second?.uriString != settings.activeOfflineModelPath }
        } ?: return null

        val (targetProfile, targetModel) = next
        val resolvedModel = targetModel ?: return null
        if (targetProfile == OfflineModelProfile.GAMING_LOW_RAM) {
            offlineEngine.releaseAsync()
        }
        prefs.setActiveOfflineModel(resolvedModel.uriString, resolvedModel.name)
        return targetProfile to resolvedModel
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

    private suspend fun runOfflineWithTinyFallback(
        settings: KbtrSettings,
        draft: String,
        promptFactory: (isQwen3Offline: Boolean, isOffline: Boolean) -> PromptPair,
        maxTokensOffline: Int,
        maxTokensOnline: Int,
        temperatureOnline: Double,
        samplingOffline: OfflineSamplingConfig,
        stopOnDoubleNewlineOffline: Boolean,
        targetLanguageCode: String,
        onPartialTextOffline: ((String) -> Unit)?,
        allowOnlineFallback: Boolean,
    ): Result<AiResponse> {
        var targetSettings = settings
        if (OfflineTranslationPolicy.isTiny06BModel(settings.activeOfflineModelName) &&
            OfflineTranslationPolicy.isLongDraftForTinyModel(draft)
        ) {
            val available = OfflineModelStorage.listAvailableModels(appContext, settings.offlineModelTreeUri)
            val larger = OfflineTranslationPolicy.selectBestLargerFallbackModel(
                availableModels = available,
                currentPath = settings.activeOfflineModelPath,
            )
            if (larger != null) {
                targetSettings = settings.copy(
                    activeOfflineModelPath = larger.uriString,
                    activeOfflineModelName = larger.name,
                )
            } else if (allowOnlineFallback && settings.hasOnlineApiKey() && isNetworkAvailable()) {
                return onlineEngine.generate(
                    settings = settings,
                    prompt = promptFactory(false, false),
                    temperature = temperatureOnline,
                    maxTokens = maxTokensOnline,
                )
            }
        }
        val isQwen3Offline = OfflineLlamaEngine.isQwen3ModelName(targetSettings.activeOfflineModelName)
        return offlineEngine.generate(
            settings = targetSettings,
            prompt = promptFactory(isQwen3Offline, true),
            temperature = samplingOffline.temperature,
            maxTokens = maxTokensOffline,
            stopOnDoubleNewline = stopOnDoubleNewlineOffline,
            sampling = samplingOffline,
            targetLanguageCode = targetLanguageCode,
            onPartialText = onPartialTextOffline,
        )
    }

    private suspend fun runWithRouting(
        settings: KbtrSettings,
        draft: String,
        promptFactory: (isQwen3Offline: Boolean, isOffline: Boolean) -> PromptPair,
        maxTokensOffline: Int,
        maxTokensOnline: Int = 512,
        temperatureOnline: Double = 0.3,
        samplingOffline: OfflineSamplingConfig = OfflineSamplingConfig(temperature = 0.0),
        stopOnDoubleNewlineOffline: Boolean = false,
        targetLanguageCode: String = "",
        onPartialTextOffline: ((String) -> Unit)? = null,
    ): Result<AiResponse> {
        return when (settings.engineMode) {
            EngineMode.ONLINE -> {
                if (!settings.hasOnlineApiKey()) {
                    Result.failure(IllegalStateException("Chưa nhập API Key (${settings.onlineProvider.label}). Vào mục AI Online & Chế độ dịch để thiết lập."))
                } else {
                    onlineEngine.generate(
                        settings = settings,
                        prompt = promptFactory(false, false),
                        temperature = temperatureOnline,
                        maxTokens = maxTokensOnline,
                    )
                }
            }
            EngineMode.OFFLINE -> {
                if (!settings.hasOfflineModel()) {
                    Result.failure(IllegalStateException("Chưa có model GGUF Offline. Vào mục Model Local (Offline GGUF) để tải hoặc chọn file."))
                } else {
                    runOfflineWithTinyFallback(
                        settings = settings,
                        draft = draft,
                        promptFactory = promptFactory,
                        maxTokensOffline = maxTokensOffline,
                        maxTokensOnline = maxTokensOnline,
                        temperatureOnline = temperatureOnline,
                        samplingOffline = samplingOffline,
                        stopOnDoubleNewlineOffline = stopOnDoubleNewlineOffline,
                        targetLanguageCode = targetLanguageCode,
                        onPartialTextOffline = onPartialTextOffline,
                        allowOnlineFallback = false,
                    )
                }
            }
            EngineMode.HYBRID -> {
                val onlineReady = settings.hasOnlineApiKey() && isNetworkAvailable()
                if (onlineReady) {
                    val onlineRes = onlineEngine.generate(
                        settings = settings,
                        prompt = promptFactory(false, false),
                        temperature = temperatureOnline,
                        maxTokens = maxTokensOnline,
                    )
                    if (onlineRes.isSuccess) return onlineRes
                    if (settings.hasOfflineModel()) {
                        return runOfflineWithTinyFallback(
                            settings = settings,
                            draft = draft,
                            promptFactory = promptFactory,
                            maxTokensOffline = maxTokensOffline,
                            maxTokensOnline = maxTokensOnline,
                            temperatureOnline = temperatureOnline,
                            samplingOffline = samplingOffline,
                            stopOnDoubleNewlineOffline = stopOnDoubleNewlineOffline,
                            targetLanguageCode = targetLanguageCode,
                            onPartialTextOffline = onPartialTextOffline,
                            allowOnlineFallback = false,
                        )
                    }
                    return onlineRes
                }
                if (settings.hasOfflineModel()) {
                    return runOfflineWithTinyFallback(
                        settings = settings,
                        draft = draft,
                        promptFactory = promptFactory,
                        maxTokensOffline = maxTokensOffline,
                        maxTokensOnline = maxTokensOnline,
                        temperatureOnline = temperatureOnline,
                        samplingOffline = samplingOffline,
                        stopOnDoubleNewlineOffline = stopOnDoubleNewlineOffline,
                        targetLanguageCode = targetLanguageCode,
                        onPartialTextOffline = onPartialTextOffline,
                        allowOnlineFallback = true,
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
