package com.kbtr.aikeyboard.ai

import android.graphics.Bitmap
import android.util.Base64
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.OnlineProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class OnlineLlmEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generate(
        settings: KbtrSettings,
        prompt: PromptPair,
        temperature: Double = 0.35,
        maxTokens: Int = 512,
    ): Result<AiResponse> = withContext(Dispatchers.IO) {
        val provider = settings.onlineProvider
        val apiKey = settings.apiKeyFor(provider)
        if (apiKey.isBlank() && provider != OnlineProvider.CUSTOM) {
            return@withContext Result.failure(
                IllegalStateException("Chưa nhập API Key cho ${provider.label}"),
            )
        }
        val model = settings.modelFor(provider)
        val started = System.currentTimeMillis()
        runCatching {
            val text = when (provider) {
                OnlineProvider.GEMINI -> callGemini(
                    apiKey = apiKey,
                    model = model,
                    prompt = prompt,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    jpegBase64 = null,
                )
                else -> {
                    val baseUrl = if (provider == OnlineProvider.CUSTOM) {
                        settings.customBaseUrl.trimEnd('/')
                    } else {
                        provider.defaultBaseUrl.trimEnd('/')
                    }
                    callOpenAiCompatible(
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        prompt = prompt,
                        temperature = temperature,
                        maxTokens = maxTokens,
                    )
                }
            }
            val elapsed = System.currentTimeMillis() - started
            AiResponse(
                text = text,
                engineLabel = "${provider.label} ($model)",
                latencyMs = elapsed,
            )
        }
    }

    suspend fun generateWithImageGemini(
        settings: KbtrSettings,
        prompt: PromptPair,
        bitmap: Bitmap,
    ): Result<AiResponse> = withContext(Dispatchers.IO) {
        val apiKey = settings.geminiApiKey
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Cần API Key Gemini để dịch trực tiếp bằng ảnh"))
        }
        val model = settings.geminiModel.ifBlank { OnlineProvider.GEMINI.defaultModel }
        val started = System.currentTimeMillis()
        runCatching {
            val scaled = scaleDownBitmap(bitmap, 1080)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            if (scaled !== bitmap) scaled.recycle()
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val text = callGemini(
                apiKey = apiKey,
                model = model,
                prompt = prompt,
                temperature = 0.2,
                maxTokens = 800,
                jpegBase64 = b64,
            )
            AiResponse(
                text = text,
                engineLabel = "Gemini Vision ($model)",
                latencyMs = System.currentTimeMillis() - started,
            )
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        prompt: PromptPair,
        temperature: Double,
        maxTokens: Int,
        jpegBase64: String?,
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val userParts = buildJsonArray {
            add(buildJsonObject { put("text", prompt.userPrompt) })
            if (jpegBase64 != null) {
                add(
                    buildJsonObject {
                        put(
                            "inline_data",
                            buildJsonObject {
                                put("mime_type", "image/jpeg")
                                put("data", jpegBase64)
                            },
                        )
                    },
                )
            }
        }
        val bodyObj = buildJsonObject {
            put(
                "systemInstruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", prompt.systemPrompt) })
                        },
                    )
                },
            )
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("parts", userParts)
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", temperature)
                    put("maxOutputTokens", maxTokens)
                    // Disable slow thinking budget on Gemini 2.5 models for instant keyboard responses
                    if (model.contains("2.5-flash", ignoreCase = true)) {
                        put(
                            "thinkingConfig",
                            buildJsonObject {
                                put("thinkingBudget", 0)
                            },
                        )
                    }
                },
            )
        }

        val req = Request.Builder()
            .url(url)
            .post(bodyObj.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = extractErrorMessage(rawBody) ?: "HTTP ${resp.code}"
                throw IllegalStateException("Lỗi Gemini: $msg")
            }
            val root = json.parseToJsonElement(rawBody).jsonObject
            val candidates = root["candidates"]?.jsonArray
            val first = candidates?.firstOrNull()?.jsonObject
                ?: throw IllegalStateException("Gemini không trả về kết quả")
            val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray
            val text = parts?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString("")
                .orEmpty()
            if (text.isBlank()) throw IllegalStateException("Gemini trả về nội dung rỗng")
            return text
        }
    }

    private fun callOpenAiCompatible(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: PromptPair,
        temperature: Double,
        maxTokens: Int,
    ): String {
        val url = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"
        val bodyObj = buildJsonObject {
            put("model", model)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", prompt.systemPrompt)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", prompt.userPrompt)
                        },
                    )
                },
            )
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyObj.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }
        val req = reqBuilder.build()

        client.newCall(req).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = extractErrorMessage(rawBody) ?: "HTTP ${resp.code}"
                throw IllegalStateException("Lỗi API: $msg")
            }
            val root = json.parseToJsonElement(rawBody).jsonObject
            val choices = root["choices"]?.jsonArray
            val content = choices?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull
                .orEmpty()
            if (content.isBlank()) throw IllegalStateException("API trả về nội dung rỗng")
            return content
        }
    }

    private fun extractErrorMessage(rawBody: String): String? {
        return runCatching {
            val root = json.parseToJsonElement(rawBody).jsonObject
            val errObj = root["error"]?.jsonObject
            errObj?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: rawBody.take(180).takeIf { it.isNotBlank() }
    }

    private fun scaleDownBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}
